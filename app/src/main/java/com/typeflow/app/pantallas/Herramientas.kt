@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.Tinta
import com.typeflow.app.datos.ColorPropio
import com.typeflow.app.datos.Colores
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Dibujo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.launch

private const val DIGITAL = "digital"
private const val REAL = "real"
private val RAPIDAS = listOf("tinta:negro", "tinta:azul", "tinta:rojo")

/** Cómo se llama una herramienta para la persona: «Lápiz 2B», «Tinta azul» o el nombre que le puso a su color. */
@Composable
internal fun nombreTinta(t: Tinta): String {
    val propios by LocalNucleo.current.colores.todos.collectAsState()
    return nombreTinta(t, propios)
}

internal fun nombreTinta(t: Tinta, propios: List<ColorPropio>) = when {
    t.id == "tinta:negro" -> "Tinta negra"
    t.id == "tinta:rojo" -> "Tinta roja"
    t.id.startsWith("tinta:#") -> t.id.substringAfter('#').let { c -> propios.firstOrNull { it.color == c }?.nombre ?: Colores.nombrar(c) }
    !t.esGrafito -> "Tinta ${t.nombre.lowercase()}"
    t.nombre.startsWith("Lápiz") -> t.nombre
    else -> "Lápiz ${t.nombre}"
}

/**
 * Con qué se escribe, en dos familias que no se mezclan: Digital, tinta de cualquier color; y Real, lápices de
 * grafito de 2H a 6B. Las muestras son escritura de verdad del motor, de apoyar poco a apoyar mucho.
 */
@Composable
internal fun SelectorTinta(elegida: String, onElegir: (String) -> Unit, borde: Int = 20) {
    val n = LocalNucleo.current
    val quieto = LocalSinAnimacion.current
    var familia by rememberSaveable { mutableStateOf(if (elegida.startsWith("grafito:")) REAL else DIGITAL) }
    Column {
        Segmentos(listOf(DIGITAL to "Digital", REAL to "Real"), familia, { familia = it }, Modifier.padding(horizontal = borde.dp), listOf(Iconos.Gota, Iconos.Lapiz))
        AnimatedContent(
            familia, Modifier.padding(top = 14.dp), label = "familia",
            transitionSpec = {
                val s = if (targetState == REAL) 1 else -1
                if (quieto) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else ((slideInHorizontally(tween(220)) { it * s / 8 } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(tween(180)) { -it * s / 10 } + fadeOut(tween(100)))).using(SizeTransform(clip = false))
            }
        ) { f -> if (f == REAL) Reales(n, elegida, onElegir, borde) else Digitales(n, elegida, onElegir, borde) }
    }
}

@Composable
private fun Reales(n: Nucleo, elegida: String, onElegir: (String) -> Unit, borde: Int) {
    val tintas by n.tintas.collectAsState()
    val lapices = tintas.filter { it.esGrafito }
    val estado = rememberLazyListState()
    LaunchedEffect(lapices.size) { lapices.indexOfFirst { it.id == elegida }.takeIf { it > 1 }?.let { estado.scrollToItem(it - 1) } }
    Column {
        LazyRow(state = estado, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = borde.dp)) {
            items(lapices, key = { it.id }) { t -> MuestraTinta(t, t.nombre, t.id == elegida, Modifier.width(104.dp)) { onElegir(t.id) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = borde.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Más duro y claro", style = Tf.t.pie, color = Tf.c.suave)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp).height(3.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(Tf.c.linea, Tf.c.suave))))
            Text("Más blando y oscuro", style = Tf.t.pie, color = Tf.c.suave)
        }
    }
}

@Composable
private fun Digitales(n: Nucleo, elegida: String, onElegir: (String) -> Unit, borde: Int) {
    val tintas by n.tintas.collectAsState()
    val propios by n.colores.todos.collectAsState()
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = borde.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RAPIDAS.forEach { id -> val t = tintas.firstOrNull { it.id == id } ?: n.tinta(id); MuestraTinta(t, t.nombre, id == elegida, Modifier.weight(1f)) { onElegir(id) } }
        }
        Subtitulo("Más colores", Modifier.padding(top = 16.dp, bottom = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            tintas.filter { !it.esGrafito && it.id !in RAPIDAS }.forEach { t -> Punto(Color(t.color), t.nombre, t.id == elegida) { onElegir(t.id) } }
        }
        Subtitulo("Mis colores", Modifier.padding(top = 12.dp, bottom = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            propios.forEach { c -> PuntoPropio(n, c, elegida == "tinta:#${c.color}") { onElegir("tinta:#${c.color}") } }
            // un color usado que no se guardó también se ve, para poder guardarlo
            elegida.substringAfter("tinta:#", "").takeIf { it.isNotEmpty() && propios.none { p -> p.color == it } }?.let { c -> Punto(Color(n.tinta(elegida).color), "Sin guardar", true) { eligiendo = true } }
            PuntoNuevo { eligiendo = true }
        }
    }
    if (eligiendo) ElegirColor(elegida.substringAfter("tinta:#", "").ifEmpty { "1D8F6E" }, { eligiendo = false }) { onElegir("tinta:#$it") }
}

@Composable
private fun MuestraTinta(t: Tinta, nombre: String, elegida: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val n = LocalNucleo.current
    val c = Tf.c
    val orilla by animateColorAsState(if (elegida) c.azul else c.linea, label = "orilla")
    val k by animateFloatAsState(if (elegida) 1f else 0.97f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "elegida")
    Column(
        modifier.graphicsLayer { scaleX = k; scaleY = k }.clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, orilla, Pieza).selectable(selected = elegida, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Dibujo(t.id, null, Modifier.fillMaxWidth().height(54.dp).background(c.papel).padding(vertical = 4.dp)) { n.imagenGuardada("tinta|${t.id}") { Motor.imagen("muestra_tinta", t.id, 300, 130) } }
        Text(if (t.id == "grafito:mecanico") "Mecánico" else nombre, style = Tf.t.etiqueta, color = c.texto, maxLines = 1, modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp))
    }
}

@Composable
private fun Punto(color: Color, nombre: String, elegido: Boolean, modifier: Modifier = Modifier, favorito: Boolean = false, voz: String = "Color $nombre", onLargo: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Tf.c
    val t by animateDpAsState(if (elegido) 30.dp else 26.dp, spring(dampingRatio = 0.5f, stiffness = 600f), label = "punto")
    Column(
        modifier.width(68.dp).clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, onLongClick = onLargo, onLongClickLabel = if (onLargo != null) "Opciones de $nombre" else null, role = Role.RadioButton)
            .semantics { contentDescription = voz + if (elegido) ", en uso" else "" }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(38.dp).border(if (elegido) 2.5.dp else 0.dp, if (elegido) c.azul else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(t).clip(CircleShape).background(color).border(1.dp, c.linea.copy(alpha = 0.6f), CircleShape))
            if (favorito) Icon(Iconos.EstrellaLlena, null, Modifier.align(Alignment.TopEnd).size(13.dp), tint = c.lapiz)
        }
        Text(nombre, style = Tf.t.pie, color = c.suave, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun PuntoNuevo(onClick: () -> Unit) {
    val c = Tf.c
    Column(Modifier.width(68.dp).clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, role = Role.Button).semantics { contentDescription = "Elegir otro color" }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.sweepGradient(ARCOIRIS)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(19.dp).clip(CircleShape).background(c.superficie), contentAlignment = Alignment.Center) { Icon(Iconos.Crear, null, Modifier.size(15.dp), tint = c.texto) }
            }
        }
        Text("Nuevo", style = Tf.t.pie, color = c.azul, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Un color propio. Con una pulsación larga se renombra, se marca como favorito o se borra. */
@Composable
private fun PuntoPropio(n: Nucleo, c: ColorPropio, elegido: Boolean, onClick: () -> Unit) {
    val alcance = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var nombrar by remember { mutableStateOf(false) }
    Box {
        Punto(Color(0xFF000000 or c.color.toLong(16)), c.nombre, elegido, favorito = c.favorito, onLargo = { menu = true }, onClick = onClick)
        DropdownMenu(menu, { menu = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(12.dp)) {
            listOf(
                OpcionMenu(if (c.favorito) "Quitar de favoritos" else "Marcar como favorito", if (c.favorito) Iconos.EstrellaLlena else Iconos.Estrella) { alcance.launch { n.colores.favorito(c, !c.favorito) } },
                OpcionMenu("Renombrar", Iconos.Renombrar) { nombrar = true },
                OpcionMenu("Quitar de mis colores", Iconos.Eliminar, peligro = true) { alcance.launch { n.colores.eliminar(c) } }
            ).forEach { o ->
                val color = if (o.peligro) Tf.c.goma else Tf.c.texto
                DropdownMenuItem({ Text(o.texto, style = Tf.t.fuerte, color = color) }, { menu = false; o.accion() }, leadingIcon = { Icon(o.icono, null, Modifier.size(21.dp), tint = color) })
            }
        }
    }
    if (nombrar) DialogoTexto("Renombrar color", c.nombre, "Nombre", "Renombrar", { v -> nombrar = false; alcance.launch { n.colores.renombrar(c, v) } }, { nombrar = false }, nota = "Lo que ya escribiste con él no cambia.")
}

/** Todos los tonos, uno por columna. */
private val TONOS by lazy { android.graphics.Bitmap.createBitmap(IntArray(360) { android.graphics.Color.HSVToColor(floatArrayOf(it.toFloat(), 1f, 1f)) }, 360, 1, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }
private val ARCOIRIS = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/** Tono, viveza y luz en [0,1] salvo el tono, en grados. */
private class Hsv(val h: Float, val s: Float, val v: Float) {
    val color get() = Color.hsv(h, s, v)
    val hex get() = color.let { "%02X%02X%02X".format((it.red * 255 + .5f).toInt(), (it.green * 255 + .5f).toInt(), (it.blue * 255 + .5f).toInt()) }

    companion object {
        fun de(hex: String): Hsv { val a = FloatArray(3); android.graphics.Color.colorToHSV((0xFF000000 or hex.toLong(16)).toInt(), a); return Hsv(a[0], a[1], a[2]) }
    }
}

/** Elegir un color cualquiera, viéndolo escrito en papel. Se puede usar sin más o guardarlo con nombre. */
@Composable
internal fun ElegirColor(inicial: String, onCerrar: () -> Unit, onElegir: (String) -> Unit) {
    val n = LocalNucleo.current
    val alcance = rememberCoroutineScope()
    var c by remember { mutableStateOf(Hsv.de(inicial)) }
    var codigo by remember { mutableStateOf(TextFieldValue(inicial)) }
    var nombre by remember { mutableStateOf(TextFieldValue("")) }
    fun poner(x: Hsv) { c = x; codigo = TextFieldValue(x.hex) }
    Panel("Elegir color", onCerrar) {
        // la muestra espera a que el dedo se detenga: la pinta el motor con el material de verdad
        var quieto by remember { mutableStateOf(c.hex) }
        LaunchedEffect(c.hex) { kotlinx.coroutines.delay(140); quieto = c.hex }
        Box(Modifier.fillMaxWidth().height(74.dp).clip(Pieza).background(Tf.c.papel).border(1.dp, Tf.c.linea, Pieza)) {
            Dibujo(quieto, "Así escribe este color", Modifier.fillMaxSize().padding(6.dp)) { n.imagen("tinta|tinta:#$quieto") { Motor.imagen("muestra_tinta", "tinta:#$quieto", 520, 130) } }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(168.dp).clip(Pieza).testTag("viveza").semantics { contentDescription = "Viveza y luz del color" }.arrastra { x, y -> poner(Hsv(c.h, x, 1f - y)) }) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(c.h, 1f, 1f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val p = Offset(c.s * size.width, (1 - c.v) * size.height)
                drawCircle(c.color, 11.dp.toPx(), p)
                drawCircle(if (c.color.luminance() > 0.5f) Color(0xFF24272D) else Color.White, 11.dp.toPx(), p, style = Stroke(2.5.dp.toPx()))
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(30.dp).clip(CircleShape).testTag("tono").semantics { contentDescription = "Tono" }.arrastra { x, _ -> poner(Hsv(x * 359.9f, if (c.s < 0.04f) 0.7f else c.s, if (c.v < 0.04f) 0.7f else c.v)) }) {
            Canvas(Modifier.fillMaxSize()) {
                drawImage(TONOS, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                val x = (c.h / 360f * size.width).coerceIn(size.height / 2, size.width - size.height / 2)
                drawCircle(Color.White, size.height / 2 - 2.dp.toPx(), Offset(x, size.height / 2)); drawCircle(Color.hsv(c.h, 1f, 1f), size.height / 2 - 5.dp.toPx(), Offset(x, size.height / 2))
            }
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val campo = Modifier.clip(RoundedCornerShape(10.dp)).background(Tf.c.hundido).padding(horizontal = 14.dp, vertical = 13.dp)
            Campo(
                codigo, { v -> codigo = v; Colores.normalizar(v.text)?.let { c = Hsv.de(it) } }, "1D8F6E", campo.width(84.dp).semantics { contentDescription = "Código del color" }, unaLinea = true,
                estilo = Tf.t.cuerpo.copy(fontFamily = FontFamily.Monospace), teclado = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)
            )
            Campo(nombre, { nombre = it }, Colores.nombrar(c.hex), campo.weight(1f).testTag("nombre_color"), unaLinea = true)
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonLinea("Solo usarlo", { onElegir(c.hex); onCerrar() }, Modifier.weight(1f))
            BotonLapiz("Guardar", { val hex = c.hex; alcance.launch { n.colores.guardar(hex, nombre.text); onElegir(hex); onCerrar() } }, Modifier.weight(1f).testTag("guardar_color"))
        }
    }
}

/** Sigue el dedo y entrega su lugar dentro de la pieza, de 0 a 1 en cada sentido. */
private fun Modifier.arrastra(f: (Float, Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        fun dar(p: Offset) = f((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
        val d = awaitFirstDown()
        d.consume()
        dar(d.position)
        drag(d.id) { it.consume(); dar(it.position) }
    }
}

/** Versión de una sola fila, para cambiar el color de algo ya escrito sin tapar la hoja. */
@Composable
internal fun FilaTintas(actual: String, onElegir: (String) -> Unit) {
    val n = LocalNucleo.current
    val tintas by n.tintas.collectAsState()
    val propios by n.colores.todos.collectAsState()
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    val c = Tf.c
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val (grafitos, liquidas) = tintas.partition { it.esGrafito }
        @Composable fun familia(nombre: String) = Text(nombre, style = Tf.t.pie, color = c.tenue, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 6.dp))
        familia("Digital")
        liquidas.filter { it.id in RAPIDAS }.forEach { t -> Punto(Color(t.color), t.nombre, t.id == actual, voz = nombreTinta(t, propios)) { onElegir(t.id) } }
        propios.filter { it.favorito }.forEach { p -> PuntoPropio(n, p, actual == "tinta:#${p.color}") { onElegir("tinta:#${p.color}") } }
        liquidas.filter { it.id !in RAPIDAS }.forEach { t -> Punto(Color(t.color), t.nombre, t.id == actual, voz = nombreTinta(t, propios)) { onElegir(t.id) } }
        propios.filter { !it.favorito }.forEach { p -> PuntoPropio(n, p, actual == "tinta:#${p.color}") { onElegir("tinta:#${p.color}") } }
        PuntoNuevo { eligiendo = true }
        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(40.dp).background(c.linea))
        familia("Real")
        grafitos.forEach { t -> Punto(Color(t.color), if (t.id == "grafito:mecanico") "Mecánico" else t.nombre, t.id == actual, voz = nombreTinta(t, propios)) { onElegir(t.id) } }
    }
    if (eligiendo) ElegirColor(actual.substringAfter("tinta:#", "").ifEmpty { "1D8F6E" }, { eligiendo = false }) { onElegir("tinta:#$it") }
}
