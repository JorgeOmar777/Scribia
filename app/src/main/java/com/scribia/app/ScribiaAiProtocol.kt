package com.scribia.app

/** Fallo legible al leer con la IA de Google. [kind] permite decidir qué decirle a la persona. */
internal class ScribiaAiException(message: String, val kind: Kind) : Exception(message) {
    enum class Kind { KEY, QUOTA, NETWORK, BLOCKED, EMPTY, OTHER }
}

/**
 * Lector JSON mínimo y sin dependencias (así se puede probar en la JVM).
 * Devuelve Map<String, Any?>, List<Any?>, String, Double, Boolean o null.
 */
internal object MiniJson {
    class ParseException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.readValue(0)
        parser.skipWhitespace()
        if (!parser.atEnd()) throw ParseException("Texto sobrante después del JSON.")
        return value
    }

    private class Parser(private val s: String) {
        var position = 0

        fun atEnd(): Boolean = position >= s.length

        fun skipWhitespace() {
            while (position < s.length && s[position].isWhitespace()) position++
        }

        fun readValue(depth: Int): Any? {
            if (depth > 64) throw ParseException("JSON demasiado anidado.")
            skipWhitespace()
            if (atEnd()) throw ParseException("JSON incompleto.")
            val c = s[position]
            return when {
                c == '{' -> readObject(depth)
                c == '[' -> readArray(depth)
                c == '"' -> readString()
                c == 't' -> readLiteral("true", true)
                c == 'f' -> readLiteral("false", false)
                c == 'n' -> readLiteral("null", null)
                c == '-' || c in '0'..'9' -> readNumber()
                else -> throw ParseException("Carácter inesperado en la posición $position.")
            }
        }

        private fun readLiteral(word: String, value: Any?): Any? {
            if (!s.startsWith(word, position)) throw ParseException("Valor no válido en la posición $position.")
            position += word.length
            return value
        }

        private fun readNumber(): Double {
            val start = position
            if (s[position] == '-') position++
            while (position < s.length && (s[position].isDigit() || s[position] in ".eE+-")) position++
            return s.substring(start, position).toDoubleOrNull()
                ?: throw ParseException("Número no válido en la posición $start.")
        }

        private fun readString(): String {
            position++ // comilla de apertura
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw ParseException("Texto sin cerrar.")
                val c = s[position++]
                if (c == '"') return out.toString()
                if (c != '\\') {
                    out.append(c)
                    continue
                }
                if (atEnd()) throw ParseException("Escape incompleto.")
                val escape = s[position++]
                when (escape) {
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    '/' -> out.append('/')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'u' -> {
                        if (position + 4 > s.length) throw ParseException("Escape \\u incompleto.")
                        val code = s.substring(position, position + 4).toIntOrNull(16)
                            ?: throw ParseException("Escape \\u no válido.")
                        position += 4
                        out.append(code.toChar())
                    }
                    else -> throw ParseException("Escape desconocido en la posición ${position - 1}.")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            position++ // [
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (!atEnd() && s[position] == ']') {
                position++
                return result
            }
            while (true) {
                result.add(readValue(depth + 1))
                skipWhitespace()
                if (atEnd()) throw ParseException("Lista sin cerrar.")
                val separator = s[position++]
                if (separator == ']') return result
                if (separator != ',') throw ParseException("Se esperaba ',' o ']' en la posición ${position - 1}.")
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            position++ // {
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!atEnd() && s[position] == '}') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || s[position] != '"') throw ParseException("Se esperaba un nombre de campo en la posición $position.")
                val key = readString()
                skipWhitespace()
                if (atEnd() || s[position] != ':') throw ParseException("Falta ':' en la posición $position.")
                position++
                result[key] = readValue(depth + 1)
                skipWhitespace()
                if (atEnd()) throw ParseException("Objeto sin cerrar.")
                val separator = s[position++]
                if (separator == '}') return result
                if (separator != ',') throw ParseException("Se esperaba ',' o '}' en la posición ${position - 1}.")
            }
        }
    }
}

/** Petición y respuesta de la API generateContent de Gemini (sin tocar la red ni Android). */
internal object ScribiaAiProtocol {
    /** Alias estable de Google que apunta al modelo Flash vigente (lee imágenes y es rápido). */
    const val MODEL = "gemini-flash-latest"
    const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
    const val NO_TEXT_MARK = "SIN_TEXTO"

    val PROMPT: String = listOf(
        "Eres un transcriptor de escritura a mano. Transcribe fielmente TODO el texto escrito a mano que aparece en la imagen, en el mismo orden de lectura.",
        "El texto está en español. Respeta los saltos de línea de la hoja, los acentos, la ñ, los signos ¿ ? ¡ !, las mayúsculas y los números tal como están escritos.",
        "No corrijas la ortografía, no cambies las palabras de quien escribió y no agregues nada que no esté escrito.",
        "Si una palabra es difícil de leer, escribe la lectura más probable según el contexto.",
        "Las operaciones matemáticas escríbelas en texto plano (por ejemplo 3 + 4 = 7, x^2, √9).",
        "Ignora la rejilla o las líneas del cuaderno, las sombras y los dibujos.",
        "Responde únicamente con la transcripción: sin comillas, sin comentarios y sin formato Markdown.",
        "Si no hay ningún texto legible, responde exactamente: $NO_TEXT_MARK"
    ).joinToString(" ")

    fun quote(text: String): String {
        val out = StringBuilder(text.length + 2)
        out.append('"')
        for (c in text) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
        return out.toString()
    }

    fun buildRequestJson(imageBase64: String, mimeType: String, prompt: String): String =
        "{\"contents\":[{\"parts\":[" +
            "{\"inline_data\":{\"mime_type\":${quote(mimeType)},\"data\":${quote(imageBase64)}}}," +
            "{\"text\":${quote(prompt)}}" +
            "]}]}"

    /** Devuelve el texto transcrito o lanza [ScribiaAiException] con un motivo en español. */
    fun parseResponse(status: Int, body: String): String {
        val root = try {
            MiniJson.parse(body) as? Map<*, *>
        } catch (failure: MiniJson.ParseException) {
            null
        }

        if (status !in 200..299) throw errorFor(status, root)

        val feedback = root?.get("promptFeedback") as? Map<*, *>
        val blockReason = feedback?.get("blockReason") as? String
        if (!blockReason.isNullOrBlank()) {
            throw ScribiaAiException(
                "Google no quiso leer esta imagen ($blockReason). Prueba con otra foto o usa el lector del teléfono.",
                ScribiaAiException.Kind.BLOCKED
            )
        }

        val candidate = (root?.get("candidates") as? List<*>)?.firstOrNull() as? Map<*, *>
        val parts = (candidate?.get("content") as? Map<*, *>)?.get("parts") as? List<*>
        val text = parts.orEmpty()
            .filterIsInstance<Map<*, *>>()
            .filter { it["thought"] != true }
            .mapNotNull { it["text"] as? String }
            .joinToString("")
            .let(::cleanTranscription)

        if (text.isBlank() || text == NO_TEXT_MARK) {
            val finish = candidate?.get("finishReason") as? String
            if (finish == "SAFETY" || finish == "PROHIBITED_CONTENT" || finish == "RECITATION") {
                throw ScribiaAiException(
                    "Google bloqueó la respuesta ($finish). Prueba con otra foto o usa el lector del teléfono.",
                    ScribiaAiException.Kind.BLOCKED
                )
            }
            throw ScribiaAiException(
                "La IA no encontró texto escrito a mano en esa zona.",
                ScribiaAiException.Kind.EMPTY
            )
        }
        return text
    }

    /** Quita cercas de código Markdown y espacios sobrantes por si el modelo las agrega. */
    fun cleanTranscription(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```").substringAfter('\n', "")
            text = text.removeSuffix("```")
        }
        return text.lines().joinToString("\n") { it.trimEnd() }.trim()
    }

    private fun errorFor(status: Int, root: Map<*, *>?): ScribiaAiException {
        val error = root?.get("error") as? Map<*, *>
        val apiMessage = (error?.get("message") as? String).orEmpty()
        val apiStatus = (error?.get("status") as? String).orEmpty()
        return when {
            status == 429 || apiStatus == "RESOURCE_EXHAUSTED" -> ScribiaAiException(
                "Se acabó el límite gratis de Google por ahora. Espera un minuto (o hasta mañana) e inténtalo de nuevo.",
                ScribiaAiException.Kind.QUOTA
            )
            apiMessage.contains("API key", ignoreCase = true) || status == 401 -> ScribiaAiException(
                "Google no aceptó la llave. Revísala (debe ser una llave de aistudio.google.com/apikey).",
                ScribiaAiException.Kind.KEY
            )
            apiMessage.contains("location is not supported", ignoreCase = true) -> ScribiaAiException(
                "Google no ofrece este servicio gratis en tu región.",
                ScribiaAiException.Kind.OTHER
            )
            status == 403 -> ScribiaAiException(
                "Google negó el permiso con esa llave. Crea una nueva en aistudio.google.com/apikey.",
                ScribiaAiException.Kind.KEY
            )
            status == 404 -> ScribiaAiException(
                "Google ya no ofrece el modelo que usa Scribia (error 404). Hay que actualizar la app.",
                ScribiaAiException.Kind.OTHER
            )
            status in 500..599 -> ScribiaAiException(
                "Google tuvo un problema (error $status). Inténtalo otra vez en un momento.",
                ScribiaAiException.Kind.NETWORK
            )
            else -> ScribiaAiException(
                "Google respondió con un error ($status)." + if (apiMessage.isNotBlank()) " ${apiMessage.take(160)}" else "",
                ScribiaAiException.Kind.OTHER
            )
        }
    }
}
