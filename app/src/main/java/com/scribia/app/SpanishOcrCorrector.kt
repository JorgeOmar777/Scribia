package com.scribia.app

import android.content.Context
import android.util.Log
import java.util.Locale
import java.text.Normalizer
import kotlin.math.abs

/**
 * Conservative offline Spanish OCR post-correction.
 *
 * It only changes tokens which are not present in the Spanish frequency lexicon.
 * Candidate ranking uses edit distance first and corpus frequency second, so valid
 * words, names that are already in the lexicon, punctuation and numbers are left alone.
 */
internal object SpanishOcrCorrector {
    private const val TAG = "SpanishOcrCorrector"
    private const val ASSET_PATH = "dictionaries/es_50k.txt"
    private const val MAX_DISTANCE_FOR_SHORT_WORDS = 1
    private const val MAX_DISTANCE_FOR_LONG_WORDS = 2

    private data class Entry(
        val word: String,
        val folded: String,
        val frequency: Long
    )

    private data class Dictionary(
        val wordsByLength: Map<Int, List<Entry>>,
        val knownWords: Set<String>
    )

    private val tokenPattern = Regex("[\\p{L}\\p{N}]+")
    @Volatile
    private var cachedDictionary: Dictionary? = null

    fun correctLine(context: Context, line: String): String {
        if (line.isBlank()) return line
        return try {
            val dictionary = loadDictionary(context.applicationContext)
            tokenPattern.replace(line) { match ->
                val original = match.value
                if (original.any { it.isDigit() } || original.length < 3 || isAllCaps(original)) {
                    original
                } else {
                    val sentenceStart = isSentenceStart(line, match.range.first)
                    if (original.first().isUpperCase() && !sentenceStart) {
                        original
                    } else {
                        val replacement = findReplacement(original, dictionary)
                        if (replacement == null) original else preserveCase(original, replacement)
                    }
                }
            }
        } catch (failure: Exception) {
            Log.w(TAG, "No se pudo aplicar la corrección española; se conserva el texto OCR.", failure)
            line
        }
    }

    @Synchronized
    private fun loadDictionary(context: Context): Dictionary {
        cachedDictionary?.let { return it }

        val byLength = HashMap<Int, MutableList<Entry>>()
        val known = HashSet<String>(60_000)
        context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { sourceLine ->
                val parts = sourceLine.trim().split(Regex("\\s+"), limit = 2)
                if (parts.size == 2) {
                    val word = parts[0].lowercase(Locale.ROOT)
                    val frequency = parts[1].toLongOrNull() ?: 0L
                    if (frequency > 0 && word.length >= 2 && word.all { it.isLetter() }) {
                        val folded = fold(word)
                        if (folded.length >= 2) {
                            known.add(folded)
                            byLength.getOrPut(folded.length) { ArrayList() }
                                .add(Entry(word, folded, frequency))
                        }
                    }
                }
            }
        }

        check(known.size >= 40_000) {
            "El diccionario español está incompleto."
        }

        val ready = Dictionary(
            wordsByLength = byLength.mapValues { (_, entries) ->
                entries.sortedByDescending { it.frequency }
            },
            knownWords = known
        )
        cachedDictionary = ready
        return ready
    }

    private fun findReplacement(original: String, dictionary: Dictionary): String? {
        val folded = fold(original.lowercase(Locale.ROOT))
        if (folded.length < 3 || dictionary.knownWords.contains(folded)) return null

        val maxDistance = if (folded.length >= 7) {
            MAX_DISTANCE_FOR_LONG_WORDS
        } else {
            MAX_DISTANCE_FOR_SHORT_WORDS
        }

        var bestDistance = maxDistance + 1
        var best: Entry? = null
        var secondFrequency = 0L

        for (length in (folded.length - maxDistance)..(folded.length + maxDistance)) {
            val candidates = dictionary.wordsByLength[length] ?: continue
            for (candidate in candidates) {
                if (candidate.folded == folded) continue
                val distance = editDistanceAtMost(folded, candidate.folded, maxDistance)
                if (distance > maxDistance) continue

                when {
                    distance < bestDistance -> {
                        bestDistance = distance
                        secondFrequency = 0L
                        best = candidate
                    }
                    distance == bestDistance -> {
                        val currentBest = best
                        if (currentBest == null || candidate.frequency > currentBest.frequency) {
                            secondFrequency = currentBest?.frequency ?: secondFrequency
                            best = candidate
                        } else if (candidate.frequency > secondFrequency) {
                            secondFrequency = candidate.frequency
                        }
                    }
                }
            }
        }

        val selected = best ?: return null
        if (bestDistance == 1) {
            // Require a clear frequency lead when multiple equally-close words exist.
            if (secondFrequency > 0L && selected.frequency < secondFrequency * 1.6) return null
            return selected.word
        }

        // Two-character repairs are riskier: accept only long words with a strong,
        // common candidate and a decisive lead over the next equally-close word.
        if (
            bestDistance == 2 &&
            folded.length >= 7 &&
            selected.frequency >= 1_000L &&
            selected.frequency >= secondFrequency * 5L
        ) {
            return selected.word
        }
        return null
    }

    private fun editDistanceAtMost(a: String, b: String, limit: Int): Int {
        if (abs(a.length - b.length) > limit) return limit + 1
        if (a == b) return 0

        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)

        for (i in 1..a.length) {
            current[0] = i
            var rowMinimum = current[0]
            for (j in 1..b.length) {
                val substitution = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + substitution
                )
                rowMinimum = minOf(rowMinimum, current[j])
            }
            if (rowMinimum > limit) return limit + 1
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun fold(value: String): String {
        // Keep ñ distinct from n, but ignore acute accents and the diaeresis for matching.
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
        return previous in charArrayOf('.', '!', '?', '…', ':')
    }
}
