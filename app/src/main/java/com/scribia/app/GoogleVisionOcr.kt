package com.scribia.app

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Envía la imagen recortada al backend de Scribia, que llama a Google Cloud Vision.
 * La URL es configuración pública del servicio; no contiene credenciales de Google.
 */
internal object GoogleVisionOcr {
    private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
    private const val MAX_IMAGE_SIDE = 2200
    private const val JPEG_QUALITY = 88
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 90_000

    suspend fun recognize(bitmap: Bitmap, onMessage: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val endpoint = BuildConfig.SCRIBIA_OCR_ENDPOINT.trim().trimEnd('/')
            require(endpoint.startsWith("https://")) {
                "Falta configurar la dirección HTTPS del servicio OCR de Scribia. Consulta las instrucciones del README."
            }

            onMessage("Preparando la imagen…")
            val imageBase64 = encodeImage(bitmap)
            onMessage("Enviando la imagen a Google Cloud Vision…")

            val connection = (URL("$endpoint/ocr").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-store")
            }

            try {
                val body = JSONObject().put("imageBase64", imageBase64).toString()
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }

                val status = connection.responseCode
                val responseStream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val responseBody = responseStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val response = runCatching { JSONObject(responseBody) }.getOrNull()

                if (status !in 200..299) {
                    val message = response?.optString("error")?.takeIf { it.isNotBlank() }
                    throw IOException(message ?: "El servicio OCR respondió con HTTP $status.")
                }

                val text = response?.optString("text")?.trim().orEmpty()
                text
            } finally {
                connection.disconnect()
            }
        }

    private fun encodeImage(source: Bitmap): String {
        val longestSide = maxOf(source.width, source.height)
        val image = if (longestSide > MAX_IMAGE_SIDE) {
            val scale = MAX_IMAGE_SIDE.toFloat() / longestSide
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }

        try {
            val output = ByteArrayOutputStream()
            check(image.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                "No se pudo preparar la imagen para enviarla."
            }
            val bytes = output.toByteArray()
            require(bytes.size <= MAX_IMAGE_BYTES) {
                "La imagen sigue siendo demasiado grande. Selecciona un área más pequeña."
            }
            return Base64.encodeToString(bytes, Base64.NO_WRAP)
        } finally {
            if (image !== source && !image.isRecycled) image.recycle()
        }
    }
}
