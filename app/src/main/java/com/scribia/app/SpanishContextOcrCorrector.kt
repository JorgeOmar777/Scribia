package com.scribia.app

import android.content.Context
import android.util.Log
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

/**
 * Conservative, fully offline OCR post-correction.
 *
 * A replacement must be a plausible Spanish dictionary word and fit the bigram
 * context on BOTH sides. Uncertain words, names, numbers and unsupported terms
 * remain exactly as OCR produced them.
 */
internal object SpanishContextOcrCorrector {
    private const val TAG = "SpanishContextOcrCorrector"
    private const val WORDS_ASSET = "dictionaries/es_50k.txt"
    private const val BIGRAMS_ASSET = "dictionaries/es_bigrams_50k.txt"

    private val tokenPattern = Regex("[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)?")

    internal data class Entry(
        val word: String,
        val folded: String,
        val frequency: Long
    )

    internal data class Model(
        val wordsByLength: Map<Int, List<Entry>>,
        val wordsByFolded: Map<String, List<Entry>>,
        val wordFrequency: Map<String, Long>,
        val bigrams: Map<String, Map<String, Long>>
    )

    private data class Candidate(
        val entry: Entry,
        val distance: Int,
        val leftCount: Long,
        val rightCount: Long,
        val score: Double
    )

    @Volatile
    private var cachedModel: Model? = null

    fun correctText(context: Context, text: String): String {
        if (text.isBlank()) return text
        return try {
            correctText(text, loadModel(context.applicationContext))
        } catch (failure: Exception) {
            Log.w(TAG, "No se pudo cargar el modelo contextual; se conserva el OCR original.", failure)
            text
        }
    }

    /** Pure overload used by local unit tests as well as the Android runtime. */
    internal fun correctText(text: String, model: Model): String {
        if (text.isBlank()) return text
        val matches = tokenPattern.findAll(text).toList()
        if (matches.isEmpty()) return text

        val output = StringBuilder(text.length)
        var copiedThrough = 0

        matches.forEachIndexed { index, match ->
            output.append(text, copiedThrough, match.range.first)

            val previous = matches.getOrNull(index - 1)
            val next = matches.getOrNull(index + 1)

            val left = previous?.takeIf {
                !containsSentenceBoundary(text, it.range.last + 1, match.range.first)
            }?.value?.lowercase(Locale.ROOT)

            val right = next?.takeIf {
                !containsSentenceBoundary(text, match.range.last + 1, it.range.first)
            }?.value?.lowercase(Locale.ROOT)

            val sentenceStart = isSentenceStart(text, match.range.first)
            val replacement = correctToken(match.value, left, right, sentenceStart, model)
            output.append(replacement)
            copiedThrough = match.range.last + 1
        }

        output.append(text, copiedThrough, text.length)
        return output.toString()
    }

    internal fun modelFromText(dictionaryText: String, bigramText: String): Model {
        val entriesByWord = LinkedHashMap<String, Entry>()
        dictionaryText.lineSequence().forEach { sourceLine ->
            val parts = sourceLine.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2) {
                val word = Normalizer.normalize(parts[0].lowercase(Locale.ROOT), Normalizer.Form.NFC)
                val frequency = parts[1].toLongOrNull() ?: 0L
                if (frequency > 0L && word.length >= 2 && word.all { it.isLetter() }) {
                    val entry = Entry(word, fold(word), frequency)
                    val current = entriesByWord[word]
                    if (current == null || frequency > current.frequency) {
                        entriesByWord[word] = entry
                    }
                }
            }
        }

        val wordsByFolded = HashMap<String, MutableList<Entry>>()
        val wordsByLength = HashMap<Int, MutableList<Entry>>()
        entriesByWord.values.forEach { entry ->
            wordsByFolded.getOrPut(entry.folded) { ArrayList() }.add(entry)
            wordsByLength.getOrPut(entry.folded.length) { ArrayList() }.add(entry)
        }

        val bigrams = HashMap<String, MutableMap<String, Long>>()
        bigramText.lineSequence().forEach { sourceLine ->
            val parts = sourceLine.trim().split('\t')
            if (parts.size >= 3) {
                val previous = parts[0].lowercase(Locale.ROOT)
                val next = parts[1].lowercase(Locale.ROOT)
                val frequency = parts[2].toLongOrNull() ?: 0L
                if (
                    previous.isNotBlank() && next.isNotBlank() &&
                    previous.all { it.isLetter() } && next.all { it.isLetter() } &&
                    frequency > 0L
                ) {
                    bigrams.getOrPut(previous) { HashMap() }[next] = frequency
                }
            }
        }

        return Model(
            wordsByLength = wordsByLength.mapValues { (_, values) ->
                values.sortedByDescending { it.frequency }
            },
            wordsByFolded = wordsByFolded,
            wordFrequency = entriesByWord.mapValues { it.value.frequency },
            bigrams = bigrams
        )
    }

    private fun loadModel(context: Context): Model {
        cachedModel?.let { return it }
        return synchronized(this) {
            cachedModel?.let { return@synchronized it }

            val dictionaryText = context.assets.open(WORDS_ASSET)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val bigramText = context.assets.open(BIGRAMS_ASSET)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }

            val model = modelFromText(dictionaryText, bigramText)
            check(model.wordFrequency.size >= 40_000) { "El diccionario español está incompleto." }
            check(model.bigrams.values.sumOf { it.size } >= 40_000) {
                "El modelo de contexto español está incompleto."
            }

            cachedModel = model
            model
        }
    }

    private fun correctToken(
        original: String,
        left: String?,
        right: String?,
        sentenceStart: Boolean,
        model: Model
    ): String {
        if (
            left == null || right == null ||
            original.length < 3 ||
            original.any { it.isDigit() || it == '\'' || it == '’' } ||
            isAllCaps(original) ||
            (original.firstOrNull()?.isUpperCase() == true && !sentenceStart)
        ) return original

        val originalLower = original.lowercase(Locale.ROOT)
        val folded = fold(originalLower)
        val isKnown = model.wordsByFolded.containsKey(folded)

        val originalLeft = pairFrequency(model, left, originalLower)
        val originalRight = pairFrequency(model, originalLower, right)

        // If a rare name or specialist term already fits both neighboring words,
        // do not replace it just because it is absent from the general dictionary.
        if (!isKnown && originalLeft >= 40L && originalRight >= 40L) return original

        // A common, already-valid word with strong support on both sides is left alone.
        if (isKnown && originalLeft >= 500L && originalRight >= 500L) return original

        val maxDistance = when {
            isKnown -> 1
            folded.length >= 8 -> 2
            else -> 1
        }

        var nearestDistance = maxDistance + 1
        val nearest = ArrayList<Entry>()

        for (length in (folded.length - maxDistance)..(folded.length + maxDistance)) {
            val entries = model.wordsByLength[length] ?: continue
            for (entry in entries) {
                if (entry.word == originalLower) continue
                val distance = editDistanceAtMost(folded, entry.folded, maxDistance)
                if (distance > maxDistance) continue

                when {
                    distance < nearestDistance -> {
                        nearestDistance = distance
                        nearest.clear()
                        nearest.add(entry)
                    }
                    distance == nearestDistance -> nearest.add(entry)
                }
            }
        }

        if (nearest.isEmpty()) return original

        val supportFloor = when {
            nearestDistance >= 2 -> 200L
            isKnown -> 100L
            else -> 30L
        }

        val candidates = nearest.mapNotNull { entry ->
            val leftCount = pairFrequency(model, left, entry.word)
            val rightCount = pairFrequency(model, entry.word, right)
            if (leftCount < supportFloor || rightCount < supportFloor) {
                null
            } else {
                val score = ln(leftCount.toDouble() + 1.0) +
                    ln(rightCount.toDouble() + 1.0) +
                    0.12 * ln(entry.frequency.toDouble() + 1.0)
                Candidate(entry, nearestDistance, leftCount, rightCount, score)
            }
        }.sortedByDescending { it.score }

        val best = candidates.firstOrNull() ?: return original
        val secondScore = candidates.getOrNull(1)?.score ?: Double.NEGATIVE_INFINITY

        if (nearestDistance >= 2) {
            // Two-character edits are risky; require frequent evidence on both sides.
            if (
                best.leftCount < 200L || best.rightCount < 200L ||
                best.entry.frequency < 1_000L ||
                (secondScore.isFinite() && best.score - secondScore < ln(5.0))
            ) return original
        } else if (isKnown) {
            val sourceScore = ln(originalLeft.toDouble() + 1.0) +
                ln(originalRight.toDouble() + 1.0) +
                0.12 * ln((model.wordFrequency[originalLower] ?: 0L).toDouble() + 1.0)
            val requiredLead = if (originalLeft >= 100L && originalRight >= 100L) ln(5.0) else ln(8.0)
            if (
                best.leftCount < 100L || best.rightCount < 100L ||
                best.score - sourceScore < requiredLead ||
                (secondScore.isFinite() && best.score - secondScore < ln(1.7))
            ) return original
        } else {
            // Unknown words require a clear best candidate, backed by both neighbors.
            if (
                best.entry.frequency < 250L ||
                (secondScore.isFinite() && best.score - secondScore < ln(2.5))
            ) return original
        }

        return preserveCase(original, best.entry.word)
    }

    private fun pairFrequency(model: Model, previous: String, next: String): Long =
        model.bigrams[previous]?.get(next) ?: 0L

    private fun editDistanceAtMost(a: String, b: String, limit: Int): Int {
        if (abs(a.length - b.length) > limit) return limit + 1
        if (a == b) return 0

        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)

        for (i in 1..a.length) {
            current[0] = i
            var rowMinimum = current[0]
            val start = maxOf(1, i - limit)
            val end = minOf(b.length, i + limit)

            for (j in 1 until start) current[j] = limit + 1
            for (j in start..end) {
                val substitution = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + substitution
                )
                rowMinimum = minOf(rowMinimum, current[j])
            }
            for (j in (end + 1)..b.length) current[j] = limit + 1
            if (rowMinimum > limit) return limit + 1

            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun fold(value: String): String {
        // Ignore accent marks for edit-distance matching, but keep ñ distinct from n.
        val protectedEnye = value.replace("ñ", "\uE000")
        val withoutMarks = Normalizer.normalize(protectedEnye, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return withoutMarks.replace("\uE000", "ñ")
    }

    private fun preserveCase(original: String, replacement: String): String {
        val letters = original.filter { it.isLetter() }
        if (letters.length > 1 && letters == letters.uppercase(Locale.ROOT)) {
            return replacement.uppercase(Locale.ROOT)
        }
        if (original.firstOrNull()?.isUpperCase() == true) {
            return replacement.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
        return replacement
    }

    private fun isAllCaps(value: String): Boolean {
        val letters = value.filter { it.isLetter() }
        return letters.length > 1 && letters == letters.uppercase(Locale.ROOT)
    }

    private fun isSentenceStart(text: String, start: Int): Boolean {
        if (start == 0) return true
        val previous = text.substring(0, start).trimEnd().lastOrNull() ?: return true
        return previous in charArrayOf('.', '!', '?', '…')
    }

    private fun containsSentenceBoundary(text: String, start: Int, end: Int): Boolean =
        if (start >= end) false else text.substring(start, end).any {
            it == '.' || it == '!' || it == '?' || it == '…'
        }
}
