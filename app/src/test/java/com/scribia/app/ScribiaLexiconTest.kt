package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribiaLexiconTest {
    private val lexicon = ScribiaLexicon(
        SpanishContextOcrCorrector.modelFromText(
            "de 1000\nsupuestos 50\nsólo 400\nsolo 80\nniño 30\nnino 5\nciencia 60\n",
            "de\tciencia\t10\n"
        )
    )

    @Test
    fun foldRemovesAccentsAndCapitalsButKeepsTheEnye() {
        assertEquals("ciencia", ScribiaLexicon.fold("CIENCIA"))
        assertEquals("fisica", ScribiaLexicon.fold("Física"))
        assertEquals("pinguino", ScribiaLexicon.fold("pingüino"))
        assertEquals("niño", ScribiaLexicon.fold("Niño"))
    }

    @Test
    fun findsWordsAFewLettersAway() {
        val near = lexicon.nearKeys("supvestos", 2).map { it.key }
        assertTrue(near.contains("supuestos"))
        assertFalse(lexicon.nearKeys("supvestos", 1).map { it.key }.contains("ciencia"))
    }

    @Test
    fun obsoleteAccentSpellingsAreNeverOffered() {
        assertEquals(listOf("solo"), lexicon.wordsFor("solo"))
    }

    @Test
    fun enyeAndNAreDifferentWords() {
        assertEquals(listOf("niño"), lexicon.wordsFor("niño"))
        assertEquals(listOf("nino"), lexicon.wordsFor("nino"))
    }

    @Test
    fun commonWordsAreMoreLikelyThanRareOnes() {
        assertTrue(lexicon.logUnigram("de") > lexicon.logUnigram("supuestos"))
        assertEquals(ScribiaLexicon.UNKNOWN_LOG_PROBABILITY, lexicon.logUnigram("zzz"), 0.0)
    }

    @Test
    fun aKnownPairIsMoreLikelyThanAnUnseenOne() {
        val seen = lexicon.logBigram("de", "ciencia", 0.6)
        val unseen = lexicon.logBigram("de", "supuestos", 0.6)
        assertTrue(seen > unseen)
    }
}
