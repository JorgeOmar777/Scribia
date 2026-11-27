package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SpanishContextOcrCorrectorTest {
    private fun model(): SpanishContextOcrCorrector.Model {
        val words = """
            el 100000
            perro 90000
            perla 5000
            casa 70000
            cosa 30000
            grande 60000
            corre 40000
            la 100000
            es 80000
            bonita 20000
            """.trimIndent()

        val bigrams = """
            el	perro	1200
            perro	corre	1100
            el	perla	45
            perla	corre	35
            la	casa	1000
            casa	grande	900
            la	cosa	30
            cosa	grande	25
            la	es	1
            """.trimIndent()

        return SpanishContextOcrCorrector.modelFromText(words, bigrams)
    }

    @Test
    fun correctsUnknownWordOnlyWhenBothNeighborsSupportCandidate() {
        val result = SpanishContextOcrCorrector.correctText("el perlo corre", model())
        assertEquals("el perro corre", result)
    }

    @Test
    fun keepsAValidWordThatFitsItsContext() {
        val result = SpanishContextOcrCorrector.correctText("la casa grande", model())
        assertEquals("la casa grande", result)
    }

    @Test
    fun keepsAmbiguousOrUnsupportedWords() {
        val result = SpanishContextOcrCorrector.correctText("la xqz grande", model())
        assertEquals("la xqz grande", result)
    }

    @Test
    fun preservesPunctuationAndLineBreaks() {
        val result = SpanishContextOcrCorrector.correctText("el perlo corre.\nla casa grande", model())
        assertEquals("el perro corre.\nla casa grande", result)
    }
}
