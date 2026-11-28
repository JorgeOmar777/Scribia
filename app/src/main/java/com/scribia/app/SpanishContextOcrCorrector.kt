package com.scribia.app

import android.content.Context
import android.util.Log
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

/**
 * Offline Spanish OCR post-correction.
 *
 * Uses a SymSpell-style delete index to find nearby dictionary words, then ranks
 * them by frequency and the available left/right word context. A typo can still
 * be corrected when one or both bigram counts are missing from the small corpus.
 */
internal object SpanishContextOcrCorrector {
    private const val TAG = "SpanishContextOcrCorrector"
    private const val WORDS_ASSET = "dictionaries/es_50k.txt"
    private const val BIGRAMS_ASSET = "dictionaries/es_bigrams_50k.txt"

    private val tokenPattern = Regex("[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)?")
    private val validStandaloneSpanishWords = setOf("a", "y", "o", "e", "u")
    private const val mathSymbols = "=+-−*/^<>()[]{}%×÷"

    internal data class Entry(
        val word: String,
        val folded: String,
        val frequency: Long
    )

    internal data class Model(
        val wordsByLength: Map<Int, List<Entry>>,
        val wordsByFolded: Map<String, List<Entry>>,
        val wordFrequency: Map<String, Long>,
        val deleteIndex: Map<String, Set<String>>,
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
            Log.w(TAG, "No se pudo cargar el modelo español; se conserva el OCR original.", failure)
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

            val replacement = correctToken(
                original = match.value,
                left = left,
                right = right,
                previous = previous,
                current = match,
                next = next,
                text = text,
                sentenceStart = isSentenceStart(text, match.range.first),
                model = model
            )

            if (replacement == null) {
                // Remove a stray one-letter OCR fragment without leaving doubled spaces.
                while (output.isNotEmpty() && output.last() in charArrayOf(' ', '\t')) {
                    output.setLength(output.length - 1)
                }
                output.append(' ')
                copiedThrough = match.range.last + 1
                while (copiedThrough < text.length && text[copiedThrough] in charArrayOf(' ', '\t')) {
                    copiedThrough++
                }
            } else {
                output.append(replacement)
                copiedThrough = match.range.last + 1
            }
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
                if (frequency > 0L && word.isNotEmpty() && word.all { it.isLetter() }) {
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

        // SymSpell-style index: each dictionary spelling and all one-character deletes.
        // It stays much smaller than indexing every two-character deletion for every word.
        val mutableDeleteIndex = HashMap<String, MutableSet<String>>()
        wordsByFolded.keys.forEach { folded ->
            mutableDeleteIndex.getOrPut(folded) { LinkedHashSet() }.add(folded)
            for (index in folded.indices) {
                val deleted = folded.removeRange(index, index + 1)
                mutableDeleteIndex.getOrPut(deleted) { LinkedHashSet() }.add(folded)
            }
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
            deleteIndex = mutableDeleteIndex.mapValues { (_, values) -> values.toSet() },
            bigrams = bigrams
        )
    }

    private fun loadModel(context: Context): Model {
        cachedModel?.let { return it }
        return synchronized(this) {
            cachedModel?.let { return@synchronized it }

            val dictionaryText = context.assets.open(WORDS_ASSET)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }

            // Bigram coverage is useful but optional: dictionary spelling correction
            // must still work if this secondary corpus is missing or damaged.
            val bigramText = runCatching {
                context.assets.open(BIGRAMS_ASSET)
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.onFailure {
                Log.w(TAG, "No se pudo cargar el contexto de palabras; se usará el diccionario.", it)
            }.getOrDefault("")

            val model = modelFromText(dictionaryText, bigramText)
            check(model.wordFrequency.size >= 40_000) { "El diccionario español está incompleto." }
            if (model.bigrams.values.sumOf { it.size } < 40_000) {
                Log.w(TAG, "Contexto español incompleto; se usará corrección por diccionario y frecuencia.")
            }

            Log.i(
                TAG,
                "Autocorrector español activo: ${model.wordFrequency.size} palabras, " +
                    "${model.bigrams.values.sumOf { it.size }} pares contextuales."
            )
            cachedModel = model
            model
        }
    }

    /**
     * Returns null only for a clearly isolated one-letter OCR fragment.
     * Common one-letter Spanish words (a, y, o, etc.) are in the dictionary and stay.
     */
    private fun correctToken(
        original: String,
        left: String?,
        right: String?,
        previous: MatchResult?,
        current: MatchResult,
        next: MatchResult?,
        text: String,
        sentenceStart: Boolean,
        model: Model
    ): String? {
        val originalLower = original.lowercase(Locale.ROOT)

        if (shouldRemoveNoiseLetter(original, originalLower, left, right, previous, current, next, text, model)) {
            return null
        }

        if (
            original.length < 3 ||
            original.any { it.isDigit() || it == '\'' || it == '’' } ||
            isAllCaps(original) ||
            (original.firstOrNull()?.isUpperCase() == true && !sentenceStart)
        ) return original

        val folded = fold(originalLower)
        val isKnown = model.wordFrequency.containsKey(originalLower)
        val originalLeft = left?.let { pairFrequency(model, it, originalLower) } ?: 0L
        val originalRight = right?.let { pairFrequency(model, originalLower, it) } ?: 0L

        // A known spelling already supported by both neighboring words is not disturbed.
        if (isKnown && originalLeft >= 21L && originalRight >= 21L) return original

        val (nearestDistance, nearest) = findNearestCandidates(
            folded = folded,
            originalLower = originalLower,
            allowTwoEdits = !isKnown && folded.length >= 8,
            model = model
        )
        if (nearest.isEmpty()) return original

        val candidates = nearest.map { entry ->
            val leftCount = left?.let { pairFrequency(model, it, entry.word) } ?: 0L
            val rightCount = right?.let { pairFrequency(model, entry.word, it) } ?: 0L
            // Frequency gives a useful default when bigram coverage is missing.
            // Available context gets a strong vote, but a missing pair is not a veto.
            val score = 0.55 * ln(entry.frequency.toDouble() + 1.0) +
                0.95 * ln(leftCount.toDouble() + 1.0) +
                0.95 * ln(rightCount.toDouble() + 1.0) -
                0.9 * nearestDistance
            Candidate(entry, nearestDistance, leftCount, rightCount, score)
        }.sortedByDescending { it.score }

        val best = candidates.firstOrNull() ?: return original
        val second = candidates.getOrNull(1)

        if (isKnown) {
            // A valid dictionary word changes only with a clear improvement from
            // at least one available neighbor; absent bigrams are not a veto.
            if (best.leftCount == 0L && best.rightCount == 0L) return original
            val contextGain = ln((best.leftCount.toDouble() + 1.0) /
                (originalLeft.toDouble() + 1.0)) +
                ln((best.rightCount.toDouble() + 1.0) /
                    (originalRight.toDouble() + 1.0))
            if (contextGain < ln(4.0)) return original
            if (second != null && best.score - second.score < 0.25) return original
        } else {
            if (best.entry.frequency < 250L) return original

            if (nearestDistance >= 2) {
                // Two edits are riskier, but a unique, frequent candidate can still
                // correct without bigrams. When a second candidate exists, demand a
                // much larger lead if no neighboring pair was found.
                val hasContext = best.leftCount > 0L || best.rightCount > 0L
                if (
                    best.entry.frequency < 1_000L ||
                    (second != null && best.score - second.score <
                        if (hasContext) ln(2.0) else ln(5.0))
                ) return original
            } else {
                val hasContext = best.leftCount > 0L || best.rightCount > 0L
                if (second != null) {
                    val requiredLead = if (hasContext) 0.25 else 0.30
                    if (best.score - second.score < requiredLead) return original
                }
            }
        }

        return preserveCase(original, best.entry.word)
    }

    private fun shouldRemoveNoiseLetter(
        original: String,
        originalLower: String,
        left: String?,
        right: String?,
        previous: MatchResult?,
        current: MatchResult,
        next: MatchResult?,
        text: String,
        model: Model
    ): Boolean {
        if (
            original.length != 1 ||
            original.first().isUpperCase() ||
            originalLower in validStandaloneSpanishWords ||
            originalLower == "x" ||
            left == null || right == null ||
            previous == null || next == null
        ) return false

        // A lone letter in a line with digits or operators is probably a variable or unit
        // (e.g. "valor de n = 5"), not OCR noise.
        if (lineAround(text, current.range.first).any { it.isDigit() || it in mathSymbols }) return false

        val leftGap = text.substring(previous.range.last + 1, current.range.first)
        val rightGap = text.substring(current.range.last + 1, next.range.first)

        // Only remove a lowercase letter separated from words by horizontal whitespace.
        if (
            leftGap.isEmpty() || rightGap.isEmpty() ||
            leftGap.any { it != ' ' && it != '\t' } ||
            rightGap.any { it != ' ' && it != '\t' }
        ) return false

        return pairFrequency(model, left, originalLower) == 0L &&
            pairFrequency(model, originalLower, right) == 0L
    }

    private fun findNearestCandidates(
        folded: String,
        originalLower: String,
        allowTwoEdits: Boolean,
        model: Model
    ): Pair<Int, List<Entry>> {
        val possibleFolded = LinkedHashSet<String>()
        deleteKeys(folded, maxDeletes = 1).forEach { key ->
            model.deleteIndex[key]?.let { possibleFolded.addAll(it) }
        }

        var nearestDistance = 2
        val nearest = ArrayList<Entry>()
        possibleFolded.forEach { candidateFolded ->
            val distance = editDistanceAtMost(folded, candidateFolded, 1)
            if (distance > 1) return@forEach
            val entries = model.wordsByFolded[candidateFolded].orEmpty()
            entries.forEach { entry ->
                if (entry.word != originalLower) {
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
        }

        if (nearest.isNotEmpty()) return nearestDistance to nearest
        if (!allowTwoEdits) return 3 to emptyList()

        nearestDistance = 3
        val maxDistance = 2
        for (length in (folded.length - maxDistance).coerceAtLeast(1)..(folded.length + maxDistance)) {
            val entries = model.wordsByLength[length] ?: continue
            entries.forEach { entry ->
                if (entry.word != originalLower) {
                    val distance = editDistanceAtMost(folded, entry.folded, maxDistance)
                    if (distance <= maxDistance) {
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
            }
        }
        return nearestDistance to nearest
    }

    private fun deleteKeys(value: String, maxDeletes: Int): Set<String> {
        val result = LinkedHashSet<String>()
        result.add(value)
        if (maxDeletes >= 1) {
            for (first in value.indices) {
                result.add(value.removeRange(first, first + 1))
            }
        }
        return result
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

    /**
     * Context never crosses a sentence end or a line break: each scanned line is an
     * independent unit, so the last word of one line is not the "previous word" of the next.
     */
    private fun containsSentenceBoundary(text: String, start: Int, end: Int): Boolean =
        if (start >= end) false else text.substring(start, end).any {
            it == '.' || it == '!' || it == '?' || it == '…' || it == '\n' || it == '\r'
        }

    private fun lineAround(text: String, index: Int): String {
        val start = text.lastIndexOf('\n', index - 1).let { if (it < 0) 0 else it + 1 }
        val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        return text.substring(start, end)
    }
}
