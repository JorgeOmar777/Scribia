package com.scribia.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Lee con "sentido común" lo que el reconocedor vio en cada renglón.
 *
 * El reconocedor devuelve, para cada fotograma, la probabilidad de cada letra. En vez de quedarse
 * con la letra más probable (que con letra fea da "sopvestos"), este lector:
 *  1. separa el renglón en palabras,
 *  2. propone las palabras del diccionario parecidas y calcula cuánto respalda cada una lo que
 *     realmente vio la red (probabilidad CTC),
 *  3. elige la mejor frase combinando eso con la probabilidad de la palabra y de la pareja de
 *     palabras en español,
 *  4. decide mayúsculas (solo al empezar oración o nombres claros),
 *  5. descarta manchas: letras sueltas de poca confianza, números que no están y renglones
 *     enteros que no parecen texto.
 *
 * Es código puro (sin Android) para poder probarlo en la computadora.
 */
internal class ScribiaLexiconReader(
    private val lexicon: ScribiaLexicon,
    private val classChars: Array<String>,
    private val settings: Settings = Settings()
) {
    internal data class Settings(
        /** Peso de la probabilidad del idioma frente a lo que vio la red. */
        val languageWeight: Double = 0.8,
        /** Castigo fijo (ln) de una palabra que no está en el diccionario. */
        val unknownWordPenalty: Double = -18.0,
        /** Peso de la pareja de palabras frente a la palabra suelta. */
        val pairWeight: Double = 0.6,
        /** Un renglón así de largo (frente al más largo) hace que el siguiente continúe la oración. */
        val fullRowFraction: Double = 0.8,
        /** Confianza mínima en la primera letra para creerle una mayúscula a mitad de oración. */
        val capitalTrust: Double = 0.99,
        /** Palabras muy comunes: una mayúscula en medio de la oración nunca es nombre propio. */
        val commonWordFrequency: Long = 200_000L,
        val maxStates: Int = 60
    )

    internal class RowSummary(
        val discard: Boolean,
        val confidence: Float,
        val words: Int,
        val knownWords: Int,
        val letters: Int
    )

    private class Token(
        val text: String,
        val start: Int,
        val end: Int,
        val confidence: Double,
        val charProbabilities: DoubleArray
    )

    private class Candidates(val words: Array<String>, val known: BooleanArray, val scores: DoubleArray)

    private class Meta(val prefix: String, val core: String, val suffix: String, val from: Int, val to: Int)

    // --- alfabeto "plegado": a/A/á/Á cuentan como la misma letra al comparar con palabras ---
    private val baseOfClass = IntArray(classChars.size)
    private val baseIndex = HashMap<Char, Int>()
    private val baseCount: Int

    init {
        val base = ArrayList<Char>()
        base.add('\u0000') // 0 = blanco de CTC (y el espacio)
        for (j in classChars.indices) {
            val c = classChars[j]
            if (j == 0 || c.isEmpty() || c == " ") {
                baseOfClass[j] = 0
                continue
            }
            val first = c[0]
            val folded = if (first.isLetter()) ScribiaLexicon.foldChar(first) else first
            var index = base.indexOf(folded)
            if (index < 0) {
                base.add(folded)
                index = base.size - 1
            }
            baseOfClass[j] = index
        }
        for (i in 1 until base.size) baseIndex[base[i]] = i
        baseCount = base.size
    }

    // --- estado de la página ---
    private var previousWord: String? = null
    private var sentenceStart = true
    private var afterTerminator = true
    private var previousTerminated = true

    // --- estado del renglón ---
    private val rowTokens = ArrayList<String>()
    private var rowStart = true
    private val rowConfidences = ArrayList<Double>()
    private var rowKnown = 0
    private var rowUnknown = 0
    private var rowLetters = 0
    private var saved = SavedState(null, true, true, true)

    private class SavedState(
        val previousWord: String?,
        val sentenceStart: Boolean,
        val afterTerminator: Boolean,
        val previousTerminated: Boolean
    )

    fun beginPage() {
        previousWord = null
        sentenceStart = true
        afterTerminator = true
        previousTerminated = true
    }

    /** Una línea en blanco entre renglones: lo que sigue es un párrafo nuevo. */
    fun paragraphBreak() {
        previousWord = null
        sentenceStart = true
        afterTerminator = true
        previousTerminated = true
    }

    /**
     * @param previousRowWasFull el renglón anterior llegaba casi hasta el margen derecho: si no
     *   terminó con punto, este renglón sigue la misma oración (no se inicia con mayúscula).
     */
    fun beginRow(previousRowWasFull: Boolean) {
        saved = SavedState(previousWord, sentenceStart, afterTerminator, previousTerminated)
        rowTokens.clear()
        rowConfidences.clear()
        rowKnown = 0
        rowUnknown = 0
        rowLetters = 0
        rowStart = true
        if (!previousRowWasFull || previousTerminated) sentenceStart = true
    }

    /** Lee un fragmento (recorte) del renglón actual y devuelve su texto. */
    fun readSegment(frames: CtcFrames): String {
        if (frames.frames == 0 || frames.classes != classChars.size) return ""
        val logProbs = foldedLogProbabilities(frames)
        val tokens = tokenize(frames)
        if (tokens.isEmpty()) return ""
        val total = frames.frames
        val metas = ArrayList<Meta>(tokens.size)
        for (i in tokens.indices) {
            val token = tokens[i]
            val from = if (i == 0) 0 else (tokens[i - 1].end + token.start) / 2 + 1
            val to = if (i == tokens.size - 1) total else (token.end + tokens[i + 1].start) / 2 + 1
            val (prefix, core, suffix) = splitPunctuation(token.text)
            metas.add(Meta(prefix, core, suffix, from, to))
        }
        val layers = ArrayList<Candidates?>(tokens.size)
        for (meta in metas) layers.add(candidatesFor(logProbs, meta))
        val chosen = bestPath(layers)

        val kept = ArrayList<String>(tokens.size)
        for (i in tokens.indices) {
            val token = tokens[i]
            val meta = metas[i]
            val pick = chosen[i]
            if (pick < 0) {
                // Token sin letras reconocibles (números, signos): se deja tal cual o se descarta.
                if (isJunkToken(raw = true, core = meta.core, known = false, confidence = token.confidence)) continue
                val text = token.text
                val isNumber = meta.core.any { it.isDigit() } && meta.core.none { it.isLetter() }
                val marker = isNumber && meta.core.length <= 2 && rowStart
                kept.add(text)
                rowTokens.add(text)
                rowStart = false
                sentenceStart = marker || TERMINATOR_OR_COLON.containsMatchIn(text)
                afterTerminator = !marker && TERMINATOR.containsMatchIn(text)
                previousTerminated = TERMINATOR_OR_COLON.containsMatchIn(text)
                previousWord = null
                continue
            }
            val layer = layers[i]!!
            val dictionaryWord = layer.words[pick]
            var word = dictionaryWord
            val known = layer.known[pick]
            if (isJunkToken(raw = false, core = meta.core, known = known, confidence = token.confidence)) continue
            val firstIndex = if (meta.prefix.length < token.charProbabilities.size) meta.prefix.length else 0
            val firstProbability = if (token.charProbabilities.isNotEmpty()) token.charProbabilities[firstIndex] else 0.0
            word = applyCase(word, meta.core, known, firstProbability, meta.prefix)
            val text = meta.prefix + word + meta.suffix
            kept.add(text)
            rowTokens.add(text)
            rowStart = false
            val ends = meta.suffix.isNotEmpty() && TERMINATOR_OR_COLON.containsMatchIn(meta.suffix)
            sentenceStart = ends
            afterTerminator = meta.suffix.isNotEmpty() && TERMINATOR.containsMatchIn(meta.suffix)
            previousTerminated = ends
            rowConfidences.add(token.confidence)
            rowLetters += meta.core.count { it.isLetter() }
            if (known) rowKnown++ else rowUnknown++
            previousWord = if (known) dictionaryWord else null
        }
        return kept.joinToString(" ")
    }

    /** Cierra el renglón. Si parece una mancha, se devuelve [RowSummary.discard] y se deshace su efecto. */
    fun endRow(): RowSummary {
        val confidence = if (rowConfidences.isEmpty()) 0.0 else rowConfidences.average()
        val discard = rowTokens.isNotEmpty() && looksLikeSmudge(confidence)
        if (discard || rowTokens.isEmpty()) {
            previousWord = saved.previousWord
            sentenceStart = saved.sentenceStart
            afterTerminator = saved.afterTerminator
            previousTerminated = saved.previousTerminated
        }
        return RowSummary(
            discard = discard,
            confidence = confidence.toFloat(),
            words = rowKnown + rowUnknown,
            knownWords = rowKnown,
            letters = rowLetters
        )
    }

    private fun looksLikeSmudge(confidence: Double): Boolean {
        if (rowLetters == 0) return false
        if (rowLetters <= 3 && confidence < 0.9 && (rowKnown == 0 || rowTokens.size == 1)) return true
        if (rowKnown == 0 && rowUnknown > 0 && confidence < 0.6) return true
        return false
    }

    // ---------------------------------------------------------------------------------------
    // Fotogramas → palabras
    // ---------------------------------------------------------------------------------------

    private fun foldedLogProbabilities(frames: CtcFrames): FloatArray {
        val out = FloatArray(frames.frames * baseCount)
        val sums = FloatArray(baseCount)
        for (t in 0 until frames.frames) {
            java.util.Arrays.fill(sums, 0f)
            val offset = t * frames.classes
            for (c in 0 until frames.classes) sums[baseOfClass[c]] += frames.probabilities[offset + c]
            val target = t * baseCount
            for (b in 0 until baseCount) out[target + b] = ln(sums[b] + 1e-7f)
        }
        return out
    }

    /** Palabras separadas por espacio (y tras "," ";" ":" pegadas a otra letra). */
    private fun tokenize(frames: CtcFrames): List<Token> {
        // 1) letras que el reconocedor eligió, con su primer y último fotograma
        val runClass = ArrayList<Int>()
        val runStart = ArrayList<Int>()
        val runEnd = ArrayList<Int>()
        val runProbability = ArrayList<Double>()
        var last = -1
        for (t in 0 until frames.frames) {
            var best = 0
            var bestValue = frames.probability(t, 0)
            for (c in 1 until frames.classes) {
                val v = frames.probability(t, c)
                if (v > bestValue) {
                    bestValue = v
                    best = c
                }
            }
            if (best != 0 && best != last) {
                runClass.add(best); runStart.add(t); runEnd.add(t); runProbability.add(bestValue.toDouble())
            } else if (best != 0 && best == last && runClass.isNotEmpty()) {
                runEnd[runEnd.size - 1] = t
                if (bestValue > runProbability[runProbability.size - 1]) runProbability[runProbability.size - 1] = bestValue.toDouble()
            }
            last = best
        }

        // 2) agrupa en palabras
        val tokens = ArrayList<Token>()
        val text = StringBuilder()
        val probs = ArrayList<Double>()
        var start = 0
        var end = 0
        fun flush() {
            if (text.isNotEmpty()) {
                tokens.add(Token(text.toString(), start, end, probs.average(), probs.toDoubleArray()))
            }
            text.setLength(0)
            probs.clear()
        }
        for (k in runClass.indices) {
            val ch = classChars[runClass[k]]
            if (ch == " ") {
                flush()
                continue
            }
            if (text.isEmpty()) start = runStart[k]
            text.append(ch)
            end = runEnd[k]
            probs.add(runProbability[k])
            val next = if (k + 1 < runClass.size) classChars[runClass[k + 1]] else ""
            if (
                ch.length == 1 && ch[0] in ",;:" && next.isNotEmpty() && next[0].isLetter() &&
                text.length >= 2 && text[text.length - 2].isLetter()
            ) flush()
        }
        flush()
        return tokens
    }

    private fun splitPunctuation(token: String): Triple<String, String, String> {
        var i = 0
        while (i < token.length && token[i] in LEADING_PUNCTUATION) i++
        var j = token.length
        while (j > i && token[j - 1] in TRAILING_PUNCTUATION) j--
        return Triple(token.substring(0, i), token.substring(i, j), token.substring(j))
    }

    private fun candidatesFor(logProbs: FloatArray, meta: Meta): Candidates? {
        val core = meta.core
        val letters = core.count { it.isLetter() }
        val digits = core.count { it.isDigit() }
        if (letters == 0 || (letters < core.length && digits >= letters && letters < 2)) return null

        val mapped = StringBuilder(core.length)
        for (ch in core) {
            mapped.append(if (ch.isDigit() && letters >= 2) DIGIT_LOOKALIKES[ch] ?: ch else ch)
        }
        val folded = ScribiaLexicon.fold(mapped.toString())
        for (ch in folded) if (!baseIndex.containsKey(ch)) return null

        val maxDistance = if (folded.length <= 3) 1 else if (folded.length <= 7) 2 else 3
        val keys = ArrayList<String>()
        keys.add(folded)
        for (near in lexicon.nearKeys(folded, maxDistance)) if (near.key != folded) keys.add(near.key)

        val scoreByWord = LinkedHashMap<String, Double>()
        var unknownScore = Double.NEGATIVE_INFINITY
        var unknownPresent = false
        val knownExact = lexicon.hasFolded(folded)
        for (key in keys) {
            var usable = true
            val sequence = IntArray(key.length)
            for (i in key.indices) {
                val index = baseIndex[key[i]]
                if (index == null) { usable = false; break }
                sequence[i] = index
            }
            if (!usable) continue
            val score = ctcLogProbability(logProbs, meta.from, meta.to, sequence)
            for (word in lexicon.wordsFor(key)) {
                val old = scoreByWord[word]
                if (old == null || score > old) scoreByWord[word] = score
            }
            if (key == folded && !knownExact) {
                unknownPresent = true
                unknownScore = score
            }
        }
        val count = scoreByWord.size + if (unknownPresent) 1 else 0
        if (count == 0) return null
        val words = Array(count) { "" }
        val known = BooleanArray(count)
        val scores = DoubleArray(count)
        var n = 0
        for ((word, score) in scoreByWord) {
            words[n] = word; known[n] = true; scores[n] = score; n++
        }
        if (unknownPresent) {
            words[n] = core; known[n] = false; scores[n] = unknownScore
        }
        return Candidates(words, known, scores)
    }

    /** Elige una palabra por token (índice dentro de sus candidatos, o -1) con Viterbi. */
    private fun bestPath(layers: List<Candidates?>): IntArray {
        val result = IntArray(layers.size) { -1 }
        var prevWords: Array<String?> = arrayOf(previousWord)
        var prevScores = doubleArrayOf(0.0)
        val kept = ArrayList<IntArray>()      // por capa con candidatos: candidatos que sobreviven
        val backs = ArrayList<IntArray>()     // por capa: estado anterior de cada sobreviviente
        val layerIndex = ArrayList<Int>()
        for (i in layers.indices) {
            val layer = layers[i] ?: continue
            val n = layer.words.size
            val score = DoubleArray(n)
            val back = IntArray(n)
            for (c in 0 until n) {
                var bestScore = Double.NEGATIVE_INFINITY
                var bestPrev = 0
                for (p in prevWords.indices) {
                    val language = if (!layer.known[c]) settings.unknownWordPenalty
                    else settings.languageWeight * lexicon.logBigram(prevWords[p], layer.words[c], settings.pairWeight)
                    val total = prevScores[p] + layer.scores[c] + language
                    if (total > bestScore) { bestScore = total; bestPrev = p }
                }
                score[c] = bestScore
                back[c] = bestPrev
            }
            val order = (0 until n).sortedByDescending { score[it] }
            val survivors = order.take(settings.maxStates).toIntArray()
            kept.add(survivors)
            backs.add(IntArray(survivors.size) { back[survivors[it]] })
            layerIndex.add(i)
            prevScores = DoubleArray(survivors.size) { score[survivors[it]] }
            prevWords = Array(survivors.size) { s ->
                val c = survivors[s]
                if (layer.known[c]) layer.words[c] else null
            }
        }
        if (layerIndex.isEmpty()) return result
        var state = 0
        var bestFinal = Double.NEGATIVE_INFINITY
        for (s in prevScores.indices) if (prevScores[s] > bestFinal) { bestFinal = prevScores[s]; state = s }
        for (k in layerIndex.indices.reversed()) {
            result[layerIndex[k]] = kept[k][state]
            state = backs[k][state]
        }
        return result
    }

    private fun ctcLogProbability(logProbs: FloatArray, from: Int, to: Int, sequence: IntArray): Double {
        val frames = to - from
        if (frames <= 0 || sequence.isEmpty()) return NEGATIVE
        val states = 2 * sequence.size + 1
        val ext = IntArray(states)
        for (i in sequence.indices) ext[2 * i + 1] = sequence[i]
        var prev = DoubleArray(states) { NEGATIVE }
        var cur = DoubleArray(states)
        prev[0] = logProbs[from * baseCount].toDouble()
        prev[1] = logProbs[from * baseCount + ext[1]].toDouble()
        for (t in from + 1 until to) {
            val row = t * baseCount
            for (s in 0 until states) {
                var v = prev[s]
                if (s >= 1) v = logAdd(v, prev[s - 1])
                if (s >= 2 && ext[s] != 0 && ext[s] != ext[s - 2]) v = logAdd(v, prev[s - 2])
                cur[s] = v + logProbs[row + ext[s]]
            }
            val swap = prev; prev = cur; cur = swap
        }
        return logAdd(prev[states - 1], prev[states - 2])
    }

    private fun logAdd(a: Double, b: Double): Double {
        val hi = if (a > b) a else b
        val diff = abs(a - b)
        return if (diff > 30.0) hi else hi + ln(1.0 + exp(-diff))
    }

    // ---------------------------------------------------------------------------------------
    // Reglas de "sentido común"
    // ---------------------------------------------------------------------------------------

    /** true si el fragmento es casi seguro una mancha o un símbolo que no está escrito. */
    private fun isJunkToken(raw: Boolean, core: String, known: Boolean, confidence: Double): Boolean {
        val letters = core.count { it.isLetter() }
        val digits = core.count { it.isDigit() }
        if (raw) {
            if (letters == 0) {
                if (digits == 0) return confidence < 0.9 && core.length <= 2
                if (rowStart && digits <= 2) return false // "1", "2": numeración de lista
                if (digits >= 2 && confidence >= 0.7) return false // número de verdad
                return confidence < 0.95
            }
            return confidence < 0.8
        }
        if (!known) {
            val length = core.length
            if (length <= 2 && confidence < 0.85) return true
            if (length <= 3 && confidence < 0.6) return true
            if (length <= 5 && confidence < 0.45) return true
        }
        return false
    }

    private fun applyCase(word: String, core: String, known: Boolean, firstProbability: Double, prefix: String): String {
        val letters = core.filter { it.isLetter() }
        if (letters.isEmpty()) return word
        val upperFirst = core[0].isUpperCase()
        val allCaps = letters.length >= 2 && letters.all { it.isUpperCase() }
        if (known) {
            if (allCaps) return word.uppercase(Locale.ROOT)
            if (upperFirst) {
                val openQuote = prefix.isNotEmpty() && prefix.last() in "\"“«"
                if (sentenceStart || openQuote) return capitalize(word)
                if (firstProbability >= settings.capitalTrust && lexicon.frequencyOf(word) < settings.commonWordFrequency) {
                    return capitalize(word)
                }
                return word
            }
            if (afterTerminator) return capitalize(word)
            return word
        }
        if (allCaps) return core
        return core.substring(0, 1) + core.substring(1).lowercase(Locale.ROOT)
    }

    private fun capitalize(word: String): String =
        if (word.isEmpty()) word else word.substring(0, 1).uppercase(Locale.ROOT) + word.substring(1)

    private companion object {
        const val NEGATIVE = -1e9
        const val LEADING_PUNCTUATION = "¿¡([\"“«'-"
        const val TRAILING_PUNCTUATION = ".,;:!?)]\"”»'-"
        val TERMINATOR = Regex("[.!?…]")
        val TERMINATOR_OR_COLON = Regex("[.!?:…]")
        val DIGIT_LOOKALIKES = mapOf(
            '5' to 's', '0' to 'o', '1' to 'l', '8' to 'b', '6' to 'b', '2' to 'z', '4' to 'a', '7' to 't'
        )
    }
}
