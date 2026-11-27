package com.scribia.app

import android.net.Uri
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
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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
    val recognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf("") }
    var processingMessage by remember { mutableStateOf("Procesando imagen…") }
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

    fun captureAndRead(handwriting: Boolean) {
        val capture = imageCapture ?: return
        if (isProcessing) return
        isProcessing = true
        cameraError = ""
        processingMessage = if (handwriting) "Preparando lector de apuntes en español…" else "Leyendo texto impreso…" 
        val photoFile = File(context.cacheDir, "scribia_scan_" + System.currentTimeMillis() + ".jpg")
        val output = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(output, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                if (!handwriting) {
                    val image = runCatching { InputImage.fromFilePath(context, Uri.fromFile(photoFile)) }
                        .getOrElse {
                            photoFile.delete()
                            mainExecutor.execute { isProcessing = false; cameraError = "No se pudo abrir la foto. Intenta tomarla otra vez." }
                            return
                        }
                    recognizer.process(image)
                        .addOnSuccessListener(mainExecutor) { result ->
                            photoFile.delete()
                            isProcessing = false
                            val recognized = result.text.trim()
                            if (recognized.isBlank()) cameraError = "No encontré texto. Acerca la cámara, mejora la luz y vuelve a intentarlo."
                            else onTextRecognized(recognized)
                        }
                        .addOnFailureListener(mainExecutor) {
                            photoFile.delete()
                            isProcessing = false
                            cameraError = "No se pudo leer el texto de esta foto. Intenta con una imagen más enfocada."
                        }
                    return
                }

                scope.launch {
                    try {
                        val models = HtrModelRepository.ensureDownloaded(context) { message ->
                            mainExecutor.execute { processingMessage = message }
                        }
                        processingMessage = "Reconociendo manuscrito en español en el teléfono…"
                        val recognized = withContext(Dispatchers.IO) {
                            val bitmap = decodeUprightBitmap(photoFile)
                            try {
                                ScribiaOfflineHtr(context, models).use { engine -> engine.recognize(bitmap) }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        if (recognized.isBlank()) {
                            cameraError = "No detecté renglones manuscritos con suficiente claridad. Aplana la hoja, llena el encuadre y evita sombras o movimiento."
                        } else onTextRecognized(recognized)
                    } catch (exception: Exception) {
                        cameraError = exception.message ?: "No se pudo reconocer la escritura manuscrita."
                    } finally {
                        photoFile.delete()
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
                                Text(processingMessage, color = Color.White)
                            }
                        }
                    }
                }

                Text(
                    "Lector de apuntes manuscritos en español con Kraken. Descarga sus modelos una vez (aprox. 74 MB); después procesa la foto en el teléfono, sin subirla a servidores.",
                    color = Color(0xFFB8C0DF),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                if (cameraError.isNotBlank()) {
                    Text(cameraError, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = { captureAndRead(handwriting = false) },
                    enabled = imageCapture != null && !isProcessing,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB8C0DF))
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Leer texto impreso")
                }

                Button(
                    onClick = { captureAndRead(handwriting = true) },
                    enabled = imageCapture != null && !isProcessing,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A7BFF))
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Reconocer manuscrito en español", fontWeight = FontWeight.Bold)
                }
            }
        }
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
