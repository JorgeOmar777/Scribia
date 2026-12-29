package com.typeflow.app.foto

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

private const val TAG = "TypeflowCamara"

/**
 * Tomar una foto o elegirla de la galería. Entrega la imagen ya derecha y a un tamaño manejable; el
 * archivo de la cámara se borra en cuanto se abre. Con [onOriginal] entrega en cambio el archivo tal cual, con toda
 * su resolución, y quien lo recibe se encarga de borrarlo.
 */
@Composable
internal fun TomarFoto(ayuda: String, onFoto: (Bitmap) -> Unit, modifier: Modifier = Modifier, onOriginal: ((File) -> Unit)? = null) {
    val context = LocalContext.current
    val alcance = rememberCoroutineScope()
    var permiso by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var pedido by rememberSaveable { mutableStateOf(false) }
    var abriendo by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permiso = it; pedido = true }
    fun abrir(f: () -> Bitmap) {
        abriendo = true
        error = null
        alcance.launch {
            try { onFoto(withContext(Dispatchers.IO) { f() }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                Log.e(TAG, "No se pudo abrir la fotografía", e)
                error = describirFalla(e, "No se pudo abrir la fotografía. Intenta con otra.")
            } finally { abriendo = false }
        }
    }
    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null && onOriginal != null) alcance.launch {
            val f = File(context.cacheDir, "typeflow_foto_${System.currentTimeMillis()}.jpg")
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { e -> f.outputStream().use { e.copyTo(it) } } } }.onSuccess { onOriginal(f) }.onFailure { error = describirFalla(it, "No se pudo abrir esa imagen.") }
        }
        else if (uri != null) abrir { Fotos.abrir(context, uri) }
    }
    fun elegir() = galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    LaunchedEffect(Unit) { if (!permiso && !pedido) pedir.launch(Manifest.permission.CAMERA) }

    Column(modifier.fillMaxSize().navigationBarsPadding()) {
        Text(ayuda, style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        error?.let { Mensaje(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), error = true) { error = null } }
        if (permiso) Camara(Modifier.weight(1f).padding(top = 8.dp), abriendo, onError = { error = it }, onGaleria = { elegir() }) { f -> if (onOriginal != null) onOriginal(f) else abrir { try { Fotos.abrir(f) } finally { f.delete() } } }
        else Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("La cámara está desactivada", style = Tf.t.seccion, color = Tf.c.texto)
            Text("Sin ese permiso puedes usar una foto que ya tengas en tu galería.", style = Tf.t.cuerpo, color = Tf.c.suave, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
            BotonLapiz("Elegir de la galería", { elegir() }, Modifier.fillMaxWidth(), Iconos.Galeria, ocupado = abriendo)
            com.typeflow.app.ui.BotonTexto("Permitir la cámara", {
                // después de negarlo dos veces Android ya no pregunta: hay que ir a los ajustes del teléfono
                if (pedido) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                else pedir.launch(Manifest.permission.CAMERA)
            }, Modifier.padding(top = 8.dp))
        }
    }
    // al volver de los ajustes del teléfono el permiso pudo haber cambiado
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        permiso = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
}

@Composable
private fun Camara(modifier: Modifier, abriendo: Boolean, onError: (String) -> Unit, onGaleria: () -> Unit, onArchivo: (File) -> Unit) {
    val context = LocalContext.current
    val dueno = LocalLifecycleOwner.current
    val hilo = remember { Executors.newSingleThreadExecutor() }
    val principal = remember(context) { ContextCompat.getMainExecutor(context) }
    val visor = remember(context) { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var captura by remember { mutableStateOf<ImageCapture?>(null) }
    var camara by remember { mutableStateOf<Camera?>(null) }
    var luz by rememberSaveable { mutableStateOf(false) }
    var tomando by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { hilo.shutdown() } }
    DisposableEffect(dueno) {
        val futuro = ProcessCameraProvider.getInstance(context)
        var fuera = false
        futuro.addListener({
            val proveedor = runCatching { futuro.get() }.getOrNull()
            when {
                proveedor == null -> if (!fuera) onError("No se pudo iniciar la cámara. Puedes elegir una foto de tu galería.")
                fuera -> proveedor.unbindAll()
                else -> runCatching {
                    val vista = Preview.Builder().build().also { it.surfaceProvider = visor.surfaceProvider }
                    val c = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setResolutionSelector(tamanoDeFoto()).setJpegQuality(95).build()
                    proveedor.unbindAll()
                    camara = proveedor.bindToLifecycle(dueno, CameraSelector.DEFAULT_BACK_CAMERA, vista, c)
                    captura = c
                }.onFailure {
                    Log.e(TAG, "No se pudo preparar la cámara", it)
                    onError("No se pudo usar la cámara. Cierra otras apps que puedan estar usándola o elige una foto de tu galería.")
                }
            }
        }, principal)
        onDispose {
            fuera = true
            captura = null
            camara = null
            runCatching { if (futuro.isDone) futuro.get().unbindAll() }
        }
    }

    fun tomar() {
        val c = captura ?: return
        if (tomando || abriendo) return
        tomando = true
        c.flashMode = if (luz) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        val f = File(context.cacheDir, "typeflow_foto_${System.currentTimeMillis()}.jpg")
        c.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), hilo, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { principal.execute { tomando = false; onArchivo(f) } }
            override fun onError(e: ImageCaptureException) {
                Log.e(TAG, "No se pudo tomar la foto", e)
                f.delete()
                principal.execute { tomando = false; onError("No se pudo tomar la foto. Inténtalo otra vez.") }
            }
        })
    }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF111215)), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = {
                    // al volver a esta pantalla el visor se monta otra vez: no puede conservar el contenedor anterior
                    (visor.parent as? ViewGroup)?.removeView(visor)
                    visor
                },
                modifier = Modifier.fillMaxSize()
            )
            if (abriendo) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BotonIcono(Iconos.Galeria, "Elegir de la galería", onGaleria, habilitado = !abriendo)
            val listo = captura != null && !tomando && !abriendo
            Box(
                Modifier.size(74.dp).border(3.dp, if (listo) Tf.c.texto else Tf.c.tenue, CircleShape).padding(7.dp).clip(CircleShape).background(if (listo) Tf.c.lapiz else Tf.c.hundido)
                    .clickable(enabled = listo, role = Role.Button, onClick = { tomar() }).semantics { contentDescription = "Tomar foto" }.testTag("disparador"),
                contentAlignment = Alignment.Center
            ) { if (tomando) CircularProgressIndicator(Modifier.size(26.dp), color = Tf.c.texto, strokeWidth = 2.5.dp) }
            BotonIcono(Iconos.Sol, if (luz) "Apagar flash" else "Usar flash", { luz = !luz }, habilitado = camara?.cameraInfo?.hasFlashUnit() == true, activo = luz)
        }
    }
}

/** Unos 12 megapíxeles bastan para leer una hoja y evitan archivos enormes de 50 a 200. */
private fun tamanoDeFoto(): ResolutionSelector = ResolutionSelector.Builder()
    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
    .setResolutionStrategy(ResolutionStrategy(Size(4032, 3024), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
    .build()
