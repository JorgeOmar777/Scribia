package com.scribia.app

import android.graphics.Bitmap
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

@Composable
internal fun ScribiaCameraScannerDialog(
    onTextRecognized: (String) -> Unit,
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

    val latestPhoto = rememberUpdatedState(capturedPhoto)
    val latestBitmap = rememberUpdatedState(capturedBitmap)
    val cameraProviderFuture = remember(context) {
        ProcessCameraProvider.getInstance(context)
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
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(100)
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

    DisposableEffect(Unit) {
        onDispose {
            latestPhoto.value?.delete()
            latestBitmap.value?.takeUnless { it.isRecycled }?.recycle()
        }
    }

    fun clearCapturedPhoto() {
        capturedPhoto?.delete()
        capturedBitmap?.takeUnless { it.isRecycled }?.recycle()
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
                    } catch (exception: Exception) {
                        photoFile.delete()
                        cameraError = exception.message
                            ?: "No se pudo abrir la fotografía. Intenta tomarla otra vez."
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
                croppedBitmap = withContext(Dispatchers.IO) {
                    cropBitmap(sourceBitmap, selectedRegion)
                }

                val models = HtrModelRepository.ensureDownloaded(context) { message ->
                    mainExecutor.execute { processingMessage = message }
                }
                processingMessage = "Reconociendo escritura en español en el teléfono…"

                val diagnostics = if (ScribiaOcrDiagnostics.isEnabled(context)) {
                    ScribiaOcrDiagnostics(context)
                } else {
                    null
                }

                val rawRecognized = withContext(Dispatchers.IO) {
                    ScribiaOfflineHtr(context, models).use { engine ->
                        engine.recognize(croppedBitmap!!, diagnostics)
                    }
                }

                processingMessage = "Corrigiendo palabras y limpiando símbolos extraños…"
                val recognized = withContext(Dispatchers.IO) {
                    SpanishContextOcrCorrector.correctText(context, rawRecognized)
                }

                if (diagnostics != null) {
                    withContext(Dispatchers.IO) {
                        diagnostics.finish(rawRecognized, recognized)
                    }
                }

                if (recognized.isBlank()) {
                    cameraError = "No encontré texto claro en esa zona. Amplía el recuadro para incluir los renglones completos o vuelve a tomar la foto."
                } else {
                    sourceFile.delete()
                    capturedPhoto = null
                    // Keep the preview bitmap alive until the dialog is disposed. The
                    // DisposableEffect then releases it after Compose stops drawing it.
                    onTextRecognized(recognized)
                }
            } catch (exception: Exception) {
                cameraError = exception.message
                    ?: "No se pudo reconocer la escritura manuscrita. Intenta con otra foto."
            } finally {
                croppedBitmap?.takeUnless { it.isRecycled }?.recycle()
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
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Text(
                            "Toma una foto de la hoja. Después podrás marcar con el dedo el área exacta que quieres reconocer. La primera vez se descargan los modelos (aprox. 78 MB); el procesamiento posterior es local y no sube tus fotos a servidores.",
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

private fun cropBitmap(source: Bitmap, region: ScribiaCropRegion): Bitmap {
    val left = (region.left * source.width).toInt().coerceIn(0, source.width - 1)
    val top = (region.top * source.height).toInt().coerceIn(0, source.height - 1)
    val right = (region.right * source.width).toInt().coerceIn(left + 1, source.width)
    val bottom = (region.bottom * source.height).toInt().coerceIn(top + 1, source.height)
    val width = right - left
    val height = bottom - top

    require(width >= 48 && height >= 48) {
        "El recuadro es demasiado pequeño. Selecciona un área más amplia."
    }
    return Bitmap.createBitmap(source, left, top, width, height)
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
                    "Scribia aplicó la corrección española y quitó símbolos que no parecen texto. Revisa nombres propios, términos técnicos y cualquier palabra dudosa. Puedes editar el resultado antes de usarlo.",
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
