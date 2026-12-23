package com.scribia.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

/**
 * Vista del diccionario español pensada para corregir lo que lee la cámara:
 * palabras por forma "plegada" (sin mayúsculas ni acentos), búsqueda de palabras parecidas y
 * probabilidades de palabra suelta y de pareja de palabras.
 */
internal class ScribiaLexicon(model: SpanishContextOcrCorrector.Model) {
    private val frequency: Map<String, Long> = model.wordFrequency
    private val bigrams: Map<String, Map<String, Long>> = model.bigrams
    private val totalFrequency: Double = frequency.values.sumOf { it.toDouble() }.coerceAtLeast(1.0)

    /** Palabras (en minúsculas, con su acento) que comparten la misma forma plegada. */
    private val wordsByFolded = HashMap<String, MutableList<String>>(frequency.size * 2)
    private val keysByLength: Array<MutableList<String>>
    private val nearCache = HashMap<String, List<NearKey>>()

    internal class NearKey(val key: String, val distance: Int)

    init {
        var longest = 0
        for (word in frequency.keys) {
            if (word in OBSOLETE_ACCENTS) continue
            val folded = fold(word)
            if (folded.isEmpty() || !folded.all { it in 'a'..'z' || it == 'ñ' }) continue
            wordsByFolded.getOrPut(folded) { ArrayList(1) }.add(word)
            if (folded.length > longest) longest = folded.length
        }
        keysByLength = Array(longest + 1) { ArrayList<String>() }
        for (key in wordsByFolded.keys) keysByLength[key.length].add(key)
    }

    fun isKnown(word: String): Boolean = frequency.containsKey(word)

    fun frequencyOf(word: String): Long = frequency[word] ?: 0L

    /** Palabras del diccionario cuya forma plegada es exactamente [folded]. */
    fun wordsFor(folded: String): List<String> = wordsByFolded[folded] ?: emptyList()

    fun hasFolded(folded: String): Boolean = wordsByFolded.containsKey(folded)

    /** ln de la probabilidad de la palabra suelta (-20 si no existe). */
    fun logUnigram(word: String): Double {
        val count = frequency[word] ?: return UNKNOWN_LOG_PROBABILITY
        return ln(count / totalFrequency)
    }

    /**
     * ln de la probabilidad de [word] justo después de [previous]: mezcla la pareja de palabras
     * (peso [lambda]) con la palabra suelta.
     */
    fun logBigram(previous: String?, word: String, lambda: Double): Double {
        val unigram = Math.exp(logUnigram(word))
        val previousCount = if (previous == null) null else frequency[previous]
        if (previous == null || previousCount == null) return ln(unigram + 1e-12)
        val pair = bigrams[previous]?.get(word) ?: 0L
        val conditional = pair.toDouble() / maxOf(previousCount, 1L).toDouble()
        return ln(lambda * minOf(conditional, 1.0) + (1.0 - lambda) * unigram + 1e-12)
    }

    /** Formas plegadas del diccionario a [maxDistance] letras (o menos) de [folded]. */
    fun nearKeys(folded: String, maxDistance: Int): List<NearKey> {
        val cacheKey = "$maxDistance|$folded"
        nearCache[cacheKey]?.let { return it }
        val found = ArrayList<NearKey>()
        val rowA = IntArray(MAX_KEY_LENGTH + 2)
        val rowB = IntArray(MAX_KEY_LENGTH + 2)
        val lowest = maxOf(1, folded.length - maxDistance)
        val highest = min(keysByLength.size - 1, folded.length + maxDistance)
        for (length in lowest..highest) {
            for (key in keysByLength[length]) {
                val d = boundedDistance(folded, key, maxDistance, rowA, rowB)
                if (d <= maxDistance) found.add(NearKey(key, d))
            }
        }
        if (nearCache.size > 4_000) nearCache.clear()
        nearCache[cacheKey] = found
        return found
    }

    /** Distancia de Levenshtein; devuelve limit + 1 en cuanto se sabe que la supera. */
    private fun boundedDistance(a: String, b: String, limit: Int, rowA: IntArray, rowB: IntArray): Int {
        val n = a.length
        val m = b.length
        if (abs(n - m) > limit) return limit + 1
        if (m > MAX_KEY_LENGTH || n > MAX_KEY_LENGTH) return limit + 1
        var previous = rowA
        var current = rowB
        for (j in 0..m) previous[j] = j
        for (i in 1..n) {
            current[0] = i
            var rowMinimum = i
            val ca = a[i - 1]
            for (j in 1..m) {
                var value = previous[j - 1] + if (ca == b[j - 1]) 0 else 1
                val deletion = previous[j] + 1
                if (deletion < value) value = deletion
                val insertion = current[j - 1] + 1
                if (insertion < value) value = insertion
                current[j] = value
                if (value < rowMinimum) rowMinimum = value
            }
            if (rowMinimum > limit) return limit + 1
            val swap = previous
            previous = current
            current = swap
        }
        return min(previous[m], limit + 1)
    }

    companion object {
        const val UNKNOWN_LOG_PROBABILITY = -20.0
        private const val MAX_KEY_LENGTH = 40

        private var sharedFor: SpanishContextOcrCorrector.Model? = null
        private var shared: ScribiaLexicon? = null

        /** Construir el índice del diccionario cuesta; se reutiliza mientras el modelo sea el mismo. */
        @Synchronized
        fun forModel(model: SpanishContextOcrCorrector.Model): ScribiaLexicon {
            val current = shared
            if (current != null && sharedFor === model) return current
            return ScribiaLexicon(model).also {
                shared = it
                sharedFor = model
            }
        }

        /** Ortografías con acento que la RAE ya no usa ("sólo", "éste"): no se proponen nunca. */
        private val OBSOLETE_ACCENTS = setOf(
            "sólo", "éste", "ése", "aquél", "ésta", "ésa", "aquélla",
            "éstos", "ésos", "aquéllos", "éstas", "ésas", "aquéllas", "guión", "truhán"
        )

        /** Minúsculas y sin acentos (la ñ se conserva: no es una "n" con adorno). */
        fun fold(value: String): String {
            val builder = StringBuilder(value.length)
            for (ch in value.lowercase(Locale.ROOT)) builder.append(foldChar(ch))
            return builder.toString()
        }

        fun foldChar(ch: Char): Char = when (ch) {
            'á', 'Á' -> 'a'
            'é', 'É' -> 'e'
            'í', 'Í' -> 'i'
            'ó', 'Ó' -> 'o'
            'ú', 'Ú', 'ü', 'Ü' -> 'u'
            else -> ch.lowercaseChar()
        }
    }
}
