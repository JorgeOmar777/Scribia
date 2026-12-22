package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ScribiaAiProtocolTest {
    private fun ok(text: String) = """
        {"candidates":[{"content":{"role":"model","parts":[{"text":${ScribiaAiProtocol.quote(text)}}]},"finishReason":"STOP","index":0}],
         "usageMetadata":{"promptTokenCount":1300,"candidatesTokenCount":42,"totalTokenCount":1342},"modelVersion":"gemini-3.8-flash"}
    """.trimIndent()

    private fun failure(status: Int, body: String): ScribiaAiException {
        try {
            ScribiaAiProtocol.parseResponse(status, body)
        } catch (e: ScribiaAiException) {
            return e
        }
        fail("Se esperaba un error")
        throw IllegalStateException()
    }

    @Test
    fun quoteEscapesJsonSpecials() {
        assertEquals("\"a\\\"b\\\\c\\nd\\te\"", ScribiaAiProtocol.quote("a\"b\\c\nd\te"))
        assertEquals("\"\\u0001\"", ScribiaAiProtocol.quote("\u0001"))
        assertEquals("\"¿Qué tal, ñandú?\"", ScribiaAiProtocol.quote("¿Qué tal, ñandú?"))
    }

    @Test
    fun requestIsValidJsonWithImageThenPrompt() {
        val json = ScribiaAiProtocol.buildRequestJson("QUJD/+0=", "image/jpeg", "Lee \"esto\"\nrápido")
        val root = MiniJson.parse(json) as Map<*, *>
        val parts = ((root["contents"] as List<*>)[0] as Map<*, *>)["parts"] as List<*>
        val inline = (parts[0] as Map<*, *>)["inline_data"] as Map<*, *>
        assertEquals("image/jpeg", inline["mime_type"])
        assertEquals("QUJD/+0=", inline["data"])
        assertEquals("Lee \"esto\"\nrápido", (parts[1] as Map<*, *>)["text"])
    }

    @Test
    fun parsesTranscriptionAndKeepsLineBreaksAndAccents() {
        val text = "Todo lo que existe\nsolo se puede explicar.\n¿Qué es la fotosíntesis?"
        assertEquals(text, ScribiaAiProtocol.parseResponse(200, ok(text)))
    }

    @Test
    fun joinsPartsAndIgnoresThoughts() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"pensando…","thought":true},{"text":"Hola "},{"text":"mundo"}]}}]}"""
        assertEquals("Hola mundo", ScribiaAiProtocol.parseResponse(200, body))
    }

    @Test
    fun removesMarkdownFences() {
        assertEquals("a\nb", ScribiaAiProtocol.parseResponse(200, ok("```\na\nb\n```")))
        assertEquals("a", ScribiaAiProtocol.cleanTranscription("  a  \n"))
    }

    @Test
    fun noTextMarkBecomesEmptyError() {
        val e = failure(200, ok("SIN_TEXTO"))
        assertEquals(ScribiaAiException.Kind.EMPTY, e.kind)
    }

    @Test
    fun missingCandidatesIsEmptyError() {
        assertEquals(ScribiaAiException.Kind.EMPTY, failure(200, "{}").kind)
        assertEquals(ScribiaAiException.Kind.BLOCKED, failure(200, """{"promptFeedback":{"blockReason":"SAFETY"}}""").kind)
        assertEquals(
            ScribiaAiException.Kind.BLOCKED,
            failure(200, """{"candidates":[{"finishReason":"SAFETY"}]}""").kind
        )
    }

    @Test
    fun mapsHttpErrorsToFriendlyKinds() {
        val badKey = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""
        assertEquals(ScribiaAiException.Kind.KEY, failure(400, badKey).kind)
        assertEquals(ScribiaAiException.Kind.KEY, failure(403, """{"error":{"code":403,"message":"denied","status":"PERMISSION_DENIED"}}""").kind)
        assertEquals(ScribiaAiException.Kind.QUOTA, failure(429, """{"error":{"code":429,"message":"quota","status":"RESOURCE_EXHAUSTED"}}""").kind)
        assertEquals(ScribiaAiException.Kind.NETWORK, failure(503, "<html>oops</html>").kind)
        assertTrue(failure(429, "{}").message!!.contains("límite"))
        assertFalse(failure(500, "").message.isNullOrBlank())
    }

    @Test
    fun miniJsonHandlesEscapesNumbersAndNesting() {
        val v = MiniJson.parse("""{"a":[1,-2.5e1,true,false,null,"x\u00f1\n\"y\""],"b":{"c":{}} }""") as Map<*, *>
        val a = v["a"] as List<*>
        assertEquals(1.0, a[0])
        assertEquals(-25.0, a[1])
        assertEquals(true, a[2])
        assertEquals(false, a[3])
        assertEquals(null, a[4])
        assertEquals("xñ\n\"y\"", a[5])
        assertEquals(emptyMap<String, Any?>(), (v["b"] as Map<*, *>)["c"])
    }

    @Test
    fun miniJsonRejectsBrokenInput() {
        listOf("", "{", "[1,", "{\"a\" 1}", "{\"a\":1} extra", "\"sin cerrar", "tru", "{\"a\":\"\\q\"}").forEach {
            try {
                MiniJson.parse(it)
                fail("Debió fallar: $it")
            } catch (expected: MiniJson.ParseException) {
                // correcto
            }
        }
    }
}
