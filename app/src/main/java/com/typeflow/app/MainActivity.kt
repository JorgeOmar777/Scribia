package com.typeflow.app

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

private val InkBg = Color(0xFF12162A)
private val CardBg = Color(0xFF1A2038)
private val SurfaceBg = Color(0xFF202846)
private val FieldBg = Color(0xFF232B4A)
private val Accent = Color(0xFF5A7BFF)
private val SoftText = Color(0xFFB8C0DF)
private val MainText = Color(0xFFEEF1FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Firebase AI Logic keeps the Gemini Developer API key behind Firebase's proxy.
        // The Firebase config is added after the project is created in the Firebase console.
        if (BuildConfig.TYPEFLOW_FIREBASE_CONFIGURED) {
            try {
                Firebase.initialize(context = this)
                Firebase.appCheck.installAppCheckProviderFactory(
                    if (BuildConfig.DEBUG) {
                        DebugAppCheckProviderFactory.getInstance()
                    } else {
                        PlayIntegrityAppCheckProviderFactory.getInstance()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "No se pudo iniciar la conexión segura con Firebase: ${e.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        try {
            if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo iniciar el motor Python: ${e.message}", Toast.LENGTH_LONG).show()
        }
        setContent { TypeflowTheme { TypeflowScreen() } }
    }
}

@Composable
private fun TypeflowTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Accent,
        onPrimary = Color.White,
        background = InkBg,
        surface = CardBg,
        onSurface = MainText,
        onBackground = MainText,
        secondary = Color(0xFFFFC247),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun TypeflowScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("texto") }
    var text by remember { mutableStateOf("Hola. Esta es una prueba de Typeflow.\n\nEscribe aquí lo que quieras convertir a tu letra.") }
    var mathText by remember { mutableStateOf("") }
    val activeText = if (mode == "texto") text else mathText
    var typeface by remember { mutableStateOf("Ian") }
    var paper by remember { mutableStateOf("rayas") }
    var background by remember { mutableStateOf("digital") }
    var ink by remember { mutableStateOf("negro") }
    var typefaces by remember { mutableStateOf(listOf("Ian", "Jorge")) }
    var isGenerating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Listo. Escribe algo y pulsa Generar escritura.") }
    var error by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(listOf<String>()) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var previewRevision by remember { mutableIntStateOf(0) }
    var scenePath by remember { mutableStateOf("") }
    var showFullscreen by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var diagnostics by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var showScanReview by remember { mutableStateOf(false) }
    var scannedText by remember { mutableStateOf("") }
    // true cuando la cámara se abrió desde "Nuevo cálculo": se lee código de cálculo y no texto corrido
    var scanMath by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showScanner = true
        else error = "Typeflow necesita permiso de cámara para escanear una hoja."
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                val mod = Python.getInstance().getModule("typeflow_api")
                val names = mod.callAttr("get_typefaces_json").toString()
                val diag = mod.callAttr("diagnostics_json").toString()
                withContext(Dispatchers.Main) {
                    val arr = org.json.JSONArray(names)
                    typefaces = (0 until arr.length()).map { arr.getString(it) }
                    if (typefaces.isNotEmpty() && typeface !in typefaces) typeface = typefaces.first()
                    diagnostics = diag
                }
            }.onFailure { ex -> withContext(Dispatchers.Main) { error = "No se pudo cargar el motor: ${ex.message}" } }
        }
    }

    // Recarga el PNG aunque el motor reescriba las mismas rutas de archivo.
    LaunchedEffect(files, pageIndex, previewRevision) {
        val path = files.getOrNull(pageIndex)
        preview = if (path == null) null else withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2; inPreferredConfig = Bitmap.Config.RGB_565 }
            BitmapFactory.decodeFile(path, opts)
        }
    }

    val isWide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 760
    val scroll = rememberScrollState()

    Surface(modifier = Modifier.fillMaxSize(), color = InkBg) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = if (isWide) 28.dp else 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).background(Accent, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text("S", color = Color.White, fontWeight = FontWeight.Black, fontSize = 28.sp)
                }
                Column(Modifier.weight(1f)) {
                    Text("Typeflow", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = MainText)
                    Text("Convierte texto y cálculos a tu escritura manuscrita", fontSize = 12.sp, color = SoftText)
                }
                Text("TEST", color = Color(0xFFFFC247), fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }

            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("¿Qué quieres crear?", color = MainText, fontWeight = FontWeight.SemiBold)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("texto" to "Nuevo texto", "calculo" to "Nuevo cálculo").forEachIndexed { i, item ->
                            SegmentedButton(
                                selected = mode == item.first,
                                onClick = { mode = item.first; error = "" },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2)
                            ) { Text(item.second, fontSize = 13.sp) }
                        }
                    }
                    OutlinedTextField(
                        value = activeText,
                        onValueChange = { if (mode == "texto") text = it else mathText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 170.dp),
                        placeholder = { Text(if (mode == "texto") "Escribe o pega tu texto…" else "Ejemplo: \\frac{1}{2} + x^2", color = SoftText) },
                        label = { Text(if (mode == "texto") "Tu texto" else "Tu cálculo") },
                        minLines = 6,
                        trailingIcon = {
                            IconButton(onClick = {
                                scanMath = mode == "calculo"
                                if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    showScanner = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }) {
                                Icon(
                                    Icons.Default.PhotoCamera,
                                    contentDescription = if (mode == "texto") "Escanear texto con la cámara" else "Escanear cálculo con la cámara",
                                    tint = Accent
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = FieldBg, unfocusedContainerColor = FieldBg,
                            focusedTextColor = MainText, unfocusedTextColor = MainText,
                            focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF3B456C),
                            focusedLabelColor = Accent, unfocusedLabelColor = SoftText,
                            cursorColor = Accent
                        ),
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (mode == "texto") {
                        Text(
                            "Toca la cámara para escanear una hoja. Podrás revisar y corregir el texto antes de generar.",
                            color = SoftText, fontSize = 11.sp, lineHeight = 15.sp
                        )
                    }
                    if (mode == "calculo") {
                        Text(
                            "Toca la cámara para escanear tus apuntes de cálculo: se copian con fracciones, exponentes y derivadas. La lectura es aproximada; podrás corregirla antes de generar.",
                            color = SoftText, fontSize = 11.sp, lineHeight = 15.sp
                        )
                        OutlinedButton(
                            onClick = {
                                val rules = context.assets.open("calculation_rules.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Reglas de transcripción matemática", rules))
                                Toast.makeText(context, "Reglas copiadas. Adjunta la foto a tu IA y pega las reglas.", Toast.LENGTH_LONG).show()
                            }, modifier = Modifier.fillMaxWidth()
                        ) { Text("Copiar reglas para transcribir con IA") }
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Ajustes de escritura", color = MainText, fontWeight = FontWeight.SemiBold)
                    if (isWide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Selector("Tipografía", typeface, typefaces, { typeface = it }, Modifier.weight(1f))
                            Selector("Tipo de hoja", paper, listOf("rayas", "cuadros", "blanca"), { paper = it }, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Selector("Fondos", if (background == "real") "Fondo real" else "Fondo digital", listOf("Fondo digital", "Fondo real"), { background = if (it == "Fondo real") "real" else "digital" }, Modifier.weight(1f))
                            Selector("Tinta", ink, listOf("negro", "azul", "lapiz"), { ink = it }, Modifier.weight(1f))
                        }
                    } else {
                        Selector("Tipografía", typeface, typefaces, { typeface = it })
                        Selector("Tipo de hoja", paper, listOf("rayas", "cuadros", "blanca"), { paper = it })
                        Selector("Fondos", if (background == "real") "Fondo real" else "Fondo digital", listOf("Fondo digital", "Fondo real"), { background = if (it == "Fondo real") "real" else "digital" })
                        Selector("Tinta", ink, listOf("negro", "azul", "lapiz"), { ink = it })
                    }
                    Button(
                        onClick = {
                            if (activeText.isBlank()) { error = "Escribe o pega primero el contenido que quieres convertir."; return@Button }
                            isGenerating = true
                            error = ""
                            preview = null
                            scenePath = ""
                            status = "Generando con la tipografía $typeface…"
                            val output = File(context.filesDir, "typeflow/output").apply { mkdirs() }.absolutePath
                            val seed = Random.nextInt(1, 2_000_000_000)
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        val mod = Python.getInstance().getModule("typeflow_api")
                                        val fn = if (mode == "calculo") "generate_math" else "generate_text"
                                        val result = mod.callAttr(fn, activeText, typeface, paper, background, ink, seed, output).toString()
                                        val obj = JSONObject(result)
                                        val arr = obj.getJSONArray("files")
                                        val generated = (0 until arr.length()).map { arr.getString(it) }
                                        Triple(generated, obj, obj.optString("scene", ""))
                                    }
                                }.onSuccess { (newFiles, obj, newScene) ->
                                    files = newFiles
                                    scenePath = newScene
                                    pageIndex = 0
                                    previewRevision++
                                    isGenerating = false
                                    status = "${if (mode == "calculo") "Cálculo" else "Escritura"} generado · ${newFiles.size} página(s)."
                                    val missing = obj.getJSONArray("missing")
                                    if (missing.length() > 0) error = "Faltan muestras para: " + (0 until missing.length()).joinToString(", ") { missing.getString(it) }
                                    else if (obj.optBoolean("truncated")) error = "El texto alcanzó el límite de páginas de v19 (40)."
                                }.onFailure { ex ->
                                    isGenerating = false
                                    status = "No se pudo generar el contenido."
                                    error = ex.message ?: ex.toString()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        enabled = !isGenerating,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, disabledContainerColor = Accent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isGenerating) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text(if (mode == "calculo") "Generar cálculo" else "Generar escritura", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Vista previa", color = MainText, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (files.isNotEmpty()) {
                            TextButton(onClick = { showFullscreen = true }) { Text("Ampliar") }
                            TextButton(onClick = { showEditor = true }, enabled = !isGenerating && scenePath.isNotBlank()) { Text("Editar") }
                        }
                    }
                    Text(status, color = SoftText, fontSize = 11.sp)
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = if (isWide) 620.dp else 480.dp)
                            .background(Color(0xFF171D32), RoundedCornerShape(14.dp)).padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (preview != null) {
                            Image(bitmap = preview!!.asImageBitmap(), contentDescription = "Página manuscrita generada", modifier = Modifier.fillMaxWidth().heightIn(max = if (isWide) 590.dp else 450.dp), contentScale = ContentScale.Fit)
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Tu hoja aparecerá aquí", color = SoftText, fontWeight = FontWeight.Medium)
                                Text("La vista previa se genera con las muestras originales de Ian y Jorge.", color = SoftText.copy(alpha = 0.7f), fontSize = 12.sp)
                            }
                        }
                    }
                    if (files.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) }, enabled = pageIndex > 0) { Icon(Icons.Default.ArrowBack, "Página anterior", tint = MainText) }
                            Text("Página ${pageIndex + 1} de ${files.size}", color = SoftText, modifier = Modifier.padding(horizontal = 12.dp))
                            IconButton(onClick = { pageIndex = (pageIndex + 1).coerceAtMost(files.lastIndex) }, enabled = pageIndex < files.lastIndex) { Icon(Icons.Default.ArrowForward, "Página siguiente", tint = MainText) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val path = files.getOrNull(pageIndex) ?: return@OutlinedButton
                                    val ok = saveImageToGallery(context, File(path))
                                    Toast.makeText(context, if (ok) "Imagen guardada en Pictures/Typeflow" else "No se pudo guardar la imagen", Toast.LENGTH_LONG).show()
                                }, modifier = Modifier.weight(1f)
                            ) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text("Guardar PNG") }
                            OutlinedButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        val result = runCatching { exportPdf(context, files) }
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, if (result.isSuccess) "PDF guardado" else "Error al crear PDF: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }, modifier = Modifier.weight(1f)
                            ) { Text("Guardar PDF") }
                        }
                        if (files.size > 1) {
                            OutlinedButton(
                                onClick = {
                                    val ok = saveAllImages(context, files)
                                    Toast.makeText(context, if (ok) "${files.size} páginas guardadas" else "Hubo un problema al guardar páginas", Toast.LENGTH_LONG).show()
                                }, modifier = Modifier.fillMaxWidth()
                            ) { Text("Guardar todas las páginas") }
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    val result = runCatching { exportZip(context, files) }
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, if (result.isSuccess) "ZIP guardado en Descargas/Typeflow" else "Error al crear ZIP: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }, modifier = Modifier.fillMaxWidth()
                        ) { Text("Exportar todas las páginas en ZIP") }
                    }
                }
            }

            if (error.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3A2632)), shape = RoundedCornerShape(12.dp)) {
                    Text(error, color = Color(0xFFFFCDD2), modifier = Modifier.padding(14.dp), fontSize = 13.sp)
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = SurfaceBg), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Versión de prueba", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Typeflow permite generar texto y cálculos, escanear texto desde la cámara, revisar la transcripción y editar los renglones de la hoja.", color = SoftText, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showScanner) {
        TypeflowScanDialog(
            onTextRecognized = { result ->
                scannedText = result
                showScanner = false
                showScanReview = true
            },
            onDismiss = { showScanner = false },
            math = scanMath
        )
    }

    if (showScanReview) {
        TypeflowScanReviewDialog(
            recognizedText = scannedText,
            onUse = { correctedText ->
                if (scanMath) {
                    mathText = correctedText
                    mode = "calculo"
                    status = "Cálculo transcrito. Revísalo y pulsa Generar cálculo."
                } else {
                    text = correctedText
                    mode = "texto"
                    status = "Texto transcrito. Revísalo y pulsa Generar escritura."
                }
                scannedText = ""
                showScanReview = false
                error = ""
            },
            onRetake = {
                showScanReview = false
                showScanner = true
            },
            onDismiss = {
                showScanReview = false
                scannedText = ""
            },
            math = scanMath
        )
    }

    if (showFullscreen && preview != null) {
        TypeflowFullscreenPreview(
            bitmap = preview!!,
            page = pageIndex,
            pages = files.size,
            onPrevious = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
            onNext = { pageIndex = (pageIndex + 1).coerceAtMost(files.lastIndex) },
            onDismiss = { showFullscreen = false }
        )
    }

    if (showEditor && scenePath.isNotBlank()) {
        TypeflowEditorDialog(
            scenePath = scenePath,
            startPage = pageIndex,
            onDismiss = { showEditor = false },
            onApplied = { updatedFiles, updatedScene, editedPage ->
                files = updatedFiles
                scenePath = updatedScene
                pageIndex = editedPage.coerceIn(0, (updatedFiles.size - 1).coerceAtLeast(0))
                previewRevision++
                showEditor = false
                status = "Cambios aplicados. La vista previa ya está actualizada."
            },
            onError = { error = it }
        )
    }
}

@Composable
private fun Selector(label: String, value: String, options: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = SoftText, fontSize = 11.sp, modifier = Modifier.padding(bottom = 5.dp))
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
                Text(value, color = MainText, modifier = Modifier.weight(1f), fontSize = 13.sp)
                Text("⌄", color = SoftText, fontSize = 18.sp)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { opt ->
                    DropdownMenuItem(text = { Text(opt) }, onClick = { onSelect(opt); expanded = false })
                }
            }
        }
    }
}

private fun saveImageToGallery(context: android.content.Context, file: File): Boolean {
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Typeflow_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Typeflow")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("No se pudo crear el archivo")
        context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("No se pudo abrir el destino")
        true
    }.getOrDefault(false)
}

private fun saveAllImages(context: android.content.Context, paths: List<String>): Boolean {
    return paths.all { saveImageToGallery(context, File(it)) }
}

private fun exportZip(context: android.content.Context, paths: List<String>) {
    val temp = File(context.cacheDir, "typeflow_export_${System.currentTimeMillis()}.zip")
    ZipOutputStream(FileOutputStream(temp)).use { zip ->
        paths.forEachIndexed { index, path ->
            val file = File(path)
            zip.putNextEntry(ZipEntry("Typeflow_pagina_${(index + 1).toString().padStart(2, '0')}.png"))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "Typeflow_${System.currentTimeMillis()}.zip")
        put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Typeflow")
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("No se pudo crear el ZIP")
    context.contentResolver.openOutputStream(uri)?.use { out -> temp.inputStream().use { it.copyTo(out) } }
        ?: error("No se pudo guardar el ZIP")
    temp.delete()
}

private fun exportPdf(context: android.content.Context, paths: List<String>) {
    val pdf = PdfDocument()
    try {
        paths.forEachIndexed { index, path ->
            val bitmap = BitmapFactory.decodeFile(path) ?: error("No se pudo abrir la página ${index + 1}")
            val pageW = 595
            val pageH = (pageW.toFloat() * bitmap.height / bitmap.width).toInt().coerceAtLeast(842)
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create())
            val scale = minOf(pageW.toFloat() / bitmap.width, pageH.toFloat() / bitmap.height)
            val left = (pageW - bitmap.width * scale) / 2f
            val top = (pageH - bitmap.height * scale) / 2f
            val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            page.canvas.drawBitmap(bitmap, null, android.graphics.RectF(left, top, left + bitmap.width * scale, top + bitmap.height * scale), paint)
            pdf.finishPage(page)
            bitmap.recycle()
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Typeflow_${System.currentTimeMillis()}.pdf")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Typeflow")
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external")
        val uri = context.contentResolver.insert(collection, values) ?: error("No se pudo crear el PDF")
        context.contentResolver.openOutputStream(uri)?.use { pdf.writeTo(it) } ?: error("No se pudo guardar el PDF")
    } finally {
        pdf.close()
    }
}
