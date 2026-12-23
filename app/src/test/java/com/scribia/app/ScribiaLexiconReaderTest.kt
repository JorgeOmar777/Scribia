package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del lector con "sentido común". Los fotogramas se fabrican a mano: cada letra ocupa tres
 * fotogramas (dos con la letra y uno en blanco) y, donde se indica, una segunda letra queda como
 * alternativa con menos probabilidad, igual que pasa con una letra fea.
 */
class ScribiaLexiconReaderTest {
    private val chars: Array<String> = arrayOf("") +
        "abcdefghijklmnopqrstuvwxyzñáéíóúüABCDEFGHIJKLMNOPQRSTUVWXYZÑ0123456789.,;:!?¿¡()-\"' "
            .map { it.toString() }

    private val dictionary = """
        de 12000000
        la 7000000
        el 6000000
        que 12000000
        y 6000000
        en 5700000
        un 4700000
        a 8000000
        lo 5000000
        es 5800000
        se 2500000
        no 10000000
        todo 900000
        todos 300000
        puede 500000
        existe 40000
        supuestos 9000
        falsos 15000
        ciencia 60000
        para 2300000
        explicar 50000
        explicarse 3000
        física 20000
        solo 300000
        sólo 900000
        real 150000
        libro 90000
        muy 800000
        bien 700000
        hola 300000
        con 2500000
        los 2600000
        una 3200000
        mundo 150000
        casa 200000
        baja 20000
    """.trimIndent()

    private val bigrams = "de\tla\t300000\nque\texiste\t20000\nlo\tque\t900000\ntodo\tlo\t100000\n"

    private fun newReader(): ScribiaLexiconReader {
        val model = SpanishContextOcrCorrector.modelFromText(dictionary, bigrams)
        return ScribiaLexiconReader(ScribiaLexicon(model), chars)
    }

    private fun frames(
        reading: String,
        confidence: Float = 0.92f,
        alternatives: Map<Int, Char> = emptyMap(),
        confidences: Map<Int, Float> = emptyMap()
    ): CtcFrames {
        val rows = ArrayList<FloatArray>()
        fun row(main: Int, p: Float, alt: Int): FloatArray {
            val r = FloatArray(chars.size) { 0.0005f }
            if (alt >= 0) r[alt] = (1f - p) * 0.8f
            r[main] = p
            return r
        }
        fun blank(): FloatArray = FloatArray(chars.size) { 0.0005f }.also { it[0] = 0.9f }
        reading.forEachIndexed { i, c ->
            val main = chars.indexOf(c.toString())
            require(main > 0) { "letra no disponible en la prueba: $c" }
            val p = confidences[i] ?: confidence
            val alt = alternatives[i]?.let { chars.indexOf(it.toString()) } ?: -1
            rows.add(row(main, p, alt))
            if (c != ' ') rows.add(row(main, p, alt))
            rows.add(blank())
        }
        val values = FloatArray(rows.size * chars.size)
        rows.forEachIndexed { t, r -> r.copyInto(values, t * chars.size) }
        return CtcFrames(chars, values, rows.size)
    }

    private fun readRow(reader: ScribiaLexiconReader, frames: CtcFrames, previousRowFull: Boolean = false): Pair<String, ScribiaLexiconReader.RowSummary> {
        reader.beginRow(previousRowFull)
        val text = reader.readSegment(frames)
        return text to reader.endRow()
    }

    @Test
    fun correctsMisreadLettersUsingTheDictionary() {
        val reader = newReader().also { it.beginPage() }
        // "sopvestos": la red dudó entre o/u y v/u.
        val (text, summary) = readRow(reader, frames("falsos sopvestos", alternatives = mapOf(8 to 'u', 10 to 'u'), confidences = mapOf(8 to 0.5f, 10 to 0.5f)))
        assertEquals("Falsos supuestos", text)
        assertFalse(summary.discard)
    }

    @Test
    fun neverProposesObsoleteAccentSpellings() {
        val reader = newReader().also { it.beginPage() }
        // "sólo" es más frecuente en este diccionario de prueba: si se ofreciera, ganaría.
        val (text, _) = readRow(reader, frames("es solo"))
        assertEquals("Es solo", text)
    }

    @Test
    fun lowercasesCapitalsInTheMiddleOfASentence() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("Todo lo Que existe es real"))
        assertEquals("Todo lo que existe es real", text)
    }

    @Test
    fun capitalizesAfterAPeriodEvenWhenItWasWrittenSmall() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("es real. todo bien"))
        assertEquals("Es real. Todo bien", text)
    }

    @Test
    fun keepsAnUnknownNameWithItsCapital() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("el libro de Adler"))
        assertEquals("El libro de Adler", text)
    }

    @Test
    fun lowercasesLettersInsideAWord() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("el libro de AdLeR"))
        assertEquals("El libro de Adler", text)
    }

    @Test
    fun dropsSmudgeRows() {
        val reader = newReader().also { it.beginPage() }
        val (_, summary) = readRow(reader, frames("HS", confidence = 0.5f))
        assertTrue(summary.discard)
        val (text, ok) = readRow(reader, frames("todo bien"))
        assertEquals("Todo bien", text)
        assertFalse(ok.discard)
    }

    @Test
    fun dropsAStraySingleDigitInTheMiddleOfASentence() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("lo 5 que existe", confidences = mapOf(3 to 0.6f)))
        assertEquals("Lo que existe", text)
    }

    @Test
    fun keepsListNumbersAtTheStartOfARow() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("1 Todo lo que existe"))
        assertEquals("1 Todo lo que existe", text)
    }

    @Test
    fun keepsRealNumbers() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("en 1910 hola"))
        assertEquals("En 1910 hola", text)
    }

    @Test
    fun aFullRowWithoutPeriodContinuesTheSentence() {
        val reader = newReader().also { it.beginPage() }
        readRow(reader, frames("no todo lo que"))
        val (continued, _) = readRow(reader, frames("Puede explicarse"), previousRowFull = true)
        assertEquals("puede explicarse", continued)

        val other = newReader().also { it.beginPage() }
        readRow(other, frames("no todo lo que"))
        val (fresh, _) = readRow(other, frames("Puede explicarse"), previousRowFull = false)
        assertEquals("Puede explicarse", fresh)
    }

    @Test
    fun aPeriodEndsTheSentenceEvenIfTheRowWasFull() {
        val reader = newReader().also { it.beginPage() }
        readRow(reader, frames("no todo lo que existe."))
        val (text, _) = readRow(reader, frames("Puede explicarse"), previousRowFull = true)
        assertEquals("Puede explicarse", text)
    }

    @Test
    fun separatesWordsGluedByACommaAndKeepsThePunctuation() {
        val reader = newReader().also { it.beginPage() }
        val (text, _) = readRow(reader, frames("es,es real"))
        assertEquals("Es, es real", text)
    }

    @Test
    fun aDiscardedRowDoesNotChangeWhatComesNext() {
        val reader = newReader().also { it.beginPage() }
        readRow(reader, frames("el libro."))
        val (_, summary) = readRow(reader, frames("HS", confidence = 0.4f))
        assertTrue(summary.discard)
        val (text, _) = readRow(reader, frames("casa muy bien"))
        // Sigue tras el punto del primer renglón: empieza oración.
        assertEquals("Casa muy bien", text)
    }

    @Test
    fun emptyFramesGiveNoText() {
        val reader = newReader().also { it.beginPage() }
        reader.beginRow(false)
        assertEquals("", reader.readSegment(CtcFrames(chars, FloatArray(0), 0)))
        assertFalse(reader.endRow().discard)
    }
}
