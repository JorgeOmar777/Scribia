package com.scribia.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chaquo.python.Python
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.min
import kotlin.math.max
import kotlin.math.roundToInt

private val EditorBg = Color(0xFF12162A)
private val EditorCard = Color(0xFF1A2038)
private val EditorAccent = Color(0xFF5A7BFF)
private val EditorText = Color(0xFFEEF1FF)
private val EditorSoft = Color(0xFFB8C0DF)
private val EditorWarn = Color(0xFFE03131)
private val EditorSelected = Color(0xFFF08C00)

@Composable
internal fun ScribiaFullscreenPreview(
    bitmap: Bitmap,
    page: Int,
    pages: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(page) { scale = 1f; offset = Offset.Zero }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset += pan
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF090B13)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Vista ampliada", color = EditorText, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    Text("${page + 1} / $pages", color = EditorSoft)
                    TextButton(onClick = onDismiss) { Text("Cerrar") }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Vista ampliada de la página",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                            .transformable(transform)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onPrevious, enabled = page > 0) { Text("‹ Anterior") }
                    TextButton(onClick = { scale = 1f; offset = Offset.Zero }) { Text("Ajustar") }
                    OutlinedButton(onClick = onNext, enabled = page < pages - 1) { Text("Siguiente ›") }
                }
                Text("Pellizca para acercar o alejar; arrastra para recorrer la hoja.", color = EditorSoft, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
            }
        }
    }
}

private data class EditorLayerUi(
    val index: Int, val label: String, val x: Int, val y: Int, val w: Int, val h: Int, val overlap: Boolean
)
private data class DragPreviewState(val index: Int, val delta: Offset = Offset.Zero)

private data class EditorUiState(
    val page: Int = 0, val pages: Int = 1, val width: Int = 1700, val height: Int = 2200,
    val selected: Int = -1, val layers: List<EditorLayerUi> = emptyList(),
    val canUndo: Boolean = false, val canRedo: Boolean = false, val canReset: Boolean = false
)
private fun parseEditorUi(raw: String): EditorUiState {
    if (raw.isBlank()) return EditorUiState()
    val obj = JSONObject(raw)
    val arr = obj.optJSONArray("layers") ?: JSONArray()
    val layers = (0 until arr.length()).map { i ->
        val layer = arr.getJSONObject(i)
        EditorLayerUi(layer.optInt("index", i), layer.optString("label"), layer.optInt("x"), layer.optInt("y"),
            layer.optInt("w"), layer.optInt("h"), layer.optBoolean("overlap"))
    }
    return EditorUiState(
        page = obj.optInt("page"), pages = obj.optInt("pages", 1),
        width = obj.optInt("width", 1700), height = obj.optInt("height", 2200),
        selected = obj.optInt("selected", -1), layers = layers,
        canUndo = obj.optBoolean("can_undo"), canRedo = obj.optBoolean("can_redo"), canReset = obj.optBoolean("can_reset")
    )
}

@Composable
internal fun ScribiaEditorDialog(
    scenePath: String,
    startPage: Int,
    onDismiss: () -> Unit,
    onApplied: (List<String>, String, Int) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stateJson by remember { mutableStateOf("") }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedOverlay by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(true) }
    var step by remember { mutableIntStateOf(6) }
    var stepMenu by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(false) }
    var dragPreview by remember { mutableStateOf<DragPreviewState?>(null) }
    var dragOverlay by remember { mutableStateOf<Bitmap?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val state = remember(stateJson) { parseEditorUi(stateJson) }
    val touchRadiusPx = with(LocalDensity.current) { 9.dp.toPx() }

    fun fitScale(bmp: Bitmap, size: IntSize): Float {
        if (size.width <= 0 || size.height <= 0) return 1f
        return min(size.width.toFloat() / bmp.width, size.height.toFloat() / bmp.height)
    }
    fun imagePoint(point: Offset): Offset? {
        val bmp = bitmap ?: return null
        val factor = fitScale(bmp, viewSize)
        val left = (viewSize.width - bmp.width * factor) / 2f
        val top = (viewSize.height - bmp.height * factor) / 2f
        val bitmapX = (point.x - left) / factor
        val bitmapY = (point.y - top) / factor
        if (bitmapX < 0f || bitmapY < 0f || bitmapX > bmp.width || bitmapY > bmp.height) return null

        // BitmapFactory decodes this large page at 1/2 size for mobile performance.
        // The Python editor model uses full scene coordinates (1700 x 2200), not bitmap pixels.
        val sceneX = bitmapX * state.width.toFloat() / bmp.width.toFloat()
        val sceneY = bitmapY * state.height.toFloat() / bmp.height.toFloat()
        return Offset(sceneX, sceneY)
    }

    suspend fun refresh(page: Int, raw: String? = null) {
        val loaded = withContext(Dispatchers.IO) {
            val mod = Python.getInstance().getModule("scribia_api")
            val json = raw ?: mod.callAttr("editor_state", page).toString()
            val pagePath = File(context.filesDir, "scribia/editor_preview_${page + 1}.png").apply { parentFile?.mkdirs() }.absolutePath
            mod.callAttr("editor_render_preview", page, pagePath)
            val pageOptions = BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val pageBitmap = BitmapFactory.decodeFile(pagePath, pageOptions)

            val selected = JSONObject(json).optInt("selected", -1)
            val overlayBitmap = if (selected >= 0) {
                val overlayPath = File(context.filesDir, "scribia/editor_highlight_${page + 1}.png").absolutePath
                mod.callAttr("editor_render_highlight", page, selected, overlayPath)
                val overlayOptions = BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(overlayPath, overlayOptions)
            } else null
            Triple(json, pageBitmap, overlayBitmap)
        }
        stateJson = loaded.first
        bitmap = loaded.second
        selectedOverlay = loaded.third
    }

    suspend fun runAction(name: String, vararg args: Any) {
        busy = true
        runCatching {
            val raw = withContext(Dispatchers.IO) {
                Python.getInstance().getModule("scribia_api").callAttr(name, *args).toString()
            }
            refresh(state.page, raw)
        }.onFailure { onError(it.message ?: it.toString()) }
        busy = false
    }

    LaunchedEffect(scenePath) {
        busy = true
        runCatching {
            val raw = withContext(Dispatchers.IO) {
                Python.getInstance().getModule("scribia_api").callAttr("editor_open", scenePath).toString()
            }
            refresh(0, raw)
            if (startPage > 0) {
                val next = withContext(Dispatchers.IO) {
                    Python.getInstance().getModule("scribia_api").callAttr("editor_set_page", startPage).toString()
                }
                refresh(startPage, next)
            }
        }.onFailure {
            onError("No se pudo abrir el editor: ${it.message}")
            onDismiss()
        }
        busy = false
    }

    Dialog(onDismissRequest = { if (!busy) {
        scope.launch { withContext(Dispatchers.IO) { runCatching { Python.getInstance().getModule("scribia_api").callAttr("editor_cancel") } }; onDismiss() }
    } }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = EditorBg) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Editar renglones", color = EditorText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Toca un renglón o arrástralo para acomodarlo", color = EditorSoft, fontSize = 11.sp)
                    }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { Python.getInstance().getModule("scribia_api").callAttr("editor_cancel") } }
                            onDismiss()
                        }
                    }, enabled = !busy) { Text("Cancelar") }
                    Button(onClick = {
                        scope.launch {
                            busy = true
                            runCatching {
                                val obj = withContext(Dispatchers.IO) {
                                    JSONObject(Python.getInstance().getModule("scribia_api").callAttr("editor_apply").toString())
                                }
                                val arr = obj.getJSONArray("files")
                                val paths = (0 until arr.length()).map { arr.getString(it) }
                                onApplied(paths, obj.optString("scene", scenePath), state.page)
                            }.onFailure { onError("No se pudieron aplicar los cambios: ${it.message}") }
                            busy = false
                        }
                    }, enabled = !busy && stateJson.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = EditorAccent), contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text(if (busy) "…" else "Aplicar")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    OutlinedButton(onClick = { scope.launch { runAction("editor_undo", state.page) } }, enabled = state.canUndo && !busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("↶ Deshacer", fontSize = 12.sp) }
                    OutlinedButton(onClick = { scope.launch { runAction("editor_redo", state.page) } }, enabled = state.canRedo && !busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("↷ Rehacer", fontSize = 12.sp) }
                    OutlinedButton(onClick = { scope.launch { runAction("editor_reset", state.page) } }, enabled = state.canReset && !busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Restablecer", fontSize = 12.sp) }
                    Spacer(Modifier.weight(1f))
                    Box {
                        OutlinedButton(onClick = { stepMenu = true }, contentPadding = PaddingValues(horizontal = 9.dp)) { Text("Paso: ${step} px", fontSize = 12.sp) }
                        DropdownMenu(expanded = stepMenu, onDismissRequest = { stepMenu = false }) {
                            listOf(1, 2, 3, 4, 6, 12, 25).forEach { value ->
                                DropdownMenuItem(text = { Text("$value px") }, onClick = { step = value; stepMenu = false })
                            }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f).background(Color(0xFF202437), RoundedCornerShape(14.dp)).padding(6.dp)
                        .onSizeChanged { viewSize = it }
                        .pointerInput(bitmap, state.page, viewSize, busy, state.width, state.height, touchRadiusPx) {
                            detectTapGestures { point ->
                                val bmp = bitmap
                                val mapped = imagePoint(point)
                                if (bmp != null && mapped != null) {
                                    val factor = fitScale(bmp, viewSize)
                                    val sceneScaleX = factor * bmp.width.toFloat() / state.width.toFloat()
                                    val sceneScaleY = factor * bmp.height.toFloat() / state.height.toFloat()
                                    val sceneScale = min(sceneScaleX, sceneScaleY).coerceAtLeast(0.0001f)
                                    val hitRadius = max(2, (touchRadiusPx / sceneScale).roundToInt())
                                    scope.launch { runAction("editor_select_at", state.page, mapped.x, mapped.y, hitRadius) }
                                }
                            }
                        }
                        .pointerInput(bitmap, state.page, viewSize, busy, following, state.width, state.height, state.layers) {
                            var dragStart = Offset.Zero
                            var dragTotal = Offset.Zero
                            var draggedIndex = -1
                            detectDragGestures(
                                onDragStart = { point ->
                                    dragStart = point
                                    dragTotal = Offset.Zero
                                    val scenePoint = imagePoint(point)
                                    draggedIndex = if (scenePoint == null) -1 else {
                                        state.layers.asReversed().firstOrNull { layer ->
                                            scenePoint.x >= layer.x && scenePoint.x <= layer.x + layer.w &&
                                                scenePoint.y >= layer.y && scenePoint.y <= layer.y + layer.h
                                        }?.index ?: -1
                                    }
                                    dragPreview = if (draggedIndex >= 0) DragPreviewState(draggedIndex) else null
                                    dragOverlay = null
                                    if (draggedIndex >= 0) {
                                        scope.launch {
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    val mod = Python.getInstance().getModule("scribia_api")
                                                    mod.callAttr("editor_select_index", state.page, draggedIndex)
                                                    val overlayPath = File(context.filesDir, "scribia/editor_drag_preview_${state.page + 1}_${draggedIndex}.png").absolutePath
                                                    mod.callAttr("editor_render_highlight", state.page, draggedIndex, overlayPath)
                                                    val options = BitmapFactory.Options().apply {
                                                        inSampleSize = 2
                                                        inPreferredConfig = Bitmap.Config.ARGB_8888
                                                    }
                                                    BitmapFactory.decodeFile(overlayPath, options)
                                                }
                                            }.onSuccess { dragOverlay = it }
                                                .onFailure { onError(it.message ?: "No se pudo preparar la previsualización.") }
                                        }
                                    }
                                },
                                onDrag = { change, amount ->
                                    dragTotal += amount
                                    dragPreview = dragPreview?.let { it.copy(delta = dragTotal) }
                                    change.consume()
                                },
                                onDragEnd = {
                                    val bmp = bitmap
                                    val factor = bmp?.let { fitScale(it, viewSize) } ?: 0f
                                    val selectedIndex = draggedIndex
                                    dragPreview = null
                                    dragOverlay = null
                                    if (bmp != null && selectedIndex >= 0 && factor > 0f) {
                                        val dxScene = (dragTotal.x / factor * state.width.toFloat() / bmp.width.toFloat()).roundToInt()
                                        val dyScene = (dragTotal.y / factor * state.height.toFloat() / bmp.height.toFloat()).roundToInt()
                                        if (dxScene != 0 || dyScene != 0) {
                                            scope.launch {
                                                busy = true
                                                runCatching {
                                                    val raw = withContext(Dispatchers.IO) {
                                                        val mod = Python.getInstance().getModule("scribia_api")
                                                        mod.callAttr("editor_select_index", state.page, selectedIndex)
                                                        mod.callAttr("editor_drag_move", state.page, selectedIndex, dxScene, dyScene, following).toString()
                                                    }
                                                    refresh(state.page, raw)
                                                }.onFailure { onError("No se pudo mover el renglón: ${it.message}") }
                                                busy = false
                                            }
                                        }
                                    }
                                },
                                onDragCancel = { dragPreview = null; dragOverlay = null }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        val pageBitmap = bitmap!!
                        Image(pageBitmap.asImageBitmap(), contentDescription = "Hoja editable", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        selectedOverlay?.let { overlay ->
                            Image(overlay.asImageBitmap(), contentDescription = "Renglón seleccionado resaltado",
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            dragPreview?.let { preview ->
                                dragOverlay?.let { ghost ->
                                    Image(
                                        ghost.asImageBitmap(),
                                        contentDescription = "Previsualización translúcida del renglón mientras se arrastra",
                                        modifier = Modifier.fillMaxSize().graphicsLayer {
                                            translationX = preview.delta.x
                                            translationY = preview.delta.y
                                            alpha = 0.46f
                                        },
                                        contentScale = ContentScale.Fit
                                    )
                                }
                            }
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            val factor = min(size.width / pageBitmap.width, size.height / pageBitmap.height)
                            val left = (size.width - pageBitmap.width * factor) / 2f
                            val top = (size.height - pageBitmap.height * factor) / 2f
                            // Convert original scene coordinates to the downsampled bitmap coordinate space.
                            val bitmapPerSceneX = pageBitmap.width.toFloat() / state.width.toFloat()
                            val bitmapPerSceneY = pageBitmap.height.toFloat() / state.height.toFloat()
                            state.layers.forEach { layer ->
                                if (layer.overlap) {
                                    val rectTopLeft = Offset(
                                        left + layer.x * bitmapPerSceneX * factor,
                                        top + layer.y * bitmapPerSceneY * factor
                                    )
                                    val rectSize = Size(
                                        layer.w * bitmapPerSceneX * factor,
                                        layer.h * bitmapPerSceneY * factor
                                    )
                                    drawRect(EditorWarn, rectTopLeft, rectSize, style = Stroke(width = 1.5.dp.toPx()))
                                }
                            }
                            state.layers.firstOrNull { it.index == state.selected }?.let { layer ->
                                val rectTopLeft = Offset(
                                    left + layer.x * bitmapPerSceneX * factor,
                                    top + layer.y * bitmapPerSceneY * factor
                                )
                                val rectSize = Size(
                                    layer.w * bitmapPerSceneX * factor,
                                    layer.h * bitmapPerSceneY * factor
                                )
                                drawRect(
                                    EditorSelected,
                                    rectTopLeft,
                                    rectSize,
                                    style = Stroke(
                                        width = 1.5.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()), 0f)
                                    )
                                )
                            }
                        }
                    } else {
                        CircularProgressIndicator(color = EditorAccent)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = following, onCheckedChange = { following = it }, enabled = !busy)
                    Column(Modifier.weight(1f)) {
                        Text("Mover también los renglones de abajo", color = EditorText, fontSize = 12.sp)
                        Text("El elegido y todos los que le siguen", color = EditorSoft, fontSize = 10.sp)
                    }
                    Text("${state.layers.size} renglones", color = EditorSoft, fontSize = 11.sp)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 116.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(state.layers, key = { it.index }) { layer ->
                        Row(
                            Modifier.fillMaxWidth().background(
                                when { layer.index == state.selected -> Color(0xFF343047); layer.overlap -> Color(0xFF382631); else -> EditorCard },
                                RoundedCornerShape(8.dp)
                            ).clickable(enabled = !busy) { scope.launch { runAction("editor_select_index", state.page, layer.index) } }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (layer.overlap) "⚠" else "${layer.index + 1}.", color = if (layer.overlap) Color(0xFFFF7777) else EditorSoft, fontSize = 12.sp)
                            Text(layer.label.substringAfter(". "), color = if (layer.index == state.selected) EditorText else EditorSoft,
                                fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp).weight(1f))
                            if (layer.index == state.selected) Text("Elegido", color = EditorSelected, fontSize = 10.sp)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { scope.launch { busy = true; runCatching {
                        val raw = withContext(Dispatchers.IO) { Python.getInstance().getModule("scribia_api").callAttr("editor_set_page", state.page - 1).toString() }
                        refresh(state.page - 1, raw)
                    }.onFailure { onError(it.message ?: it.toString()) }; busy = false } }, enabled = state.page > 0 && !busy) { Text("‹ Anterior") }
                    Text("Página ${state.page + 1} de ${state.pages}", color = EditorText, modifier = Modifier.padding(horizontal = 10.dp))
                    TextButton(onClick = { scope.launch { busy = true; runCatching {
                        val raw = withContext(Dispatchers.IO) { Python.getInstance().getModule("scribia_api").callAttr("editor_set_page", state.page + 1).toString() }
                        refresh(state.page + 1, raw)
                    }.onFailure { onError(it.message ?: it.toString()) }; busy = false } }, enabled = state.page < state.pages - 1 && !busy) { Text("Siguiente ›") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { scope.launch { runAction("editor_move", state.page, state.selected, -step, 0, following) } }, enabled = state.selected >= 0 && !busy) { Text("←") }
                    Spacer(Modifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        OutlinedButton(onClick = { scope.launch { runAction("editor_move", state.page, state.selected, 0, -step, following) } }, enabled = state.selected >= 0 && !busy, contentPadding = PaddingValues(horizontal = 18.dp)) { Text("↑") }
                        Spacer(Modifier.height(5.dp))
                        OutlinedButton(onClick = { scope.launch { runAction("editor_move", state.page, state.selected, 0, step, following) } }, enabled = state.selected >= 0 && !busy, contentPadding = PaddingValues(horizontal = 18.dp)) { Text("↓") }
                    }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = { scope.launch { runAction("editor_move", state.page, state.selected, step, 0, following) } }, enabled = state.selected >= 0 && !busy) { Text("→") }
                }
                Text(
                    if (dragPreview != null) "Suelta para colocar el renglón en esa posición."
                    else if (state.selected >= 0) "Renglón ${state.selected + 1} seleccionado · usa las flechas o arrástralo en la hoja."
                    else "Selecciona un renglón de la lista o tócalo en la hoja.",
                    color = EditorSoft, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}
