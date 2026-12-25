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

@Composable
internal fun ScribiaCameraScannerDialog(
    onTextRecognized: (String) -> Unit,
    onDismiss: () -> Unit,
    math: Boolean = false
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

    LaunchedEffect(Unit) {
        // La versión anterior guardaba aquí una llave de Google (opción ya eliminada): se borra.
        runCatching {
            context.applicationContext
                .getSharedPreferences("scribia_ai_settings", Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
    }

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
        scope.launch {
            var croppedBitmap: Bitmap? = null
            try {
                val area = withContext(Dispatchers.IO) {
                    cropBitmap(sourceBitmap, selectedRegion)
                }
                croppedBitmap = area

                val finalText: String = if (math) {
                    readMathOnDevice(context, area) { message ->
                        mainExecutor.execute { processingMessage = message }
                    }
                } else {
                    readOnDevice(context, area) { message ->
                        mainExecutor.execute { processingMessage = message }
                    }
                }

                if (finalText.isBlank()) {
                    cameraError = if (math) {
                        "No encontré símbolos claros en esa zona. Amplía el recuadro para incluir todo el cálculo o vuelve a tomar la foto con más luz."
                    } else {
                        "No encontré texto claro en esa zona. Amplía el recuadro para incluir los renglones completos o vuelve a tomar la foto."
                    }
                } else {
                    sourceFile.delete()
                    capturedPhoto = null
                    onTextRecognized(finalText)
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
                                when {
                                    capturedBitmap != null -> if (math) "Enmarcar cálculo" else "Enmarcar texto"
                                    math -> "Escanear cálculo"
                                    else -> "Escanear escritura"
                                },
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

                        Text(
                            if (math) {
                                "Toma una foto de tus apuntes de cálculo (fracciones, exponentes, derivadas…). Después podrás marcar con el dedo el área que quieres leer. Todo se lee en el teléfono con símbolos aprendidos de letra a mano: no se descarga nada ni se sube tu foto. El resultado es aproximado y podrás corregirlo antes de usarlo."
                            } else {
                                "Toma una foto de la hoja. Después podrás marcar con el dedo el área exacta que quieres reconocer. La primera vez se descargan los modelos (aprox. 78 MB); el procesamiento posterior es local y no sube tus fotos a servidores."
                            },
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

    val (rawRecognized, dictionaryApplied) = withContext(Dispatchers.IO) {
        ScribiaOfflineHtr(context, models).use { engine ->
            engine.recognize(area, diagnostics) to engine.usesLexiconReader
        }
    }

    // El lector con diccionario ya eligió cada palabra con sentido común; solo si no pudo
    // prepararse se aplica la corrección de ortografía de antes sobre la lectura directa.
    val recognized = if (dictionaryApplied) {
        rawRecognized
    } else {
        onMessage("Corrigiendo palabras y limpiando símbolos extraños…")
        withContext(Dispatchers.IO) {
            SpanishContextOcrCorrector.correctText(context, rawRecognized)
        }
    }

    if (diagnostics != null) {
        withContext(Dispatchers.IO) {
            diagnostics.finish(rawRecognized, recognized)
        }
    }
    return recognized
}

/** Lee los pixeles de un Bitmap fila por fila, sin hacer una copia completa en memoria. */
private class BitmapPixels(private val bitmap: Bitmap) : MathPixels {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
    override fun row(y: Int, out: IntArray) = bitmap.getPixels(out, 0, bitmap.width, 0, y, bitmap.width, 1)
}

/**
 * Lectura de apuntes de cálculo: todo local y sin descargas (la red que reconoce cada símbolo viene dentro de la
 * app); devuelve el código de la app con fracciones, exponentes, raíces, etc.
 */
private suspend fun readMathOnDevice(context: Context, area: Bitmap, onMessage: (String) -> Unit): String {
    onMessage("Leyendo símbolos y fracciones en el teléfono…")
    return withContext(Dispatchers.Default) {
        ScribiaMathReader.fromAssets(context).read(BitmapPixels(area))
    }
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
    onUse: (String) -> Unit,
    onRetake: () -> Unit,
    onDismiss: () -> Unit,
    math: Boolean = false
) {
    var draft by remember(recognizedText) { mutableStateOf(recognizedText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (math) "Revisar cálculo detectado" else "Revisar texto detectado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (math) {
                        "Scribia leyó cada símbolo y armó fracciones, exponentes y primas según su posición. La lectura es aproximada: revisa letras parecidas (c/e, 1/l, x), paréntesis y los tachones, y corrige lo que haga falta antes de usarlo."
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
                    label = { Text(if (math) "Código del cálculo" else "Transcripción") },
                    textStyle = if (math) {
                        androidx.compose.ui.text.TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 14.sp)
                    } else {
                        androidx.compose.ui.text.TextStyle.Default
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onUse(draft) }, enabled = draft.isNotBlank()) {
                Text(if (math) "Usar cálculo" else "Usar texto")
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
