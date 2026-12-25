package com.scribia.app

import com.scribia.app.ScribiaMathTestSupport.editDistance
import com.scribia.app.ScribiaMathTestSupport.gray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lectura de punta a punta: páginas de cálculo escritas con las letras de la propia app (se guardan como recortes
 * PNG en src/test/resources/math). Se permite un par de caracteres de diferencia para no depender de redondeos.
 */
class ScribiaMathReaderTest {
    private val reader = ScribiaMathReader(ScribiaMathTestSupport.loadNet())

    private fun read(name: String): String {
        val img = ScribiaMathTestSupport.resource(name)
        return reader.read(ScribiaMathTestSupport.pixels(img), img.width, img.height)
    }

    private fun assertReads(expected: String, name: String, maxErrors: Int = 2) {
        val got = read(name)
        val d = editDistance(got, expected)
        assertTrue("$name: se leyó\n$got\nen vez de\n$expected\n(distancia $d)", d <= maxErrors)
    }

    private val fractions = "1) f(x) = \\frac{2}{x + 1}\n2) y = x^2 + 3x - 5\n3) \\frac{dy}{dx} = 2x + 3"
    private val exponents = "e^{x^2y} = x + y^2\ny' = (x + 1)^{-2} = \\frac{1}{(x + 1)^2}\ny'' = -2(x + 1)^{-3}"

    @Test
    fun readsNumberedFractionsOnGridPaper() = assertReads(fractions, "fracciones_ian_cuadros.png")

    @Test
    fun readsTheSameFractionsWrittenByAnotherHandOnRuledPaper() = assertReads(fractions, "fracciones_jorge_rayas.png")

    @Test
    fun readsExponentsAndPrimesOnGridPaper() = assertReads(exponents, "exponentes_ian_cuadros.png")

    @Test
    fun readsExponentsAndPrimesOnPlainPaper() = assertReads(exponents, "primas_ian_blanca.png")

    @Test
    fun readsASquareRootAndPlainFractions() =
        assertReads("\\frac{x + 1}{x - 1} = 2y\nf(x) = 3x^2 - 4x + 7\ng(x) = \\sqrt{x} + 1", "raiz_ian_cuadros.png")

    @Test
    fun theOutputUsesTheSyntaxTheAppUnderstands() {
        val text = read("exponentes_ian_cuadros.png")
        assertTrue("sin barras de fracción", text.contains("\\frac{1}{"))
        assertTrue("sin exponentes con llaves", text.contains("^{-2}"))
        assertTrue("una línea por renglón", text.lines().size >= 3)
    }

    @Test
    fun aBlankPageGivesNothing() {
        val blank = IntArray(300 * 200) { gray(238) }
        assertEquals("", reader.read(blank, 300, 200))
    }

    @Test
    fun readingTwiceGivesTheSameText() {
        assertEquals(read("fracciones_ian_cuadros.png"), read("fracciones_ian_cuadros.png"))
    }

    @Test
    fun priorsFavourTheLettersOfCalculus() {
        val classes = listOf("x", "k", "A", "+", "5")
        val prior = ScribiaMathReader.priorFor(classes)
        assertTrue(prior[0] > prior[1])
        assertTrue(prior[1] > 0f && prior[2] < 1f)
        assertEquals(1f, prior[4], 0.0001f)
    }
}
