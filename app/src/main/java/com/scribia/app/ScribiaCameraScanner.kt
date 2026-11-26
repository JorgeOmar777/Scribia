package com.scribia.app

import android.net.Uri
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

@Composable
internal fun ScribiaCameraScannerDialog(
    onTextRecognized: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val recognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf("") }
    var cloudVisionKey by remember { mutableStateOf("") }
    val cameraProviderFuture = remember(context) {
        ProcessCameraProvider.getInstance(context)
    }

    DisposableEffect(recognizer) {
        onDispose { recognizer.close() }
    }

    DisposableEffect(cameraProviderFuture, lifecycleOwner, previewView) {
        var disposed = false
        cameraProviderFuture.addListener({
            val provider = runCatching { cameraProviderFuture.get() }.getOrNull()
            if (provider == null) {
                if (!disposed) cameraError = "No se pudo iniciar la cámara."
            } else if (disposed) {
                provider.unbindAll()
            } else {
                runCatching {
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture
                    )
                    imageCapture = capture
                }.onFailure {
                    cameraError = "No se pudo preparar la cámara. Cierra otras apps que puedan estar usándola e inténtalo de nuevo."
                }
            }
        }, mainExecutor)

        onDispose {
            disposed = true
            runCatching {
                if (cameraProviderFuture.isDone) cameraProviderFuture.get().unbindAll()
            }
            cameraExecutor.shutdown()
        }
    }

    fun captureAndRead(useCloudVision: Boolean) {
        val capture = imageCapture ?: return
        if (isProcessing) return
        val apiKey = cloudVisionKey.trim()
        if (useCloudVision && apiKey.isBlank()) {
            cameraError = "Escribe primero tu clave de Google Cloud Vision."
            return
        }

        isProcessing = true
        cameraError = ""
        val photoFile = File(context.cacheDir, "scribia_scan_" + System.currentTimeMillis() + ".jpg")
        val output = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(output, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                if (useCloudVision) {
                    val response = runCatching {
                        recognizeHandwritingWithCloudVision(photoFile, apiKey)
                    }
                    photoFile.delete()
                    mainExecutor.execute {
                        isProcessing = false
                        response.onSuccess { recognized ->
                            if (recognized.isBlank()) {
                                cameraError = "Cloud Vision no encontró texto. Intenta tomar la foto más cerca y con mejor iluminación."
                            } else {
                                onTextRecognized(recognized)
                            }
                        }.onFailure { error ->
                            cameraError = error.message ?: "No se pudo reconocer la escritura manuscrita."
                        }
                    }
                    return
                }

                val image = runCatching {
                    InputImage.fromFilePath(context, Uri.fromFile(photoFile))
                }.getOrElse {
                    photoFile.delete()
                    mainExecutor.execute {
                        isProcessing = false
                        cameraError = "No se pudo abrir la foto. Intenta tomarla otra vez."
                    }
                    return
                }

                recognizer.process(image)
                    .addOnSuccessListener(mainExecutor) { result ->
                        photoFile.delete()
                        isProcessing = false
                        val recognized = result.text.trim()
                        if (recognized.isBlank()) {
                            cameraError = "No encontré texto en la imagen. Acerca la cámara, mejora la luz y vuelve a intentarlo."
                        } else {
                            onTextRecognized(recognized)
                        }
                    }
                    .addOnFailureListener(mainExecutor) {
                        photoFile.delete()
                        isProcessing = false
                        cameraError = "No se pudo leer el texto de esta foto. Intenta con una imagen más enfocada."
                    }
            }

            override fun onError(exception: ImageCaptureException) {
                photoFile.delete()
                mainExecutor.execute {
                    isProcessing = false
                    cameraError = exception.localizedMessage ?: "No se pudo tomar la foto."
                }
            }
        })
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF101426)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Escanear texto", color = Color.White, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Coloca la hoja dentro del encuadre", color = Color(0xFFB8C0DF), fontSize = 12.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar cámara", tint = Color.White)
                    }
                }

                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isProcessing) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(color = Color.White)
                                Text("Leyendo el texto…", color = Color.White)
                            }
                        }
                    }
                }

                Text(
                    "Puedes escanear sin conexión con el lector del teléfono o activar el reconocimiento manuscrito en la nube. La segunda opción envía la foto a Google Cloud Vision.",
                    color = Color(0xFFB8C0DF),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                OutlinedTextField(
                    value = cloudVisionKey,
                    onValueChange = { cloudVisionKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Clave de Cloud Vision (opcional)") },
                    placeholder = { Text("Pega aquí tu clave API") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !isProcessing,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF5A7BFF),
                        unfocusedBorderColor = Color(0xFF47506E),
                        focusedLabelColor = Color(0xFF9EB2FF),
                        unfocusedLabelColor = Color(0xFFB8C0DF)
                    )
                )

                Text(
                    "La clave solo permanece en memoria durante esta sesión. La lectura manuscrita requiere internet y puede generar cargos; no pegues una clave en el chat ni la publiques.",
                    color = Color(0xFFFFD28A),
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )

                if (cameraError.isNotBlank()) {
                    Text(cameraError, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                }

                Button(
                    onClick = { captureAndRead(useCloudVision = false) },
                    enabled = imageCapture != null && !isProcessing,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A7BFF))
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Leer texto en el teléfono", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { captureAndRead(useCloudVision = true) },
                    enabled = imageCapture != null && !isProcessing && cloudVisionKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB8C7FF))
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Reconocer letra manuscrita", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Google Cloud Vision's DOCUMENT_TEXT_DETECTION supports document images containing handwriting.
 * This request is explicit opt-in: callers must select the cloud button. The API key is never persisted.
 */
private fun recognizeHandwritingWithCloudVision(photoFile: File, apiKey: String): String {
    val encodedImage = Base64.encodeToString(photoFile.readBytes(), Base64.NO_WRAP)
    val requestJson = JSONObject().put(
        "requests",
        JSONArray().put(
            JSONObject()
                .put("image", JSONObject().put("content", encodedImage))
                .put("features", JSONArray().put(JSONObject().put("type", "DOCUMENT_TEXT_DETECTION")))
        )
    )

    val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
    val connection = (URL("https://vision.googleapis.com/v1/images:annotate?key=$encodedKey")
        .openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 20_000
        readTimeout = 45_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }

    try {
        connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(requestJson.toString()) }
        val status = connection.responseCode
        val responseStream = if (status in 200..299) connection.inputStream else connection.errorStream
        val responseText = responseStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val responseJson = runCatching { JSONObject(responseText) }.getOrElse {
            throw IOException("Respuesta no válida de Google Cloud Vision (HTTP $status).")
        }

        if (status !in 200..299) {
            val message = responseJson.optJSONObject("error")?.optString("message").orEmpty()
            throw IOException(
                when (status) {
                    400 -> "Cloud Vision rechazó la foto o la solicitud. $message"
                    403 -> "Cloud Vision no está habilitado para esta clave o el proyecto no tiene facturación activa. $message"
                    429 -> "Se alcanzó el límite de solicitudes de Cloud Vision. $message"
                    else -> "Cloud Vision respondió con HTTP $status. $message"
                }
            )
        }

        val results = responseJson.optJSONArray("responses")
            ?: throw IOException("Cloud Vision no devolvió resultados.")
        if (results.length() == 0) return ""
        val first = results.optJSONObject(0) ?: return ""
        first.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
            throw IOException("Cloud Vision: $it")
        }

        val documentText = first.optJSONObject("fullTextAnnotation")?.optString("text").orEmpty()
        if (documentText.isNotBlank()) return documentText.trim()

        return first.optJSONArray("textAnnotations")
            ?.optJSONObject(0)
            ?.optString("description")
            ?.trim()
            .orEmpty()
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun ScribiaScanReviewDialog(
    recognizedText: String,
    onUse: (String) -> Unit,
    onRetake: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(recognizedText) { mutableStateOf(recognizedText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Revisar texto detectado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Corrige cualquier palabra que se haya leído mal. Al usarlo, reemplazará el contenido actual del campo de texto.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 190.dp, max = 390.dp),
                    minLines = 7,
                    label = { Text("Transcripción") }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onUse(draft) }, enabled = draft.isNotBlank()) {
                Text("Usar texto")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onRetake) { Text("Volver a tomar") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        }
    )
}
