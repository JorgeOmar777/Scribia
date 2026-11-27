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
            y 90000
            a 80000
            q 3023
        """.trimIndent()

        val bigrams = listOf(
            "el\tperro\t1200",
            "perro\tcorre\t1100",
            "el\tperla\t45",
            "perla\tcorre\t35",
            "la\tcasa\t1000",
            "casa\tgrande\t900",
            "la\tcosa\t30",
            "cosa\tgrande\t25",
            "la\tes\t1"
        ).joinToString("\n")

        return SpanishContextOcrCorrector.modelFromText(words, bigrams)
    }

    @Test
    fun correctsUnknownWordUsingBothNeighboringWords() {
        val result = SpanishContextOcrCorrector.correctText("el perlo corre", model())
        assertEquals("el perro corre", result)
    }

    @Test
    fun correctsCommonTypoEvenWhenBigramContextIsMissing() {
        val words = """
            la 100000
            frecuencia 90000
            sube 80000
            frecuente 10000
        """.trimIndent()
        val contextOnly = SpanishContextOcrCorrector.modelFromText(words, "")
        val result = SpanishContextOcrCorrector.correctText("la frecencia sube", contextOnly)
        assertEquals("la frecuencia sube", result)
    }

    @Test
    fun correctsTwoEditOcrTypoWithOneClearDictionaryCandidate() {
        val words = """
            perspectiva 90000
        """.trimIndent()
        val dictionaryOnly = SpanishContextOcrCorrector.modelFromText(words, "")
        assertEquals(
            "perspectiva",
            SpanishContextOcrCorrector.correctText("prespectiva", dictionaryOnly)
        )
    }

    @Test
    fun correctsCommonSpanishSpellingErrors() {
        val words = """
            conocer 90000
            necesario 80000
            estudiar 70000
        """.trimIndent()
        val dictionaryOnly = SpanishContextOcrCorrector.modelFromText(words, "")
        assertEquals(
            "conocer necesario estudiar",
            SpanishContextOcrCorrector.correctText("conoser nesesario estudiarr", dictionaryOnly)
        )
    }

    @Test
    fun keepsAValidWordThatFitsItsContext() {
        val result = SpanishContextOcrCorrector.correctText("la casa grande", model())
        assertEquals("la casa grande", result)
    }

    @Test
    fun removesAnUnknownStandaloneLetterButKeepsSpanishSingleLetterWords() {
        val result = SpanishContextOcrCorrector.correctText("el q perro y a casa", model())
        assertEquals("el perro y a casa", result)
    }

    @Test
    fun keepsAmbiguousOrUnsupportedWords() {
        val result = SpanishContextOcrCorrector.correctText("la xqz grande", model())
        assertEquals("la xqz grande", result)
    }

    @Test
    fun preservesCapitalizedNamesAndPunctuation() {
        val result = SpanishContextOcrCorrector.correctText("el Ian perlo corre.", model())
        assertEquals("el Ian perro corre.", result)
    }

    @Test
    fun preservesLineBreaks() {
        val result = SpanishContextOcrCorrector.correctText("el perlo corre.\nla casa grande", model())
        assertEquals("el perro corre.\nla casa grande", result)
    }
}
