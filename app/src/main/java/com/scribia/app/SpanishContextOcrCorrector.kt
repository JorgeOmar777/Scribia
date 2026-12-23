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

    private val tokenPattern = Regex("[\\p{L}\\p{M}0-9]+(?:['’][\\p{L}\\p{M}0-9]+)?")
    private val listMarker = Regex("[\\s\\d\\p{Punct}•·–—]+|\\s*[A-Za-z][.)]\\s*")
    private val validStandaloneSpanishWords = setOf("a", "y", "o", "e", "u")
    private const val mathSymbols = "=+-−*/^<>()[]{}%×÷"

    /** Unknown words are only replaced by dictionary words at least this frequent. */
    private const val MIN_CANDIDATE_FREQUENCY = 120L

    /** Spellings the current RAE norm does not accent ("solo", "este"): never produced. */
    private val obsoleteAccentSpellings = setOf(
        "sólo", "éste", "ése", "aquél", "ésta", "ésa", "aquélla",
        "éstos", "ésos", "aquéllos", "éstas", "ésas", "aquéllas", "guión", "truhán"
    )

    /** Words this frequent are never taken for names when capitalised mid-sentence. */
    private const val COMMON_WORD_FREQUENCY = 200_000L

    /** Letter pairs (sorted) that handwriting and the recognizer commonly confuse. */
    private val confusablePairs = setOf(
        "ao", "ae", "eo", "ce", "co", "ac", "uv", "nu", "ou", "mn", "nr", "il", "it", "lt",
        "gq", "gy", "qy", "cg", "bh", "hn", "hk", "sz", "fr", "ft", "rv", "dl", "ij"
    )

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

    /** The cached dictionary + word-pair model, for readers that need the dictionary itself. */
    internal fun sharedModel(context: Context): Model = loadModel(context.applicationContext)

    /** Pure overload used by local unit tests as well as the Android runtime. */
    internal fun correctText(text: String, model: Model): String {
        if (text.isBlank()) return text
        // Drop unsupported OCR glyphs before tokenization. This also rejoins a word when a
        // replacement box or decorative symbol was inserted between two of its letters.
        val source = sanitizeOcrSymbols(text)
        val matches = tokenPattern.findAll(source).toList()
        if (matches.isEmpty()) return source

        // Primera pasada: corrige con las palabras reconocidas originalmente.
        // Segunda pasada: vuelve a evaluar cada palabra usando también las correcciones vecinas.
        // Esto permite resolver errores encadenados como "de Sos concocentes" -> "de sus componentes".
        var replacements: List<String?> = matches.map { it.value }
        for (pass in 0 until 2) {
            val contextSnapshot = replacements
            val nextReplacements = ArrayList<String?>(matches.size)

            matches.forEachIndexed { index, match ->
                fun neighborWord(direction: Int): String? {
                    var cursor = index + direction
                    while (cursor in matches.indices) {
                        val candidateMatch = matches[cursor]
                        val sentenceBoundary = if (direction < 0) {
                            containsSentenceBoundary(source, candidateMatch.range.last + 1, match.range.first)
                        } else {
                            containsSentenceBoundary(source, match.range.last + 1, candidateMatch.range.first)
                        }
                        if (sentenceBoundary) return null

                        val candidate = contextSnapshot[cursor]
                        if (!candidate.isNullOrBlank()) {
                            return candidate.lowercase(Locale.ROOT)
                        }
                        // Skip a fragment discarded as OCR noise and look for the next useful word.
                        cursor += direction
                    }
                    return null
                }

                val replacement = correctToken(
                    original = match.value,
                    left = neighborWord(-1),
                    right = neighborWord(1),
                    previous = matches.getOrNull(index - 1),
                    current = match,
                    next = matches.getOrNull(index + 1),
                    text = source,
                    sentenceStart = isSentenceStart(source, match.range.first),
                    model = model
                )
                nextReplacements.add(replacement)
            }

            if (nextReplacements == replacements) break
            replacements = nextReplacements
        }

        val output = StringBuilder(source.length)
        var copiedThrough = 0
        matches.forEachIndexed { index, match ->
            output.append(source, copiedThrough, match.range.first)
            val replacement = replacements[index]

            if (replacement == null) {
                // Remove an obvious OCR fragment. If it is the only token on the handwritten
                // row, remove that whole row instead of leaving a blank line made by the debris.
                val lineStart = source.lastIndexOf('\n', match.range.first - 1) + 1
                val lineEnd = source.indexOf('\n', match.range.last + 1)
                    .let { if (it < 0) source.length else it }
                val prefixOnLine = source.substring(lineStart, match.range.first)
                val suffixOnLine = source.substring(match.range.last + 1, lineEnd)
                if (prefixOnLine.isBlank() && suffixOnLine.isBlank()) {
                    copiedThrough = if (lineEnd < source.length) lineEnd + 1 else lineEnd
                    return@forEachIndexed
                }

                while (output.isNotEmpty() && output.last() in charArrayOf(' ', '\t')) {
                    output.setLength(output.length - 1)
                }
                if (
                    output.isNotEmpty() &&
                    output.last() !in charArrayOf(' ', '\t', '\n', '\r')
                ) output.append(' ')
                copiedThrough = match.range.last + 1
                while (copiedThrough < source.length && source[copiedThrough] in charArrayOf(' ', '\t')) {
                    copiedThrough++
                }
            } else {
                output.append(replacement)
                copiedThrough = match.range.last + 1
            }
        }

        output.append(source, copiedThrough, source.length)
        return output.toString()
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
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
                    // The corpus lists some pairs twice; keep the larger count, not the last one.
                    val row = bigrams.getOrPut(previous) { HashMap() }
                    if (frequency > (row[next] ?: 0L)) row[next] = frequency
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
     *
     * Handwriting OCR typically produces (1) words that are not in the dictionary because one
     * or two letters were confused (o/e/a, u/v, i/l...), (2) random capital letters in the
     * middle of a sentence, and (3) missing accents. Each case has its own rule.
     */
    private val allowedOcrSeparators =
        " \t\r\n.,;:!?¿¡…-–—()[]{}'’\"“”«»/%+=−×÷*^_#@|~•·°ºª€$√π∞≤≥≠±".toSet()

    /**
     * Keeps Spanish letters, digits, whitespace, normal punctuation and familiar math marks.
     * Unsupported symbols (emoji, private-use icons and replacement boxes) are removed.
     * If one of those symbols split a word, removing it lets the corrector see the full token.
     */
    private fun sanitizeOcrSymbols(text: String): String = buildString(text.length) {
        text.forEach { character ->
            val type = Character.getType(character)
            val isCombiningMark = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            if (character.isLetterOrDigit() || character.isWhitespace() ||
                isCombiningMark || character in allowedOcrSeparators
            ) {
                append(character)
            }
        }
    }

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

        val letterCount = original.count { it.isLetter() }
        if (
            original.length < 2 ||
            letterCount < 2 ||
            original.all { it.isDigit() } ||
            original.any { it == '\'' || it == '’' } ||
            isAllCaps(original)
        ) return original

        val midSentenceCapital = original.first().isUpperCase() && !sentenceStart
        val folded = fold(originalLower)
        val isKnownWord = model.wordFrequency.containsKey(originalLower) ||
            isInflectionOfKnownWord(originalLower, model)
        val corrected: String? = when {
            model.wordFrequency.containsKey(originalLower) ->
                correctKnownWord(original, originalLower, folded, left, right, midSentenceCapital, model)
            // The 50 000-word list lacks many valid plurals and feminines ("formados"): a form
            // derived from a listed word is Spanish, not an OCR error.
            isInflectionOfKnownWord(originalLower, model) -> null
            else ->
                correctUnknownWord(original, originalLower, folded, left, right, midSentenceCapital, model)
        }
        if (corrected == null) {
            // The dictionary and contextual correction remain conservative with unfamiliar words.
            // Only clearly un-Spanish OCR debris is removed; valid rare words and names stay intact.
            return if (!isKnownWord && looksLikeOcrDebris(original, left, right, text, current, model)) {
                null
            } else {
                original
            }
        }

        return applyCase(original, corrected, midSentenceCapital)
    }

    private fun looksLikeOcrDebris(
        original: String,
        left: String?,
        right: String?,
        text: String,
        current: MatchResult,
        model: Model
    ): Boolean {
        // Preserve any capitalised unknown token: it may be a surname, place, acronym or name.
        // Also keep numerals and isolated unknown words with no context: they may be headings,
        // technical terms or abbreviations. Only discard a vowel-less fragment when it is
        // surrounded by recognized text on this row or on the immediately adjacent rows.
        if (original.any { it.isUpperCase() } || original.any { it.isDigit() }) return false
        val normalized = fold(original.lowercase(Locale.ROOT))
        if (normalized.length < 3 || normalized.any { it in "aeiouü" }) return false

        fun hasKnownWord(line: String): Boolean = tokenPattern.findAll(line).any { token ->
            val word = token.value.lowercase(Locale.ROOT)
            model.wordFrequency.containsKey(word) || isInflectionOfKnownWord(word, model)
        }

        if (listOfNotNull(left, right).any { word ->
                model.wordFrequency.containsKey(word) || isInflectionOfKnownWord(word, model)
            }
        ) return true

        val lineStart = text.lastIndexOf('\n', current.range.first - 1) + 1
        val lineEnd = text.indexOf('\n', current.range.last + 1)
            .let { if (it < 0) text.length else it }

        val previousLine = if (lineStart > 0) {
            val previousEnd = lineStart - 1
            val previousStart = text.lastIndexOf('\n', previousEnd - 1) + 1
            text.substring(previousStart, previousEnd)
        } else ""
        val nextLine = if (lineEnd < text.length) {
            val nextStart = lineEnd + 1
            val nextEnd = text.indexOf('\n', nextStart)
                .let { if (it < 0) text.length else it }
            text.substring(nextStart, nextEnd)
        } else ""

        return hasKnownWord(previousLine) || hasKnownWord(nextLine)
    }

    /** A word that is in the dictionary changes only with clear evidence. */
    private fun correctKnownWord(
        original: String,
        originalLower: String,
        folded: String,
        left: String?,
        right: String?,
        midSentenceCapital: Boolean,
        model: Model
    ): String? {
        val originalFrequency = model.wordFrequency[originalLower] ?: 0L

        // Handwriting rarely carries accents: "fisico" -> "físico" when the accented
        // spelling is clearly the usual one.
        if (original.length >= 3 && originalLower == folded) {
            val accented = model.wordsByFolded[folded].orEmpty()
                .filter {
                    it.word != originalLower && it.word !in obsoleteAccentSpellings &&
                        it.frequency >= 4 * originalFrequency
                }
                .maxByOrNull { it.frequency }
            if (accented != null) return accented.word
        }

        // A capitalised word in the middle of a sentence may be a real name: leave it, except
        // for very common words ("Un", "Los") where the capital is just handwriting.
        // A common word capitalized by OCR ("Un", "Los") is normalized immediately.
        // Less common capitalized words may be names, so they are changed only after the
        // unusually strong contextual checks below (e.g. "de Sos" -> "de sus").
        if (midSentenceCapital && originalFrequency >= COMMON_WORD_FREQUENCY) {
            return originalLower
        }

        val originalLeft = left?.let { pairFrequency(model, it, originalLower) } ?: 0L
        val originalRight = right?.let { pairFrequency(model, originalLower, it) } ?: 0L

        // A known spelling already supported by both neighboring words is not disturbed.
        if (originalLeft >= 21L && originalRight >= 21L) return null
        // Supported by one neighbour: it needs overwhelming evidence from the context to change.
        val minimumGain = when {
            midSentenceCapital -> ln(100.0)
            originalLeft >= 21L || originalRight >= 21L -> ln(30.0)
            else -> ln(8.0)
        }

        // A valid word is only swapped for one that handwriting plausibly confuses with it
        // (a/o/e, u/v, accent only...). Any other edit would just rewrite what the person wrote.
        val near = findNearWords(folded, originalLower, model)
            .filter { (entry, _) ->
                // Accent variants are handled only by the accent rule above.
                entry.folded != folded && weightedDistance(folded, entry.folded, 0.9) <= 0.9
            }
        if (near.isEmpty()) return null

        val candidates = near.map { (entry, distance) ->
            val leftCount = left?.let { pairFrequency(model, it, entry.word) } ?: 0L
            val rightCount = right?.let { pairFrequency(model, entry.word, it) } ?: 0L
            val score = 0.55 * ln(entry.frequency.toDouble() + 1.0) +
                0.95 * ln(leftCount.toDouble() + 1.0) +
                0.95 * ln(rightCount.toDouble() + 1.0) -
                0.9 * distance
            Candidate(entry, distance, leftCount, rightCount, score)
        }.sortedByDescending { it.score }

        val best = candidates.firstOrNull() ?: return null
        val second = candidates.getOrNull(1)

        // Absent bigrams are not a veto, but a change needs context support.
        if (best.leftCount == 0L && best.rightCount == 0L) return null
        val contextGain = ln((best.leftCount.toDouble() + 1.0) / (originalLeft.toDouble() + 1.0)) +
            ln((best.rightCount.toDouble() + 1.0) / (originalRight.toDouble() + 1.0))
        // Swapping only a grammatical ending of a valid word (explicó/explica, formados/formadas)
        // changes tense, gender or number: bigram counts cannot justify that, so it is never done.
        // Other one-letter swaps (explican/explicar: n and r look alike) keep the normal bar.
        val candidateFolded = best.entry.folded
        val endingSwap = folded.length >= 4 && candidateFolded.length == folded.length &&
            commonPrefixLength(folded, candidateFolded) >= folded.length - 2 &&
            (folded.length - 2 until folded.length).all { i ->
                folded[i] == candidateFolded[i] || (folded[i] in "aoes" && candidateFolded[i] in "aoes")
            }
        if (endingSwap || contextGain < minimumGain) return null
        if (second != null && best.score - second.score < 0.25) return null
        // Never trade a pair that is well attested for one that is clearly worse on the other
        // side ("es real" must not become "el real" because of the word before it).
        if (right != null && originalRight >= 21L && best.rightCount * 4 < originalRight) return null
        if (left != null && originalLeft >= 21L && best.leftCount * 4 < originalLeft) return null

        // A capitalized token might be a proper name. Only override it when a very
        // frequent alternative is overwhelmingly supported by the phrase around it.
        if (midSentenceCapital) {
            if (best.entry.frequency < maxOf(3_000L, originalFrequency * 5L)) return null
            if (maxOf(best.leftCount, best.rightCount) < 100L) return null
        }

        if (original.length == 2) {
            // Two-letter words ("da la" -> "de la") are the easiest to damage: demand an
            // overwhelming, frequent pair.
            if (contextGain < ln(100.0) || maxOf(best.leftCount, best.rightCount) < 5_000L) return null
        }
        return best.entry.word
    }

    /**
     * A word that is not in the dictionary is probably an OCR error. Candidates are ranked with
     * a weighted edit distance where letters that handwriting makes look alike are cheap to swap.
     */
    private fun correctUnknownWord(
        original: String,
        originalLower: String,
        folded: String,
        left: String?,
        right: String?,
        midSentenceCapital: Boolean,
        model: Model
    ): String? {
        if (folded.length < 3) return null

        var maxCost = when {
            folded.length <= 5 -> 1.0
            folded.length <= 8 -> 1.5
            else -> minOf(0.3 * folded.length, 3.0)
        }
        // A capitalised word mid-sentence may be a real name (Newton, Darwin): only a
        // single, very frequent substitution is accepted.
        if (midSentenceCapital) maxCost = minOf(maxCost, 1.0)

        val found = findWeightedCandidates(folded, originalLower, maxCost, model)
        if (found.isEmpty()) return null

        val scored = found.map { (entry, cost) ->
            val leftCount = left?.let { pairFrequency(model, it, entry.word) } ?: 0L
            val rightCount = right?.let { pairFrequency(model, entry.word, it) } ?: 0L
            // For a word that is not Spanish the edit evidence matters more than raw
            // frequency: "guarda" (one confusable letter) must beat "cuando" (two edits).
            // Context counts are huge numbers: damp them so they help to choose between
            // equally close candidates without outweighing the letters themselves.
            val score = 0.25 * ln(entry.frequency.toDouble() + 1.0) +
                0.6 * ln(leftCount.toDouble() + 1.0) +
                0.6 * ln(rightCount.toDouble() + 1.0) -
                3.0 * cost
            Triple(entry, cost, score)
        }.sortedByDescending { it.third }

        val (best, bestCost, bestScore) = scored.first()
        if (best.frequency < MIN_CANDIDATE_FREQUENCY) return null
        if (midSentenceCapital && (best.frequency < 3_000L || best.folded.length != folded.length)) return null

        val supported = (left != null && pairFrequency(model, left, best.word) > 0L) ||
            (right != null && pairFrequency(model, best.word, right) > 0L)
        val runnerUpCost = scored.drop(1).firstOrNull { it.first.folded != best.folded }?.second
        when {
            // Only confusable letters differ: very likely the intended word.
            bestCost <= 0.5 -> Unit
            // One real edit: needs a common word, since the intended one may not be in the
            // dictionary at all.
            bestCost <= 1.05 -> if (best.frequency < 3_000L && !supported) return null
            // Several edits: a neighbour must support it, or it must be far closer than any
            // other option for a long word.
            else -> {
                val farCloser = folded.length >= 9 && runnerUpCost != null && runnerUpCost - bestCost >= 0.9
                if (best.frequency < 300L || !(supported || farCloser)) return null
            }
        }

        // Accent variants of the same word are not competitors of each other.
        val runnerUp = scored.drop(1).firstOrNull { it.first.folded != best.folded }
        if (runnerUp != null) {
            val scoreLead = bestScore - runnerUp.third
            val clearlyCloser = runnerUp.second - bestCost >= 0.9
            // Inflections of the same stem (física/físico) cannot be told apart without more
            // context; for a word that is not Spanish, a close variant still beats the garbage.
            val sameStem = commonPrefixLength(best.folded, runnerUp.first.folded) >=
                maxOf(3, folded.length - 2)
            if (scoreLead < 0.3 && !clearlyCloser && !sameStem) return null
        }
        return best.word
    }

    /**
     * Plurals ("formados" from "formado", "ciclos" from "ciclo") missing from the list. Only the
     * plural ending is considered: o/a swaps are exactly what handwriting confuses.
     */
    private fun isInflectionOfKnownWord(word: String, model: Model): Boolean {
        if (word.length < 5 || !word.endsWith("s")) return false
        val bases = ArrayList<String>()
        bases.add(word.dropLast(1))
        if (word.endsWith("es")) bases.add(word.dropLast(2))
        if (word.endsWith("ces")) bases.add(word.dropLast(3) + "z")
        return bases.any { (model.wordFrequency[it] ?: 0L) >= 50L }
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return i
    }

    private fun findWeightedCandidates(
        folded: String,
        originalLower: String,
        maxCost: Double,
        model: Model
    ): List<Pair<Entry, Double>> {
        val result = ArrayList<Pair<Entry, Double>>()
        for (length in (folded.length - 2).coerceAtLeast(2)..(folded.length + 2)) {
            val entries = model.wordsByLength[length] ?: continue
            for (entry in entries) {
                // Lists are sorted by descending frequency: stop at very rare words.
                if (entry.frequency < MIN_CANDIDATE_FREQUENCY) break
                if (entry.word == originalLower || entry.word in obsoleteAccentSpellings) continue
                val cost = weightedDistance(folded, entry.folded, maxCost)
                if (cost <= maxCost) result.add(entry to cost)
            }
        }
        return result
    }

    /**
     * Damerau/OSA edit distance with cheap substitutions between letters that handwriting
     * (and the recognizer) often swaps. Returns more than [limit] when it is exceeded.
     */
    private fun weightedDistance(a: String, b: String, limit: Double): Double {
        if (abs(a.length - b.length) > limit) return limit + 1.0
        val m = b.length
        var beforePrevious = DoubleArray(m + 1)
        var previous = DoubleArray(m + 1) { it.toDouble() }
        var current = DoubleArray(m + 1)

        for (i in 1..a.length) {
            current[0] = i.toDouble()
            var rowMinimum = current[0]
            for (j in 1..m) {
                val substitution = substitutionCost(a[i - 1], b[j - 1])
                var best = minOf(
                    previous[j] + 1.0,
                    current[j - 1] + 1.0,
                    previous[j - 1] + substitution
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = minOf(best, beforePrevious[j - 2] + 0.8)
                }
                current[j] = best
                if (best < rowMinimum) rowMinimum = best
            }
            if (rowMinimum > limit) return limit + 1.0
            val recycled = beforePrevious
            beforePrevious = previous
            previous = current
            current = recycled
        }
        return previous[m]
    }

    private fun substitutionCost(x: Char, y: Char): Double = when {
        x == y -> 0.0
        isCommonDigitConfusion(x, y) -> 0.35
        pairKey(x, y) in confusablePairs -> 0.45
        else -> 1.0
    }

    /** High-confidence OCR substitutions, applied only inside a token containing letters. */
    private fun isCommonDigitConfusion(x: Char, y: Char): Boolean {
        val likelyLetters = when (x) {
            '0' -> "o"
            '1' -> "il"
            '2' -> "z"
            '3' -> "e"
            '4' -> "a"
            '5' -> "s"
            '6' -> "g"
            '7' -> "t"
            '8' -> "b"
            '9' -> "g"
            else -> ""
        }
        return y in likelyLetters
    }

    private fun pairKey(x: Char, y: Char): String =
        if (x < y) "$x$y" else "$y$x"

    private fun applyCase(original: String, replacement: String, midSentenceCapital: Boolean): String {
        if (original.first().isUpperCase()) {
            // A random capital in the middle of a sentence is OCR noise, not a name.
            if (midSentenceCapital) return replacement
            return replacement.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
        return replacement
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
            original.first().isDigit() ||
            originalLower in validStandaloneSpanishWords ||
            originalLower == "x"
        ) return false

        // A lone letter in a line with digits or operators is probably a variable or unit
        // (e.g. "valor de n = 5"), not OCR noise.
        if (lineAround(text, current.range.first).any { it.isDigit() || it in mathSymbols }) return false

        val previousOnLine = previous?.takeIf {
            !containsSentenceBoundary(text, it.range.last + 1, current.range.first)
        }
        val nextOnLine = next?.takeIf {
            !containsSentenceBoundary(text, current.range.last + 1, it.range.first)
        }

        // A one-letter fragment at the beginning/end of a normal text line, or on a line alone,
        // has no grammatical role unless it is one of the valid Spanish single-letter words.
        if (previousOnLine == null || nextOnLine == null) return true

        val leftGap = text.substring(previousOnLine.range.last + 1, current.range.first)
        val rightGap = text.substring(current.range.last + 1, nextOnLine.range.first)
        if (
            leftGap.isEmpty() || rightGap.isEmpty() ||
            leftGap.any { it != ' ' && it != '\t' } ||
            rightGap.any { it != ' ' && it != '\t' }
        ) return false

        val leftWord = previousOnLine.value.lowercase(Locale.ROOT)
        val rightWord = nextOnLine.value.lowercase(Locale.ROOT)
        return pairFrequency(model, leftWord, originalLower) == 0L &&
            pairFrequency(model, originalLower, rightWord) == 0L
    }

    /**
     * Dictionary words at most one edit away (accent variants count as distance 0), so that a
     * word with an accented twin such as "da"/"dá" can still be compared with "de".
     */
    private fun findNearWords(
        folded: String,
        originalLower: String,
        model: Model
    ): List<Pair<Entry, Int>> {
        val possibleFolded = LinkedHashSet<String>()
        deleteKeys(folded, maxDeletes = 1).forEach { key ->
            model.deleteIndex[key]?.let { possibleFolded.addAll(it) }
        }
        val result = ArrayList<Pair<Entry, Int>>()
        possibleFolded.forEach { candidateFolded ->
            val distance = editDistanceAtMost(folded, candidateFolded, 1)
            if (distance > 1) return@forEach
            model.wordsByFolded[candidateFolded].orEmpty().forEach { entry ->
                if (entry.word != originalLower) result.add(entry to distance)
            }
        }
        return result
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
        // First word of a line, ignoring list markers such as "1", "2.", "-" or "a)".
        val lineStart = text.lastIndexOf('\n', start - 1) + 1
        val prefix = text.substring(lineStart, start)
        if (prefix.isBlank() || listMarker.matches(prefix)) return true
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
