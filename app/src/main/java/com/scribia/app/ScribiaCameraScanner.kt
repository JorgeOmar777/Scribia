package com.scribia.app

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

private const val TAG = "ScribiaScanner"

/** Aviso que acompaña al texto cuando lo leyó la IA de Google. */
internal const val SCAN_NOTE_AI =
    "Este texto lo transcribió la IA de Google desde tu foto. Revísalo: puede equivocarse en nombres propios o palabras raras."

/**
 * @param onTextRecognized texto leído y una nota opcional sobre cómo se leyó (vacía = lector del teléfono).
 */
@Composable
internal fun ScribiaCameraScannerDialog(
    onTextRecognized: (text: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf("") }
    var processingMessage by remember { mutableStateOf("Preparando imagen…") }
    var capturedPhoto by remember { mutableStateOf<File?>(null) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropRegion by remember { mutableStateOf(ScribiaCropRegion.Full) }
    var aiEnabled by remember { mutableStateOf(ScribiaAiSettings.isEnabled(context)) }
    var aiKey by remember { mutableStateOf(ScribiaAiSettings.apiKey(context)) }

    val latestPhoto = rememberUpdatedState(capturedPhoto)
    val cameraProviderFuture = remember(context) {
        ProcessCameraProvider.getInstance(context)
    }
    // La cámara solo se enciende mientras se ve el visor; con la foto ya tomada se libera.
    val previewActive = capturedBitmap == null

    DisposableEffect(Unit) {
        onDispose { cameraExecutor.shutdown() }
    }

    DisposableEffect(cameraProviderFuture, lifecycleOwner, previewView, previewActive) {
        if (!previewActive) {
            return@DisposableEffect onDispose { }
        }
        var disposed = false
        imageCapture = null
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
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setResolutionSelector(photoResolutionSelector())
                        .setJpegQuality(95)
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
                    Log.e(TAG, "No se pudo preparar la cámara", it)
                    cameraError = "No se pudo preparar la cámara. Cierra otras apps que puedan estar usándola e inténtalo de nuevo."
                }
            }
        }, mainExecutor)

        onDispose {
            disposed = true
            imageCapture = null
            runCatching {
                if (cameraProviderFuture.isDone) cameraProviderFuture.get().unbindAll()
            }
        }
    }

    DisposableEffect(Unit) {
        // Solo se borra el archivo temporal. El bitmap NO se recicla a mano: todavía puede estar
        // dibujándose en pantalla y reciclarlo cerraba la app; el recolector de basura lo libera.
        onDispose { latestPhoto.value?.delete() }
    }

    fun clearCapturedPhoto() {
        capturedPhoto?.delete()
        capturedPhoto = null
        capturedBitmap = null
        cropRegion = ScribiaCropRegion.Full
        cameraError = ""
    }

    fun capturePhoto() {
        val capture = imageCapture ?: return
        if (isProcessing) return

        isProcessing = true
        cameraError = ""
        processingMessage = "Guardando fotografía…"
        val photoFile = File(
            context.cacheDir,
            "scribia_scan_" + System.currentTimeMillis() + ".jpg"
        )
        val output = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(output, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                scope.launch {
                    try {
                        processingMessage = "Preparando la foto para recortarla…"
                        val bitmap = withContext(Dispatchers.IO) {
                            decodeUprightBitmap(photoFile)
                        }
                        clearCapturedPhoto()
                        capturedPhoto = photoFile
                        capturedBitmap = bitmap
                        cropRegion = ScribiaCropRegion.Full
                    } catch (cancelled: CancellationException) {
                        photoFile.delete()
                        throw cancelled
                    } catch (failure: Throwable) {
                        Log.e(TAG, "No se pudo abrir la fotografía", failure)
                        photoFile.delete()
                        cameraError = describeScanFailure(
                            failure,
                            "No se pudo abrir la fotografía. Intenta tomarla otra vez."
                        )
                    } finally {
                        isProcessing = false
                    }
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

    fun recognizeSelectedArea() {
        val sourceBitmap = capturedBitmap ?: return
        val sourceFile = capturedPhoto ?: return
        if (isProcessing) return

        isProcessing = true
        cameraError = ""
        processingMessage = "Recortando el área seleccionada…"
        val selectedRegion = cropRegion
        val aiKeyNow = aiKey.trim()
        val useAi = aiEnabled && ScribiaAiSettings.looksLikeKey(aiKeyNow)

        scope.launch {
            var croppedBitmap: Bitmap? = null
            try {
                val area = withContext(Dispatchers.IO) {
                    cropBitmap(sourceBitmap, selectedRegion)
                }
                croppedBitmap = area

                var engineNote = ""
                var recognized: String? = null

                if (useAi) {
                    processingMessage = "Leyendo con la IA de Google…"
                    try {
                        recognized = ScribiaAiTranscriber.transcribe(aiKeyNow, area)
                        engineNote = SCAN_NOTE_AI
                    } catch (failure: ScribiaAiException) {
                        Log.w(TAG, "La IA de Google no pudo leer la foto", failure)
                        engineNote = "La IA de Google no pudo leer esta foto: ${failure.message} " +
                            "Por eso se usó el lector del teléfono."
                    }
                }

                val finalText: String = recognized ?: readOnDevice(context, area) { message ->
                    mainExecutor.execute { processingMessage = message }
                }

                if (finalText.isBlank()) {
                    cameraError = "No encontré texto claro en esa zona. Amplía el recuadro para incluir los renglones completos o vuelve a tomar la foto."
                } else {
                    sourceFile.delete()
                    capturedPhoto = null
                    onTextRecognized(finalText, engineNote)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Log.e(TAG, "Falló la lectura de la foto", failure)
                cameraError = describeScanFailure(
                    failure,
                    "No se pudo reconocer la escritura manuscrita. Intenta con otra foto."
                )
            } finally {
                // El recorte "completo" es la misma foto que sigue en pantalla: no se recicla.
                croppedBitmap?.takeIf { it !== sourceBitmap && !it.isRecycled }?.recycle()
                isProcessing = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF101426)
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (capturedBitmap == null) "Escanear escritura" else "Enmarcar texto",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                            )
                            Text(
                                if (capturedBitmap == null) "Coloca la hoja dentro del encuadre"
                                else "La foto quedó guardada. Selecciona qué parte quieres leer.",
                                color = Color(0xFFB8C0DF),
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = onDismiss, enabled = !isProcessing) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar cámara", tint = Color.White)
                        }
                    }

                    val photo = capturedBitmap
                    if (photo == null) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black)
                        ) {
                            AndroidView(
                                factory = {
                                    // Al volver a tomar la foto el visor se vuelve a montar: si aún
                                    // tuviera el contenedor anterior, Android cerraba la app.
                                    (previewView.parent as? ViewGroup)?.removeView(previewView)
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        ScribiaAiPanel(
                            enabled = aiEnabled,
                            apiKey = aiKey,
                            onChange = { enabled, key ->
                                aiEnabled = enabled
                                aiKey = key
                                ScribiaAiSettings.save(context, enabled, key)
                            }
                        )

                        Text(
                            "Toma una foto de la hoja. Después podrás marcar con el dedo el área exacta que quieres reconocer. Con el lector del teléfono, la primera vez se descargan los modelos (aprox. 78 MB) y tus fotos no salen del teléfono.",
                            color = Color(0xFFB8C0DF),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )

                        if (cameraError.isNotBlank()) {
                            Text(cameraError, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                        }

                        Button(
                            onClick = { capturePhoto() },
                            enabled = imageCapture != null && !isProcessing,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A7BFF))
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null)
                            Spacer(Modifier.width(9.dp))
                            Text("Tomar foto", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    } else {
                        Text(
                            "Arrastra el dedo sobre la foto para enmarcar los renglones que quieres leer. La selección inicial incluye toda la imagen.",
                            color = Color(0xFFB8C0DF),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Text(
                            if (aiEnabled && ScribiaAiSettings.looksLikeKey(aiKey)) {
                                "Se leerá con la IA de Google: el área elegida se envía a Google."
                            } else {
                                "Se leerá en tu teléfono: la foto no se sube a ningún servidor."
                            },
                            color = Color(0xFF8FB0FF),
                            fontSize = 12.sp
                        )

                        ScribiaPhotoCropSelector(
                            bitmap = photo,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            onCropChanged = { cropRegion = it }
                        )

                        if (cameraError.isNotBlank()) {
                            Text(cameraError, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { clearCapturedPhoto() },
                                enabled = !isProcessing,
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Volver a tomar")
                            }
                            Button(
                                onClick = { recognizeSelectedArea() },
                                enabled = !isProcessing,
                                modifier = Modifier.weight(1.25f).height(54.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A7BFF))
                            ) {
                                Text("Hecho · leer selección", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            }
                        }
                    }
                }

                if (isProcessing) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = Color(0xFF202846),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = Color.White)
                                Text(processingMessage, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Devuelve la misma foto si el recuadro la abarca completa; si no, una copia recortada. */
private fun cropBitmap(source: Bitmap, region: ScribiaCropRegion): Bitmap {
    val rect = cropPixels(source.width, source.height, region.left, region.top, region.right, region.bottom)
    require(rect.width >= 48 && rect.height >= 48) {
        "El recuadro es demasiado pequeño. Selecciona un área más amplia."
    }
    if (rect.isWholeImage(source.width, source.height)) return source
    return Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
}

/** Lectura local: modelos (se descargan una vez), OCR y corrección española. */
private suspend fun readOnDevice(context: Context, area: Bitmap, onMessage: (String) -> Unit): String {
    val models = HtrModelRepository.ensureDownloaded(context) { message -> onMessage(message) }
    onMessage("Reconociendo escritura en español en el teléfono…")

    val diagnostics = if (ScribiaOcrDiagnostics.isEnabled(context)) {
        ScribiaOcrDiagnostics(context)
    } else {
        null
    }

    val rawRecognized = withContext(Dispatchers.IO) {
        ScribiaOfflineHtr(context, models).use { engine ->
            engine.recognize(area, diagnostics)
        }
    }

    onMessage("Corrigiendo palabras y limpiando símbolos extraños…")
    val recognized = withContext(Dispatchers.IO) {
        SpanishContextOcrCorrector.correctText(context, rawRecognized)
    }

    if (diagnostics != null) {
        withContext(Dispatchers.IO) {
            diagnostics.finish(rawRecognized, recognized)
        }
    }
    return recognized
}

/** Tamaño de foto que pide la cámara: ~12 MP bastan y evitan archivos enormes de 50–200 MP. */
private fun photoResolutionSelector(): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(4032, 3024),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
            )
        )
        .build()

/** Mensaje en español para la persona; el detalle técnico completo queda en Logcat. */
internal fun describeScanFailure(failure: Throwable, fallback: String): String = when (failure) {
    is OutOfMemoryError ->
        "Se acabó la memoria del teléfono al leer la foto. Cierra otras apps, elige un área más pequeña e inténtalo otra vez."
    is UnsatisfiedLinkError ->
        "Este teléfono no pudo cargar el motor de lectura (${failure.message.orEmpty().take(120)})."
    is IllegalArgumentException, is IllegalStateException ->
        failure.message?.takeIf { it.isNotBlank() } ?: fallback
    else -> {
        val detail = failure.message?.takeIf { it.isNotBlank() }?.take(160)
        val type = failure.javaClass.simpleName
        if (detail != null) "$fallback ($type: $detail)" else "$fallback ($type)"
    }
}

@Composable
internal fun ScribiaScanReviewDialog(
    recognizedText: String,
    note: String = "",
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
                    if (note.isNotBlank()) {
                        "$note Puedes editar el resultado antes de usarlo."
                    } else {
                        "Scribia aplicó la corrección española y quitó símbolos que no parecen texto. Revisa nombres propios, términos técnicos y cualquier palabra dudosa. Puedes editar el resultado antes de usarlo."
                    },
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
