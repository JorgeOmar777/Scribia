package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun removesClearlyImpossibleFragmentsButKeepsPlausibleUnknownWords() {
        val result = SpanishContextOcrCorrector.correctText("la xqz grande", model())
        assertEquals("la grande", result)
        assertEquals("la lumbre grande", SpanishContextOcrCorrector.correctText("la lumbre grande", model()))
        assertEquals(
            "la transcripción y construcción",
            SpanishContextOcrCorrector.correctText("la transcripción y construcción", model())
        )
        assertEquals("la Xqzv", SpanishContextOcrCorrector.correctText("la Xqzv", model()))
    }

    @Test
    fun preservesCapitalizedNamesAndPunctuation() {
        val result = SpanishContextOcrCorrector.correctText("el Ian perlo corre.", model())
        assertEquals("el Ian perro corre.", result)
    }

    private fun contextModel() = SpanishContextOcrCorrector.modelFromText(
        "la 100000\ncosa 90000\ncasa 5000\ncorre 40000\nq 3023\nn 3000\nel 100000\nperro 90000",
        "la\tcasa\t100000\nla\tcosa\t10"
    )

    @Test
    fun usesPreviousWordAsContextOnTheSameLine() {
        // "cesa" is equally close to casa and cosa; the neighbour "la" decides for casa.
        assertEquals("la casa", SpanishContextOcrCorrector.correctText("la cesa", contextModel()))
    }

    @Test
    fun doesNotUseTheLastWordOfThePreviousLineAsContext() {
        // Without the line break rule this would also become "casa"; alone, the frequent "cosa" wins.
        assertEquals("la\ncosa", SpanishContextOcrCorrector.correctText("la\ncesa", contextModel()))
        assertEquals("la\r\ncosa", SpanishContextOcrCorrector.correctText("la\r\ncesa", contextModel()))
    }

    @Test
    fun keepsLoneLettersOnLinesWithNumbersOrOperators() {
        assertEquals("el n 5 perro", SpanishContextOcrCorrector.correctText("el n 5 perro", contextModel()))
        assertEquals("el q = perro", SpanishContextOcrCorrector.correctText("el q = perro", contextModel()))
        assertEquals("el x perro", SpanishContextOcrCorrector.correctText("el x perro", contextModel()))
    }

    @Test
    fun removesAnIsolatedNoiseLetterWithoutUsingContextFromAnotherLine() {
        assertEquals("el\nperro", SpanishContextOcrCorrector.correctText("el\nq\nperro", contextModel()))
    }

    @Test
    fun removesAnObviousGibberishRowButKeepsANameLikeUnknownWord() {
        val text = "el perro\nXochitl\n\nel perro corre"
        assertEquals(text, SpanishContextOcrCorrector.correctText(text, contextModel()))
        assertEquals("el perro", fix("el xqzv perro"))
        assertEquals(
            "el perro\nel perro corre",
            SpanishContextOcrCorrector.correctText(
                "el perro\nxqzv\nel perro corre",
                contextModel()
            )
        )
    }

    @Test
    fun removesNoiseLettersAtLineEdgesButPreservesMathVariables() {
        assertEquals("perro", SpanishContextOcrCorrector.correctText("q perro q", contextModel()))
        assertEquals("perro", SpanishContextOcrCorrector.correctText("q\nperro\nq", contextModel()))
        assertEquals("el q = 5", SpanishContextOcrCorrector.correctText("el q = 5", contextModel()))
    }

    @Test
    fun preservesLineBreaks() {
        val result = SpanishContextOcrCorrector.correctText("el perlo corre.\nla casa grande", model())
        assertEquals("el perro corre.\nla casa grande", result)
    }

    // ---- Tests with the real dictionary shipped in the APK -------------------------------

    private val realModel by lazy {
        val dir = listOf("src/main/assets/dictionaries", "app/src/main/assets/dictionaries")
            .map { java.io.File(it) }.first { it.isDirectory }
        SpanishContextOcrCorrector.modelFromText(
            java.io.File(dir, "es_50k.txt").readText(Charsets.UTF_8),
            java.io.File(dir, "es_bigrams_50k.txt").readText(Charsets.UTF_8)
        )
    }

    private fun fix(text: String) = SpanishContextOcrCorrector.correctText(text, realModel)

    @Test
    fun repeatedBigramRowsKeepTheLargestCount() {
        val model = SpanishContextOcrCorrector.modelFromText(
            "de 100\nla 100", "de\tla\t103886\nde\tla\t686"
        )
        assertEquals(103886L, model.bigrams["de"]?.get("la"))
    }

    @Test
    fun correctsTheHandwrittenNotesThatTheOldCorrectorLeftUntouched() {
        // Real OCR output of a photographed note (random capitals, swapped letters, no accents).
        val ocr = """
            Falsos opuestos
            da la Giencia Ppra
            explican la totalidad
            1 Todo lo que existe es fisice.
            2 Tode lo que existe Selo se Poede
            explicar a Portir de Sos concocentes
            o elementos.
            3 No todo lo que es es real.
            4 No todo Poede exelicafse
            en Un lenguaje literal y directo.
        """.trimIndent()
        val lines = fix(ocr).lines()
        assertEquals("de la ciencia para", lines[1])
        assertEquals("explicar la totalidad", lines[2])
        assertTrue(lines[3], lines[3].startsWith("1 Todo lo que existe es fís"))
        assertEquals("2 Todo lo que existe solo se puede", lines[4])
        assertEquals("explicar a partir de sus componentes", lines[5]) // context repairs both adjacent OCR errors
        assertEquals("3 No todo lo que es es real.", lines[7])
        assertEquals("4 No todo puede explicarse", lines[8])
        assertEquals("en un lenguaje literal y directo.", lines[9])
        assertEquals(ocr.lines().size, lines.size)
    }

    @Test
    fun repairsTwoAdjacentOcrErrorsUsingTheCorrectedNeighbor() {
        assertEquals(
            "a partir de sus componentes o elementos.",
            fix("a partir de Sos concocentes o elementos.")
        )
    }

    @Test
    fun restoresMissingAccents() {
        assertEquals("la física", fix("la fisica"))
        assertEquals("más", fix("mas").trim())
    }

    @Test
    fun neverStripsAccentsOrRewritesCorrectSpanish() {
        val correct = """
            La energía no se crea ni se destruye, solo se transforma.
            La fotosíntesis es el proceso mediante el cual las plantas convierten la luz.
            Newton y Einstein propusieron teorías sobre la gravedad y la relatividad.
            El profesor explicó la lección con mucha claridad.
            Se la dio a su madre y después se fue a casa con sus amigos.
            Marx escribió sobre economía y sociedad en el siglo diecinueve.
            La distancia que recorre un cuerpo por unidad de tiempo es la velocidad.
            Los átomos están formados por protones, neutrones y electrones.
        """.trimIndent()
        assertEquals(correct, fix(correct))
    }

    @Test
    fun dropsRandomCapitalsInsideASentenceButKeepsRealNames() {
        assertEquals("el perro y un lenguaje", fix("el perro y Un lenguaje"))
        assertEquals("Pedro estudia con Newton", fix("Pedro estudia con Newton"))
    }

    @Test
    fun keepsAWordItCannotCorrectReliably() {
        // Without a neighbour that supports it, a many-edit guess is not made...
        assertEquals("zxqwvy", fix("zxqwvy"))
        assertEquals("concocentes", fix("concocentes"))
        // ...but the same word is repaired when the neighbouring word supports the candidate.
        assertEquals("los componentes", fix("los concocentes"))
    }

    @Test
    fun repairsDigitsThatReplaceLettersInsideSpanishWordsButKeepsNumbers() {
        val words = """
            los 100000
            falso 70000
            falsos 60000
            opuestos 50000
            nota 40000
            es 90000
            la 100000
        """.trimIndent()
        val model = SpanishContextOcrCorrector.modelFromText(words, "")
        assertEquals(
            "Los falsos opuestos; la nota es 5.",
            SpanishContextOcrCorrector.correctText("Los falso5 opuestos; la nota es 5.", model)
        )
    }

    @Test
    fun stripsUnsupportedSymbolsAndRepairsTheWordAroundThem() {
        val words = """
            los 100000
            falsos 90000
            opuestos 70000
        """.trimIndent()
        val model = SpanishContextOcrCorrector.modelFromText(words, "")
        assertEquals(
            "Los falsos opuestos.",
            SpanishContextOcrCorrector.correctText("Los fals§os¤ opuestos.", model)
        )
    }

}
