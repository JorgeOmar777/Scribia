package com.typeflow.app

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Envía la imagen al Worker de Cloudflare. La clave de Gemini vive únicamente
 * como secreto en Cloudflare y nunca se incluye en la aplicación Android.
 */
internal object GeminiOcr {
    private const val MAX_IMAGE_SIDE = 2000
    private const val MAX_IMAGE_BYTES = 1_500_000
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 120_000

    suspend fun recognize(
        bitmap: Bitmap,
        math: Boolean,
        onMessage: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val workerBaseUrl = BuildConfig.TYPEFLOW_WORKER_URL.trim().trimEnd('/')
        check(workerBaseUrl.startsWith("https://")) {
            "TypeFlow todavía no está conectado a Cloudflare. Primero hay que publicar el Worker y configurar TYPEFLOW_WORKER_URL en GitHub."
        }

        onMessage("Preparando la fotografía…")
        val imageBase64 = encodeImage(bitmap)

        val requestBody = JSONObject()
            .put("imageBase64", imageBase64)
            .put("mimeType", "image/jpeg")
            .put("math", math)
            .toString()
            .toByteArray(Charsets.UTF_8)

        var connection: HttpURLConnection? = null
        try {
            onMessage("Enviando la fotografía a Gemini…")
            connection = (URL("$workerBaseUrl/v1/transcribe").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setFixedLengthStreamingMode(requestBody.size)
            }

            connection.outputStream.use { output ->
                output.write(requestBody)
            }

            val status = connection.responseCode
            val responseStream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseText = responseStream
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
            val responseJson = runCatching { JSONObject(responseText) }.getOrNull()

            if (status !in 200..299) {
                val message = responseJson
                    ?.optString("error")
                    ?.takeIf { it.isNotBlank() }
                    ?: "No se pudo completar la transcripción (HTTP $status)."
                throw IllegalStateException(message)
            }

            val recognizedText = responseJson
                ?.optString("text")
                ?.trim()
                .orEmpty()

            if (recognizedText.isBlank()) {
                throw IllegalStateException(
                    "Gemini no encontró texto legible. Intenta con una fotografía más clara."
                )
            }
            recognizedText
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Reduce y comprime la imagen antes de enviarla. Esto reduce el consumo de
     * datos, el tamaño del JSON y el trabajo del Worker gratuito.
     */
    private fun encodeImage(source: Bitmap): String {
        val originalLongestSide = maxOf(source.width, source.height)
        val initialScale = minOf(1f, MAX_IMAGE_SIDE.toFloat() / originalLongestSide.toFloat())
        var current = if (initialScale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * initialScale).toInt().coerceAtLeast(1),
                (source.height * initialScale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        var ownsCurrent = current !== source

        try {
            while (true) {
                var quality = 86
                while (quality >= 70) {
                    val output = ByteArrayOutputStream()
                    val compressed = current.compress(Bitmap.CompressFormat.JPEG, quality, output)
                    check(compressed) { "No se pudo preparar la fotografía." }

                    val bytes = output.toByteArray()
                    if (bytes.size <= MAX_IMAGE_BYTES) {
                        return Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                    quality -= 8
                }

                val longestSide = maxOf(current.width, current.height)
                check(longestSide > 1200) {
                    "La fotografía pesa demasiado. Intenta tomarla con menos zoom o recorta una zona más pequeña."
                }

                val smaller = Bitmap.createScaledBitmap(
                    current,
                    (current.width * 0.85f).toInt().coerceAtLeast(1),
                    (current.height * 0.85f).toInt().coerceAtLeast(1),
                    true
                )
                if (ownsCurrent && current !== smaller && !current.isRecycled) {
                    current.recycle()
                }
                current = smaller
                ownsCurrent = current !== source
            }
        } finally {
            if (ownsCurrent && !current.isRecycled) {
                current.recycle()
            }
        }
    }
}
