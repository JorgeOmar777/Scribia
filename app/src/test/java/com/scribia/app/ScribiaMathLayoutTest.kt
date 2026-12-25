package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pruebas del analizador de estructura con símbolos puestos a mano (altura típica de letra: 30 px). */
class ScribiaMathLayoutTest {
    private val medH = 30f

    private fun sym(c: Char, x0: Int, y0: Int, x1: Int, y1: Int) =
        MathEl(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), MathKind.SYM, cls = c)

    private fun bar(x0: Int, y0: Int, x1: Int, y1: Int) =
        MathEl(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), MathKind.BAR)

    private fun text(items: List<MathEl>, bars: List<MathEl> = emptyList()) = ScribiaMathLayout.toText(items, bars, medH)

    @Test
    fun aFractionPutsNumeratorAndDenominatorInBraces() {
        val t = text(
            listOf(sym('1', 100, 40, 116, 70), sym('2', 100, 86, 116, 116)),
            listOf(bar(90, 76, 126, 80)),
        )
        assertEquals("\\frac{1}{2}", t)
    }

    @Test
    fun aRaisedSmallSymbolIsAnExponent() {
        assertEquals("x^2", text(listOf(sym('x', 0, 40, 24, 70), sym('2', 28, 38, 42, 56))))
    }

    @Test
    fun severalSymbolsInTheExponentAreGrouped() {
        val t = text(listOf(sym('x', 0, 40, 24, 70), sym('-', 28, 44, 40, 48), sym('2', 44, 36, 58, 54)))
        assertEquals("x^{-2}", t)
    }

    @Test
    fun aLoweredSmallSymbolIsASubscript() {
        assertEquals("x_i", text(listOf(sym('x', 0, 40, 24, 70), sym('i', 28, 62, 36, 80))))
    }

    @Test
    fun raisedTicksAreDerivativeMarks() {
        val t = text(listOf(sym('y', 0, 40, 24, 80), sym('\'', 28, 38, 36, 56), sym('\'', 40, 38, 48, 56)))
        assertEquals("y''", t)
    }

    @Test
    fun operatorsGetSpacesAndAMinusAtTheStartDoesNot() {
        val t = text(
            listOf(
                sym('y', 0, 40, 24, 80), sym('=', 40, 50, 70, 60), sym('-', 86, 54, 104, 58), sym('x', 110, 40, 134, 70),
                sym('+', 150, 42, 180, 68), sym('1', 196, 40, 206, 70),
            ),
        )
        assertEquals("y = -x + 1", t)
    }

    @Test
    fun separateRowsAreSeparateLinesAndABigGapLeavesABlankLine() {
        val t = text(
            listOf(
                sym('a', 0, 40, 24, 70), sym('b', 0, 100, 24, 130), sym('c', 0, 300, 24, 330),
            ),
        )
        assertEquals("a\nb\n\nc", t)
    }

    @Test
    fun numberingKeepsItsSpaceAndAThinStrokeBeforeTheParenIsAOne() {
        val t = text(listOf(sym('l', 0, 40, 8, 70), sym(')', 12, 40, 22, 70), sym('x', 40, 40, 64, 70)))
        assertEquals("1) x", t)
    }

    @Test
    fun aRootTakesTheSymbolsRightNextToIt() {
        val t = text(listOf(sym('√', 0, 35, 20, 75), sym('x', 24, 45, 48, 75)))
        assertEquals("\\sqrt{x}", t)
    }

    @Test
    fun aRootUnderItsTopBarTakesEverythingBelowTheBar() {
        val t = text(
            listOf(sym('√', 0, 35, 20, 75), sym('x', 24, 45, 48, 75), sym('+', 54, 48, 78, 72), sym('1', 84, 45, 94, 75), sym('2', 130, 45, 150, 75)),
            listOf(bar(18, 36, 100, 40)),
        )
        assertEquals("\\sqrt{x + 1} 2", t)
    }

    @Test
    fun aCBeforeAnExponentIsTheNumberE() {
        assertEquals("e^x", text(listOf(sym('c', 0, 40, 24, 70), sym('x', 28, 36, 44, 54))))
    }

    @Test
    fun functionNamesGetTheirBackslash() {
        val t = text(
            listOf(
                sym('s', 0, 40, 20, 70), sym('i', 24, 40, 32, 70), sym('n', 36, 40, 56, 70),
                sym('(', 60, 34, 70, 76), sym('x', 74, 40, 98, 70), sym(')', 102, 34, 112, 76),
            ),
        )
        assertEquals("\\sin(x)", t)
    }

    @Test
    fun aLoneStrayMarkIsNotARow() {
        assertEquals("", text(listOf(sym('\'', 10, 40, 16, 52), sym('-', 30, 54, 48, 58))))
    }

    @Test
    fun aScribbleTheSizeOfAPlusBetweenOperandsIsAPlus() {
        val t = text(listOf(sym('x', 0, 40, 24, 70), sym('#', 50, 36, 88, 73), sym('y', 110, 40, 134, 80)))
        assertEquals("x + y", t)
    }

    @Test
    fun aNumeratorMadeOnlyOfMarksIsNotAFraction() {
        val t = text(
            listOf(sym('\'', 100, 50, 106, 62), sym('2', 100, 86, 116, 116)),
            listOf(bar(90, 76, 126, 80)),
        )
        assertEquals("2", t)
    }

    @Test
    fun parenthesesWithoutPartnerAreFixed() {
        // ")" suelto: la "c" cercana en realidad era un "("
        val t = text(listOf(sym('c', 0, 34, 14, 76), sym('x', 20, 40, 44, 70), sym(')', 50, 34, 60, 76)))
        assertEquals("(x)", t)
    }

    @Test
    fun anInitialWordLetterFollowedByASmallLowercaseIsACapital() {
        val t = text(listOf(sym('c', 0, 30, 30, 70), sym('a', 34, 46, 52, 70), sym('s', 56, 46, 72, 70), sym('a', 76, 46, 94, 70)))
        assertEquals("Casa", t)
    }
}
