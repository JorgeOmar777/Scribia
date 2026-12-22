package com.scribia.app

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Ajustes del modo IA (apagado de fábrica). La llave se queda solo en el almacenamiento privado de la app. */
internal object ScribiaAiSettings {
    private const val PREFS = "scribia_ai_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_API = "api_key"
    private const val MIN_KEY_LENGTH = 20

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun apiKey(context: Context): String = prefs(context).getString(KEY_API, "").orEmpty().trim()

    fun save(context: Context, enabled: Boolean, apiKey: String) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putString(KEY_API, apiKey.trim())
            .apply()
    }

    fun looksLikeKey(apiKey: String): Boolean = apiKey.trim().length >= MIN_KEY_LENGTH
}

/** Lee la foto con la API de Gemini usando la llave de la propia persona. */
internal object ScribiaAiTranscriber {
    private const val MAX_SIDE = 2200
    private const val JPEG_QUALITY = 88

    suspend fun transcribe(apiKey: String, photo: Bitmap): String = withContext(Dispatchers.IO) {
        val jpeg = encodeJpeg(photo)
        val body = ScribiaAiProtocol.buildRequestJson(
            imageBase64 = Base64.encodeToString(jpeg, Base64.NO_WRAP),
            mimeType = "image/jpeg",
            prompt = ScribiaAiProtocol.PROMPT
        )

        val connection = (URL(ScribiaAiProtocol.ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            ScribiaAiProtocol.parseResponse(status, responseText)
        } catch (failure: IOException) {
            throw ScribiaAiException(
                "No hubo conexión con Google (revisa tu internet) o tardó demasiado.",
                ScribiaAiException.Kind.NETWORK
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun encodeJpeg(photo: Bitmap): ByteArray {
        val (width, height) = photoTargetSize(photo.width, photo.height, MAX_SIDE)
        val scaled = if (width != photo.width || height != photo.height) {
            Bitmap.createScaledBitmap(photo, width, height, true)
        } else {
            photo
        }
        try {
            val output = ByteArrayOutputStream(512 * 1024)
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                throw ScribiaAiException(
                    "No se pudo preparar la foto para enviarla a la IA.",
                    ScribiaAiException.Kind.OTHER
                )
            }
            return output.toByteArray()
        } finally {
            if (scaled !== photo) scaled.recycle()
        }
    }
}

/** Interruptor + llave del modo IA, con el aviso de privacidad a la vista. */
@Composable
internal fun ScribiaAiPanel(
    enabled: Boolean,
    apiKey: String,
    onChange: (enabled: Boolean, apiKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val soft = Color(0xFFB8C0DF)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Leer con IA de Google (para letra difícil)",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (enabled) "Activado: la foto del área que elijas se envía a Google."
                    else "Apagado: todo se lee en tu teléfono y la foto no sale de él.",
                    color = soft,
                    fontSize = 11.sp
                )
            }
            Switch(checked = enabled, onCheckedChange = { onChange(it, apiKey) })
        }
        if (enabled) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = { onChange(true, it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Llave de Google AI Studio") },
                visualTransformation = PasswordVisualTransformation(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = soft,
                    unfocusedLabelColor = soft,
                    focusedBorderColor = Color(0xFF70A0FF),
                    unfocusedBorderColor = Color(0xFF58628A),
                    cursorColor = Color.White
                )
            )
            Text(
                "Gratis: entra a aistudio.google.com/apikey con tu cuenta de Google, crea una llave y pégala aquí. " +
                    "Google pide ser mayor de 18 años. Con la llave gratis, Google puede usar lo que envías para " +
                    "mejorar sus productos: no la uses con datos privados. Si falla, Scribia lee con el teléfono.",
                color = soft,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
    }
}
