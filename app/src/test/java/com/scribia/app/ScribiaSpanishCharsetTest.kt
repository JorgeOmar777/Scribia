package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribiaSpanishCharsetTest {
    private val fakeCharset: List<String> =
        listOf("中", "文", "😀", "あ", "ж") +
            ('a'..'z').map { it.toString() } +
            ('A'..'Z').map { it.toString() } +
            listOf("á", "é", "í", "ó", "ú", "ñ", "ü", "¿", "?", "¡", "!", ".", ",", "0", "1", "9", "|", "_", "ç", "€") +
            listOf(" ")

    @Test
    fun spanishLettersDigitsAndPunctuationAreAllowed() {
        listOf("a", "Z", "ñ", "Ñ", "á", "Ü", "¿", "¡", "0", "7", ".", ",", "(", "×", "÷", "√", "%", " ").forEach {
            assertTrue("«$it» debería estar permitido", ScribiaSpanishCharset.isAllowed(it))
        }
    }

    @Test
    fun foreignScriptsEmojiAndScribbleSymbolsAreNot() {
        listOf("中", "あ", "ж", "😀", "|", "_", "~", "@", "€", "ç").forEach {
            assertFalse("«$it» no debería estar permitido", ScribiaSpanishCharset.isAllowed(it))
        }
    }

    @Test
    fun classIndicesStartWithBlankAndShiftCharactersByOne() {
        val indices = ScribiaSpanishCharset.allowedClassIndices(fakeCharset)
        assertNotNull(indices)
        indices!!
        assertEquals(0, indices[0])
        // "中" is character 0 -> class 1 and must be excluded; "a" is character 5 -> class 6.
        assertFalse(1 in indices)
        assertTrue(6 in indices)
        // "|" must be excluded, "ñ" included.
        val pipe = fakeCharset.indexOf("|") + 1
        val enye = fakeCharset.indexOf("ñ") + 1
        assertFalse(pipe in indices)
        assertTrue(enye in indices)
        // The trailing space class is kept.
        assertTrue(fakeCharset.size in indices)
    }

    @Test
    fun unexpectedAlphabetDisablesTheRestriction() {
        assertNull(ScribiaSpanishCharset.allowedClassIndices(listOf("中", "文", "a", "b")))
    }
}
