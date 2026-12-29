@file:OptIn(ExperimentalLayoutApi::class)

package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.motor.Motor
import com.typeflow.app.nota.Alineado
import com.typeflow.app.nota.Alinear
import com.typeflow.app.nota.Ayudas
import com.typeflow.app.nota.Capa
import com.typeflow.app.nota.Clase
import com.typeflow.app.nota.Elemento
import com.typeflow.app.nota.Figura
import com.typeflow.app.nota.Foto
import com.typeflow.app.nota.Fuentes
import com.typeflow.app.nota.Guia
import com.typeflow.app.nota.Letrero
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.nota.Linea
import com.typeflow.app.nota.Lineado
import com.typeflow.app.nota.PX_MM
import com.typeflow.app.nota.Papel
import com.typeflow.app.nota.Patron
import com.typeflow.app.nota.Pintor
import com.typeflow.app.nota.Plantilla
import com.typeflow.app.nota.Plantillas
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.Separacion
import com.typeflow.app.nota.SesionNota
import com.typeflow.app.nota.mm
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Ficha
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.MarcoHoja
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private val RAPIDOS = listOf("tinta:negro" to "Negro", "tinta:azul" to "Azul", "tinta:rojo" to "Rojo")
private val MARCADORES = listOf("FFE14D" to "Amarillo", "A8E05F" to "Verde", "FF9EC4" to "Rosa", "8FD3FF" to "Celeste", "FFB65C" to "Naranja", "C9A8FF" to "Lila")

// ---------------------------------------------------------------- barra de abajo
@Composable
internal fun Herramientas(u: Utiles, s: SesionNota, panel: String?, onPanel: (String?) -> Unit, modifier: Modifier) {
    val n = LocalNucleo.current
    Row(modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val m = Modifier.weight(1f)
        fun usar(x: Utiles.Util) { if (x == Utiles.Util.Elegir) Unit else s.elegir(emptySet()); u.usar(x); if (panel == "colores" || panel == "insertar") onPanel(null) }
        val escribe = u.util == Utiles.Util.Digital || u.util == Utiles.Util.Real
        val punta = n.tinta(if (u.util == Utiles.Util.Real) u.real else if (u.util == Utiles.Util.Digital) u.digital else u.punta.takeIf { !it.startsWith("marcador:") } ?: u.digital)
        // el lápiz lleva su color; al tocarlo otra vez se abre todo lo que hay para escribir
        Box(
            m.height(46.dp).clip(RoundedCornerShape(12.dp)).background(if (escribe) Tf.c.azulTinte else Color.Transparent)
                .clickable(role = Role.Button) { if (escribe) onPanel(if (panel == "colores") null else "colores") else usar(if (n.ajustes.utilNota("familia", "digital") == "real") Utiles.Util.Real else Utiles.Util.Digital) }
                .semantics { contentDescription = "Escribir" }, contentAlignment = Alignment.Center
        ) {
            Icon(Iconos.Lapiz, null, Modifier.size(24.dp), tint = if (escribe) Tf.c.azul else Tf.c.texto)
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(width = 16.dp, height = 3.5.dp).clip(CircleShape).background(Color(punta.color)))
        }
        BotonIcono(Iconos.Resaltador, "Resaltar", { usar(Utiles.Util.Resaltador) }, m, activo = u.util == Utiles.Util.Resaltador)
        BotonIcono(Iconos.Goma, "Borrar trazos", { usar(Utiles.Util.Goma) }, m, activo = u.util == Utiles.Util.Goma)
        BotonIcono(Iconos.Lazo, "Elegir y mover", { usar(Utiles.Util.Elegir) }, m, activo = u.util == Utiles.Util.Elegir)
        BotonIcono(Iconos.Letra, "Texto", { usar(Utiles.Util.Texto) }, m, activo = u.util == Utiles.Util.Texto)
        BotonIcono(Iconos.Crear, "Insertar", { onPanel(if (panel == "insertar") null else "insertar") }, m, activo = panel == "insertar" || u.util == Utiles.Util.Figura || u.util == Utiles.Util.Linea)
        BotonIcono(Iconos.Mover, "Mover la hoja", { usar(Utiles.Util.Mano) }, m, activo = u.util == Utiles.Util.Mano)
    }
}

@Composable
private fun Fila52(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(52.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = content)

/** Lo que se cambia seguido de la herramienta en uso, sin tapar la hoja. */
@Composable
internal fun FilaDeUtil(u: Utiles, s: SesionNota) = Fila52 {
    val n = LocalNucleo.current
    when (u.util) {
        Utiles.Util.Digital, Utiles.Util.Real -> {
            Familia("Digital", Iconos.Gota, u.util == Utiles.Util.Digital) { u.usar(Utiles.Util.Digital) }
            Familia("Real", Iconos.Lapiz, u.util == Utiles.Util.Real) { u.usar(Utiles.Util.Real) }
            Corte()
            if (u.util == Utiles.Util.Digital) {
                val propios by n.colores.todos.collectAsState()
                val fijos = RAPIDOS.map { (id, nombre) -> id to nombre }
                val otros = propios.filter { it.favorito }.take(4).map { "tinta:#${it.color}" to it.nombre }
                (fijos + otros + (if ((fijos + otros).none { it.first == u.digital }) listOf(u.digital to nombreTinta(n.tinta(u.digital))) else emptyList())).forEach { (id, nombre) -> Bolita(Color(n.tinta(id).color), nombre, id == u.digital) { u.elegirPunta(id) } }
            } else {
                val tintas by n.tintas.collectAsState()
                tintas.filter { it.esGrafito }.forEach { t -> Grado(if (t.id == "grafito:mecanico") "0.5" else t.nombre, t.nombre, Color(t.color), t.id == u.real) { u.elegirPunta(t.id) } }
            }
            Corte()
            Grosor(u, Color(n.tinta(u.punta).color))
        }
        Utiles.Util.Resaltador -> { MARCADORES.forEach { (c, nombre) -> Bolita(Color(0xFF000000 or c.toLong(16)), nombre, u.marcador == "marcador:#$c") { u.elegirPunta("marcador:#$c") } }; Corte(); Grosor(u, Color(n.tinta(u.marcador).color)) }
        Utiles.Util.Goma -> {
            Familia("Trazo completo", Iconos.Goma, !u.gomaParte) { u.goma(parte = false) }
            Familia("Solo lo que toca", Iconos.GomaParte, u.gomaParte) { u.goma(parte = true) }
            Corte()
            listOf(14f to "chica", 26f to "mediana", 44f to "grande").forEach { (t, nombre) ->
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (u.gomaTamano == t) Tf.c.azulTinte else Color.Transparent).clickable { u.goma(tamano = t) }.semantics { contentDescription = "Goma $nombre" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size((8 + t * 0.4f).dp).border(1.6.dp, if (u.gomaTamano == t) Tf.c.azul else Tf.c.suave, CircleShape))
                }
            }
        }
        Utiles.Util.Elegir -> {
            Familia("Lazo", Iconos.Lazo, !u.recuadro) { u.recuadro = false }
            Familia("Recuadro", Iconos.Marquesina, u.recuadro) { u.recuadro = true }
            Corte()
            BotonTexto("Elegir todo", { s.elegirTodo() })
            val contexto = LocalContext.current; val alcance = rememberCoroutineScope()
            BotonTexto("Pegar", { alcance.launch { val p = s.hoja!!.papel; s.pegar(p.ancho / 2 to p.alto * 0.35f, contexto) } })
        }
        Utiles.Util.Texto -> Text("Toca la hoja donde quieras escribir", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 10.dp))
        Utiles.Util.Figura -> { Clase.entries.forEach { c -> Icono(u.clase == c, NOMBRES.getValue(c), { u.clase = c }) { MuestraFigura(c, it) } }; Corte(); EstiloDeFigura(u) }
        Utiles.Util.Linea -> { Utiles.Raya.entries.forEach { r -> Icono(u.raya == r, r.nombre, { u.raya = r }) { MuestraRaya(r, it) } }; Corte(); EstiloDeFigura(u, conRelleno = false) }
        Utiles.Util.Mano -> Text("Arrastra para recorrer la hoja; con dos dedos la acercas", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

internal val NOMBRES = mapOf(
    Clase.Rectangulo to "Rectángulo", Clase.Redondeado to "Rectángulo redondeado", Clase.Elipse to "Círculo o elipse", Clase.Triangulo to "Triángulo", Clase.Rombo to "Rombo", Clase.Pentagono to "Pentágono",
    Clase.Hexagono to "Hexágono", Clase.Estrella to "Estrella", Clase.Nube to "Nube", Clase.Globo to "Globo de diálogo"
)

@Composable
private fun Corte() = Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(Tf.c.linea))

@Composable
private fun Familia(nombre: String, icono: ImageVector, si: Boolean, onClick: () -> Unit) {
    val c = Tf.c
    val fondo by animateColorAsState(if (si) c.azulTinte else Color.Transparent, tween(140), label = "familia")
    Row(Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(fondo).selectable(si, role = Role.Tab, onClick = onClick).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icono, null, Modifier.size(18.dp), tint = if (si) c.azul else c.suave)
        Text(nombre, style = Tf.t.etiqueta, color = if (si) c.azul else c.suave, modifier = Modifier.padding(start = 6.dp), maxLines = 1)
    }
}

@Composable
internal fun Bolita(color: Color, nombre: String, si: Boolean, onClick: () -> Unit) {
    val t by animateDpAsState(if (si) 27.dp else 22.dp, spring(0.5f, 600f), label = "bolita")
    Box(Modifier.size(42.dp).clip(CircleShape).selectable(si, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = nombre + if (si) ", en uso" else "" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(35.dp).border(2.dp, if (si) Tf.c.azul else Color.Transparent, CircleShape))
        Box(Modifier.size(t).clip(CircleShape).background(color).border(1.dp, Tf.c.linea.copy(alpha = 0.7f), CircleShape))
    }
}

@Composable
private fun Grado(rotulo: String, nombre: String, color: Color, si: Boolean, onClick: () -> Unit) {
    val c = Tf.c
    val alto by animateDpAsState(if (si) 9.dp else 6.dp, spring(0.5f, 600f), label = "grado")
    Column(Modifier.width(42.dp).height(46.dp).clip(RoundedCornerShape(10.dp)).background(if (si) c.azulTinte else Color.Transparent).selectable(si, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = nombre + if (si) ", en uso" else "" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(rotulo, style = Tf.t.etiqueta, color = if (si) c.azul else c.texto)
        Box(Modifier.padding(top = 4.dp).size(width = 24.dp, height = alto).clip(CircleShape).background(color))
    }
}

/** Botón que enseña el grosor tal cual y abre su deslizador. */
@Composable
private fun Grosor(u: Utiles, color: Color) {
    val n = LocalNucleo.current
    var abierto by remember { mutableStateOf(false) }
    val radio = n.tinta(u.punta).radio
    Box {
        Row(Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).clickable { abierto = true }.padding(horizontal = 8.dp).semantics { contentDescription = "Grosor" }, verticalAlignment = Alignment.CenterVertically) {
            // sobre papel, para que un lápiz oscuro también se distinga en el tema oscuro
            Box(Modifier.size(30.dp).clip(CircleShape).background(Tf.c.papel).border(1.dp, Tf.c.linea, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size((radio * 2 * u.grosor * 0.62f).coerceIn(2.5f, 26f).dp).clip(CircleShape).background(color))
            }
            Text("${(radio * 2 * u.grosor / PX_MM * 10).roundToInt() / 10f} mm", style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(start = 7.dp), maxLines = 1)
        }
        DropdownMenu(abierto, { abierto = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.width(270.dp).padding(horizontal = 18.dp, vertical = 10.dp)) {
                Deslizador("Grosor", u.grosor, 0.4f..(if (u.util == Utiles.Util.Resaltador) 3f else 6f), "${(radio * 2 * u.grosor / PX_MM * 10).roundToInt() / 10f} mm", { u.grosor = (it * 20).roundToInt() / 20f })
                Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) { Box(Modifier.width(180.dp).height((radio * 2 * u.grosor * 0.62f).coerceAtLeast(1.5f).dp).clip(CircleShape).background(color)) }
            }
        }
    }
}

@Composable
private fun Icono(si: Boolean, nombre: String, onClick: () -> Unit, dibujo: @Composable (Color) -> Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (si) Tf.c.azulTinte else Color.Transparent).selectable(si, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = nombre }, contentAlignment = Alignment.Center) { dibujo(if (si) Tf.c.azul else Tf.c.texto) }
}
@Composable
private fun MuestraFigura(c: Clase, color: Color) = Canvas(Modifier.size(25.dp)) { drawPath(Pintor.contorno(Figura(0, 0, c, 1.5.dp.toPx(), 1.5.dp.toPx(), size.width - 3.dp.toPx(), size.height - 3.dp.toPx(), color = 0)).asComposePath(), color, style = Stroke(1.7.dp.toPx())) }
@Composable
private fun MuestraRaya(r: Utiles.Raya, color: Color) = Canvas(Modifier.size(25.dp)) {
    val w = size.width; val h = size.height; val g = 1.8.dp.toPx()
    val a = Offset(2.dp.toPx(), h * 0.8f); val b = Offset(w - 2.dp.toPx(), h * 0.2f)
    when (r) { Utiles.Raya.Codo -> { val m = w / 2; drawLine(color, a, Offset(m, a.y), g); drawLine(color, Offset(m, a.y), Offset(m, b.y), g); drawLine(color, Offset(m, b.y), b, g) }
        Utiles.Raya.Curva -> drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(a.x, a.y); cubicTo(w / 2, a.y, w / 2, b.y, b.x, b.y) }, color, style = Stroke(g)); else -> drawLine(color, a, b, g) }
    fun punta(p: Offset, dx: Float, dy: Float) { val k = 6.dp.toPx(); drawLine(color, p, Offset(p.x + dx * k - dy * k * 0.5f, p.y + dy * k + dx * k * 0.5f), g); drawLine(color, p, Offset(p.x + dx * k + dy * k * 0.5f, p.y + dy * k - dx * k * 0.5f), g) }
    if (r != Utiles.Raya.Recta) { if (r == Utiles.Raya.Codo || r == Utiles.Raya.Curva) punta(b, -1f, 0f) else punta(b, -0.8f, 0.55f) }
    if (r == Utiles.Raya.Doble) punta(a, 0.8f, -0.55f)
}

private val COLORES_FIGURA = listOf(0xFF24272D, 0xFF2F63AE, 0xFFC43D4B, 0xFF2E7D57, 0xFFE08A1E, 0xFF7A5BA6, 0xFF8A919C, 0xFFFFFFFF).map { it.toInt() }
private val RELLENOS = listOf(0, 0x332F63AE, 0x33C43D4B, 0x332E7D57, 0x55F7BE22, 0x337A5BA6, 0xFFFFFFFF.toInt(), 0xFFE2ECF9.toInt(), 0xFFFFF1C9.toInt(), 0xFFFBE6E8.toInt(), 0xFFE5F3E6.toInt())

@Composable
private fun EstiloDeFigura(u: Utiles, conRelleno: Boolean = true) {
    ElegirColorSimple("Color", u.color, COLORES_FIGURA) { u.color = it }
    if (conRelleno) ElegirColorSimple("Relleno", u.relleno, RELLENOS) { u.relleno = it }
    ElegirLineado(u.lineado, u.orilla) { l, g -> u.lineado = l; u.orilla = g }
}

/** Un color en un botón; al tocarlo salen los demás. */
@Composable
private fun ElegirColorSimple(nombre: String, actual: Int, colores: List<Int>, onElegir: (Int) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    var libre by remember { mutableStateOf(false) }
    val propios by LocalNucleo.current.colores.todos.collectAsState()
    Box {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { abierto = true }.semantics { contentDescription = nombre }, contentAlignment = Alignment.Center) { Muestra(actual) }
        DropdownMenu(abierto, { abierto = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.width(236.dp).padding(12.dp)) {
                Text(nombre, style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(bottom = 6.dp))
                FlowRow {
                    (colores + (if (nombre == "Relleno") emptyList() else propios.map { (0xFF000000 or it.color.toLong(16)).toInt() })).forEach { x ->
                        Box(Modifier.size(42.dp).clip(CircleShape).clickable { onElegir(x); abierto = false }.border(2.dp, if (x == actual) Tf.c.azul else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) { Muestra(x) }
                    }
                    Box(Modifier.size(42.dp).clip(CircleShape).clickable { abierto = false; libre = true }.semantics { contentDescription = "Otro color" }, contentAlignment = Alignment.Center) { Icon(Iconos.Paleta, null, Modifier.size(23.dp), tint = Tf.c.azul) }
                }
            }
        }
    }
    if (libre) ElegirColor("%06X".format(actual and 0xFFFFFF), { libre = false }) { onElegir((0xFF000000 or it.toLong(16)).toInt()) }
}
@Composable
private fun Muestra(c: Int) = Box(Modifier.size(25.dp).clip(CircleShape).background(Color.White).background(Color(c)).border(1.dp, Tf.c.linea, CircleShape), contentAlignment = Alignment.Center) {
    if (c == 0) Canvas(Modifier.fillMaxSize()) { drawLine(Color(0xFFC43D4B), Offset(size.width * .2f, size.height * .8f), Offset(size.width * .8f, size.height * .2f), 1.8.dp.toPx()) }
}

@Composable
private fun ElegirLineado(actual: Lineado, grosor: Float, onElegir: (Lineado, Float) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).clickable { abierto = true }.semantics { contentDescription = "Tipo de línea y grosor" }, contentAlignment = Alignment.Center) { MuestraLineado(actual, (grosor * 0.6f).coerceIn(1.5f, 9f), Modifier.width(28.dp)) }
        DropdownMenu(abierto, { abierto = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.width(260.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Lineado.entries.forEach { l -> Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(9.dp)).background(if (l == actual) Tf.c.azulTinte else Tf.c.hundido).clickable { onElegir(l, grosor) }.semantics { contentDescription = "Línea ${l.name.lowercase()}" }, contentAlignment = Alignment.Center) { MuestraLineado(l, 2.6f, Modifier.width(48.dp)) } }
                }
                Deslizador("Grosor", grosor, 1.5f..26f, "${(grosor / PX_MM * 10).roundToInt() / 10f} mm", { onElegir(actual, (it * 2).roundToInt() / 2f) }, Modifier.padding(top = 10.dp))
            }
        }
    }
}
@Composable
private fun MuestraLineado(l: Lineado, g: Float, modifier: Modifier) {
    val c = Tf.c.texto
    Canvas(modifier.height(12.dp)) {
        val w = g.dp.toPx()
        drawLine(c, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w, androidx.compose.ui.graphics.StrokeCap.Round, when (l) { Lineado.Continua -> null; Lineado.Rayas -> androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(w * 3f, w * 2.6f)); Lineado.Puntos -> androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0.1f, w * 2.2f)) })
    }
}

// ---------------------------------------------------------------- texto
@Composable
internal fun FilaDeTexto(l: Letrero, onCambio: (Letrero) -> Unit, onListo: () -> Unit) = Fila52 {
    val n = LocalNucleo.current
    val c = Tf.c
    var fuentes by remember { mutableStateOf(false) }
    val propias by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val nombre = Fuentes.NOMBRES.firstOrNull { it.first == l.fuente }?.second ?: n.trabajos.nombreTipografia(com.typeflow.app.datos.RefTipografia.de(l.fuente))
    Text("Listo", style = Tf.t.fuerte, color = c.sobreLapiz, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.lapiz).clickable(onClick = onListo).padding(horizontal = 14.dp, vertical = 9.dp).testTag("texto_listo"))
    Corte()
    Box {
        Row(Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(c.hundido).clickable { fuentes = true }.semantics { contentDescription = "Tipo de letra" }.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(nombre, style = Tf.t.etiqueta, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp)); Icon(Iconos.Abajo, null, Modifier.padding(start = 5.dp).size(13.dp), tint = c.suave)
        }
        DropdownMenu(fuentes, { fuentes = false }, containerColor = c.superficie, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.width(230.dp).padding(vertical = 4.dp)) {
                @Composable fun opcion(id: String, t: String) = Text(t, style = Tf.t.fuerte, color = if (l.fuente == id) c.azul else c.texto, modifier = Modifier.fillMaxWidth().clickable { fuentes = false; onCambio(l.copy(fuente = id)) }.padding(horizontal = 18.dp, vertical = 11.dp))
                Fuentes.NOMBRES.forEach { (id, t) -> opcion(id, t) }
                Subtitulo("Con letra manuscrita", Modifier.padding(start = 18.dp, top = 8.dp, bottom = 2.dp))
                propias.filter { it.total > 0 }.forEach { opcion("propia:${it.id}", it.nombre) }
                incluidas.forEach { opcion("incluida:$it", n.trabajos.nombreTipografia(com.typeflow.app.datos.RefTipografia(false, it))) }
            }
        }
    }
    BotonIcono(Iconos.LetraMenos, "Letra más chica", { onCambio(l.copy(tamano = max(18f, l.tamano / 1.12f))) })
    BotonIcono(Iconos.LetraMas, "Letra más grande", { onCambio(l.copy(tamano = (l.tamano * 1.12f).coerceAtMost(260f))) })
    if (l.manuscrito) {
        val util = l.util.ifEmpty { "grafito:HB" }
        ElegirPunta(util) { onCambio(l.copy(util = it)) }
        Familia("Matemáticas", Iconos.Calculo, l.calculo) { onCambio(l.copy(calculo = !l.calculo)) }
    } else {
        BotonIcono(Iconos.Negrita, "Negrita", { onCambio(l.copy(negrita = !l.negrita)) }, activo = l.negrita)
        BotonIcono(Iconos.Cursiva, "Cursiva", { onCambio(l.copy(cursiva = !l.cursiva)) }, activo = l.cursiva)
        val sig = Alineado.entries[(l.alineado.ordinal + 1) % 3]
        BotonIcono(when (l.alineado) { Alineado.Izquierda -> Iconos.AlinearIzquierda; Alineado.Centro -> Iconos.AlinearCentro; Alineado.Derecha -> Iconos.AlinearDerecha }, "Alineación", { onCambio(l.copy(alineado = sig)) })
        ElegirColorSimple("Color del texto", l.color, COLORES_FIGURA) { onCambio(l.copy(color = it)) }
    }
    ElegirColorSimple("Fondo del texto", l.fondo, RELLENOS) { onCambio(l.copy(fondo = it)) }
}

/** Con qué lápiz o tinta sale un texto manuscrito. */
@Composable
private fun ElegirPunta(actual: String, onElegir: (String) -> Unit) {
    val n = LocalNucleo.current
    var abierto by remember { mutableStateOf(false) }
    val tintas by n.tintas.collectAsState()
    val propios by n.colores.todos.collectAsState()
    Box {
        Row(Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).clickable { abierto = true }.semantics { contentDescription = "Con qué se escribe" }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Muestra(n.tinta(actual).color); Text(nombreTinta(n.tinta(actual)), style = Tf.t.etiqueta, color = Tf.c.texto, modifier = Modifier.padding(start = 7.dp), maxLines = 1)
        }
        DropdownMenu(abierto, { abierto = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.width(262.dp).padding(12.dp)) {
                Text("Digital", style = Tf.t.etiqueta, color = Tf.c.suave)
                FlowRow { (tintas.filter { !it.esGrafito }.map { it.id } + propios.map { "tinta:#${it.color}" }).forEach { id -> Bolita(Color(n.tinta(id).color), nombreTinta(n.tinta(id), propios), id == actual) { onElegir(id); abierto = false } } }
                Text("Real", style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(top = 8.dp))
                FlowRow { tintas.filter { it.esGrafito }.forEach { t -> Grado(if (t.id == "grafito:mecanico") "0.5" else t.nombre, t.nombre, Color(t.color), t.id == actual) { onElegir(t.id); abierto = false } } }
            }
        }
    }
}

// ---------------------------------------------------------------- lo elegido
@Composable
internal fun FilaDeEleccion(s: SesionNota, u: Utiles, onTexto: (Letrero) -> Unit, onConvertir: () -> Unit) = Fila52 {
    val l = s.elegidos
    val uno = l.singleOrNull()
    val alcance = rememberCoroutineScope()
    var alinear by remember { mutableStateOf(false) }
    var capas by remember { mutableStateOf(false) }
    BotonIcono(Iconos.Cerrar, "Dejar de elegir", { s.elegir(emptySet()) })
    if (uno is Letrero) BotonIcono(Iconos.Editar, "Editar el texto", { onTexto(uno) })
    if (l.isNotEmpty() && l.all { it is Rasgo }) BotonTexto("Convertir a texto", onConvertir)
    BotonIcono(Iconos.Copiar, "Copiar", { s.copiar() })
    BotonIcono(Iconos.Cortar, "Cortar", { s.cortar() })
    BotonIcono(Iconos.Duplicar, "Duplicar", { s.duplicar() })
    BotonIcono(Iconos.Eliminar, "Eliminar", { s.eliminarElegidos() }, tinte = Tf.c.goma)
    Corte()
    val rasgos = l.filterIsInstance<Rasgo>()
    if (rasgos.isNotEmpty()) ElegirPunta(rasgos.map { it.util }.distinct().singleOrNull()?.takeIf { !it.startsWith("marcador:") } ?: "tinta:negro") { p -> s.editar { e -> if (e is Rasgo && !e.util.startsWith("marcador:")) e.copy(util = p) else e } }
    val figuras = l.filter { it is Figura || it is Linea }
    if (figuras.isNotEmpty()) {
        val color = (figuras.first() as? Figura)?.color ?: (figuras.first() as Linea).color
        ElegirColorSimple("Color", color, COLORES_FIGURA) { x -> s.editar { e -> when (e) { is Figura -> e.copy(color = x); is Linea -> e.copy(color = x); else -> e } } }
        l.filterIsInstance<Figura>().firstOrNull()?.let { f -> ElegirColorSimple("Relleno", f.relleno, RELLENOS) { x -> s.editar { e -> if (e is Figura) e.copy(relleno = x) else e } } }
        val a = figuras.first()
        ElegirLineado((a as? Figura)?.lineado ?: (a as Linea).lineado, (a as? Figura)?.grosor ?: (a as Linea).grosor) { t, g -> s.editar("lineado") { e -> when (e) { is Figura -> e.copy(lineado = t, grosor = g); is Linea -> e.copy(lineado = t, grosor = g); else -> e } } }
    }
    if (uno is Letrero && !uno.manuscrito) ElegirColorSimple("Color del texto", uno.color, COLORES_FIGURA) { x -> s.editar { e -> if (e is Letrero) e.copy(color = x) else e } }
    BotonIcono(Iconos.Girar, "Girar 90 grados", { s.girar(90f) })
    BotonIcono(Iconos.AlFrente, "Traer al frente", { s.alFrente() })
    BotonIcono(Iconos.AlFondo, "Enviar al fondo", { s.alFondo() })
    if (l.size > 1) {
        val juntos = l.map { it.grupo }.distinct().singleOrNull()?.let { it != 0L } ?: false
        BotonTexto(if (juntos) "Desagrupar" else "Agrupar", { if (juntos) s.desagrupar() else s.agrupar() })
        Box {
            BotonIcono(Iconos.Alinear, "Alinear y repartir", { alinear = true })
            DropdownMenu(alinear, { alinear = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(12.dp)) {
                Alinear.entries.forEach { a -> Text(a.nombre, style = Tf.t.fuerte, color = Tf.c.texto, modifier = Modifier.fillMaxWidth().clickable { alinear = false; s.alinear(a) }.padding(horizontal = 18.dp, vertical = 11.dp)) }
                // hacia dónde están acomodados se decide al abrir: al juntarlos podría parecer lo contrario
                val columna = remember { Separacion.enColumna(l) }
                Separacion.de(l, columna)?.let { aire ->
                    val hay = (aire / PX_MM).roundToInt()
                    Raya(Modifier.padding(vertical = 4.dp))
                    Column(Modifier.width(246.dp).padding(horizontal = 18.dp, vertical = 6.dp)) {
                        Deslizador("Separación", (aire / PX_MM).coerceIn(0f, 60f), 0f..60f, if (hay < 0) "encimados" else "$hay mm", { s.separar(mm(it.roundToInt().toFloat()), columna) })
                    }
                }
            }
        }
    }
    val hoja = s.hoja
    if (hoja != null && hoja.capas.size > 1) Box {
        BotonIcono(Iconos.Capas, "Pasar a otra capa", { capas = true })
        DropdownMenu(capas, { capas = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(12.dp)) {
            hoja.capas.reversed().forEach { x -> Text(x.nombre, style = Tf.t.fuerte, color = Tf.c.texto, modifier = Modifier.fillMaxWidth().clickable { capas = false; s.llevarACapa(x.id) }.padding(horizontal = 18.dp, vertical = 11.dp)) }
        }
    }
}

// ---------------------------------------------------------------- paneles
@Composable
internal fun ColumnScope.ContenidoDelPanel(panel: String?, s: SesionNota, u: Utiles, ayudas: Ayudas, onAyudas: (Ayudas) -> Unit, lienzo: LienzoNota?, onPanel: (String?) -> Unit, elegirFoto: () -> Unit, onCamara: () -> Unit) {
    // al cerrarse, sigue mostrando lo que tenía mientras se va
    var ultimo by remember { mutableStateOf(panel) }
    if (panel != null) ultimo = panel
    val titulo = when (ultimo) { "papel" -> "Papel"; "hojas" -> "Hojas"; "capas" -> "Capas"; "guias" -> "Guías y ajustes"; "insertar" -> "Insertar"; "plantillas" -> "Plantillas"; "colores" -> "Con qué se escribe"; else -> "Audio" }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(titulo, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.weight(1f))
        BotonIcono(Iconos.Cerrar, "Cerrar", { onPanel(null) }, tinte = Tf.c.suave)
    }
    val m = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 16.dp)
    when (ultimo) {
        "papel" -> Column(m) { PanelPapel(s) }
        "hojas" -> PanelHojas(s, Modifier.weight(1f, fill = false))
        "capas" -> Column(m) { PanelCapas(s) }
        "guias" -> Column(m) { PanelGuias(s, ayudas, onAyudas, lienzo) }
        "insertar" -> Column(m) { PanelInsertar(s, u, lienzo, onPanel, elegirFoto, onCamara) }
        "plantillas" -> Column(m) { PanelPlantillas(s) { onPanel(null) } }
        "colores" -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { SelectorTinta(u.punta, { u.elegirPunta(it) }, borde = 18) }
        "audio" -> PanelAudioDeNota(s, lienzo, Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun PanelInsertar(s: SesionNota, u: Utiles, lienzo: LienzoNota?, onPanel: (String?) -> Unit, elegirFoto: () -> Unit, onCamara: () -> Unit) {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    @Composable fun pieza(icono: ImageVector, nombre: String, f: () -> Unit) = Column(
        Modifier.width(96.dp).clip(Pieza).clickable(onClick = f).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally
    ) { Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Tf.c.superficie).border(1.dp, Tf.c.linea, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(icono, null, Modifier.size(25.dp), tint = Tf.c.texto) }; Text(nombre, style = Tf.t.etiqueta, color = Tf.c.texto, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 7.dp)) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        pieza(Iconos.Galeria, "Imagen") { onPanel(null); elegirFoto() }
        pieza(Iconos.Camara, "Tomar foto") { onPanel(null); onCamara() }
        pieza(Iconos.Figuras, "Figura") { onPanel(null); s.elegir(emptySet()); u.usar(Utiles.Util.Figura) }
        pieza(Iconos.Flecha, "Línea o flecha") { onPanel(null); s.elegir(emptySet()); u.raya = Utiles.Raya.Flecha; u.usar(Utiles.Util.Linea) }
        pieza(Iconos.Conector, "Conector") { onPanel(null); s.elegir(emptySet()); u.raya = Utiles.Raya.Codo; u.usar(Utiles.Util.Linea) }
        pieza(Iconos.Letra, "Texto") { onPanel(null); s.elegir(emptySet()); u.usar(Utiles.Util.Texto) }
        pieza(Iconos.Plantilla, "Plantilla") { onPanel("plantillas") }
        pieza(Iconos.Microfono, "Grabación") { onPanel("audio") }
        pieza(Iconos.Copiar, "Pegar") { onPanel(null); alcance.launch { s.pegar(lienzo?.centroVisible() ?: (850f to 900f), contexto) }; u.usar(Utiles.Util.Elegir) }
    }
}

@Composable
private fun PanelPapel(s: SesionNota) {
    val h = s.hoja ?: return
    val p = h.papel
    val n = LocalNucleo.current
    val alcance = rememberCoroutineScope()
    var todas by rememberSaveable { mutableStateOf(true) }
    fun poner(x: Papel, g: Any? = null) = s.papel(x, todas, g)
    val color = Papel.COLORES.firstOrNull { it.second == p.color }
    if ((s.nota?.hojas?.size ?: 1) > 1) Segmentos(listOf("si" to "Todas las hojas", "no" to "Solo esta"), if (todas) "si" else "no", { todas = it == "si" }, Modifier.padding(bottom = 14.dp))
    Subtitulo("Rayado", Modifier.padding(bottom = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Patron.entries.forEach { x ->
            val si = x == p.patron && p.imagen.isEmpty()
            Column(Modifier.width(72.dp).selectable(si, role = Role.RadioButton) { poner(p.copy(patron = x, imagen = "", margen = if (x == Patron.Blanco) false else p.margen)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                MarcoHoja(Modifier.width(72.dp).height(90.dp), si) { HojaChica(p.copy(patron = x, imagen = ""), Modifier.fillMaxSize()) }
                Text(x.nombre, style = Tf.t.pie, color = if (si) Tf.c.azul else Tf.c.texto, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    Subtitulo("Color", Modifier.padding(top = 16.dp, bottom = 2.dp))
    Row(Modifier.horizontalScroll(rememberScrollState())) { Papel.COLORES.forEach { (nombre, c, r) -> Bolita(Color(c), nombre, c == p.color) { poner(p.copy(color = c, tinta = r)) } } }
    if (p.patron != Patron.Blanco && p.imagen.isEmpty()) Deslizador(if (p.patron == Patron.Rayas || p.patron == Patron.Caligrafia || p.patron == Patron.Pentagrama) "Separación entre líneas" else "Tamaño del cuadro", p.paso / PX_MM, 4f..16f, "${(p.paso / PX_MM * 2).roundToInt() / 2f} mm", { poner(p.copy(paso = mm((it * 2).roundToInt() / 2f)), "paso") }, Modifier.padding(top = 14.dp))
    Subtitulo("Tamaño", Modifier.padding(top = 12.dp, bottom = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Papel.TAMANOS.forEach { (nombre, w, a) ->
            val corto = minOf(p.ancho, p.alto) / PX_MM; val largo = maxOf(p.ancho, p.alto) / PX_MM
            Ficha(nombre, kotlin.math.abs(corto - w) < 1.5f && kotlin.math.abs(largo - a) < 1.5f, { val x = p.copy(ancho = mm(w), alto = mm(a), imagen = ""); poner(if (p.apaisado) x.girado() else x) })
        }
    }
    Segmentos(listOf("v" to "Vertical", "h" to "Horizontal"), if (p.apaisado) "h" else "v", { if ((it == "h") != p.apaisado) poner(p.girado()) }, Modifier.padding(top = 12.dp))
    if (p.imagen.isEmpty()) {
        Grupo(Modifier.padding(top = 14.dp)) { Interruptor("Raya del margen", p.margen, { poner(p.copy(margen = it)) }) }
        fun ml(v: Float) = "${(v / PX_MM).roundToInt()} mm"
        Subtitulo("Márgenes", Modifier.padding(top = 14.dp, bottom = 2.dp))
        Deslizador("Izquierdo", p.izquierdo / PX_MM, 0f..70f, ml(p.izquierdo), { poner(p.copy(izquierdo = mm(it)), "izq") })
        Deslizador("Derecho", p.derecho / PX_MM, 0f..70f, ml(p.derecho), { poner(p.copy(derecho = mm(it)), "der") })
        Deslizador("Superior", p.superior / PX_MM, 0f..90f, ml(p.superior), { poner(p.copy(superior = mm(it)), "sup") })
        Deslizador("Inferior", p.inferior / PX_MM, 0f..70f, ml(p.inferior), { poner(p.copy(inferior = mm(it)), "inf") })
    }
    // las hojas que la persona ya diseñó o fotografió
    val fondos by n.fondos.todos.collectAsState()
    Subtitulo("De «Mis fondos»", Modifier.padding(top = 14.dp, bottom = 6.dp))
    var poniendo by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        fondos.forEach { f ->
            Column(Modifier.width(72.dp).clickable(enabled = !poniendo) {
                poniendo = true
                alcance.launch {
                    runCatching {
                        val t = java.io.File(s.carpeta.raiz, "fondo_nuevo.jpg")
                        Motor.usar { it.callAttr("papel_imagen", f.firma, t.absolutePath) }
                        val archivo = s.fondoDeFoto(t); t.delete()
                        val (w, a) = checkNotNull(Pintor.Datos.de(java.io.File(s.carpeta.imagenes, archivo))).visible
                        poner(p.copy(ancho = w.toFloat(), alto = a.toFloat(), imagen = archivo, margen = false, patron = Patron.Blanco))
                    }
                    poniendo = false
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                MarcoHoja(Modifier.width(72.dp).height(90.dp)) { MiniaturaFondo(f, Modifier.fillMaxSize()) }
                Text(f.nombre, style = Tf.t.pie, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    if (color == null) Spacer(Modifier.height(1.dp))
}

/** Un papel pintado de verdad, en chico: lo mismo que se verá en la hoja. */
@Composable
internal fun HojaChica(p: Papel, modifier: Modifier) {
    val n = LocalNucleo.current
    val b by produceState<android.graphics.Bitmap?>(null, p) {
        value = withContext(Dispatchers.Default) { val k = 200 / p.ancho; android.graphics.Bitmap.createBitmap(200, 250, android.graphics.Bitmap.Config.ARGB_8888).also { n.pintor(java.io.File("")).pintar(it, com.typeflow.app.nota.Hoja("", p), k * 1.6f) } }
    }
    b?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopStart) }
}

@Composable
private fun PanelHojas(s: SesionNota, modifier: Modifier) {
    val x = s.nota ?: return
    val estado = rememberLazyListState()
    var quitar by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(s.indice) { estado.animateScrollToItem((s.indice - 1).coerceAtLeast(0)) }
    Column(modifier) {
        LazyRow(state = estado, contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            itemsIndexed(x.hojas, key = { _, h -> h.id }) { i, h ->
                Column(Modifier.animateItem().width(118.dp)) {
                    val b by produceState<android.graphics.Bitmap?>(null, h) { if (value != null) kotlinx.coroutines.delay(500); value = withContext(Dispatchers.Default) { runCatching { s.miniatura(h, 300) }.getOrNull() } }
                    MarcoHoja(Modifier.fillMaxWidth().aspectRatio((h.papel.ancho / h.papel.alto).coerceIn(0.6f, 1.5f)).clickable { s.irA(i) }, i == s.indice) { b?.let { Image(it.asImageBitmap(), "Hoja ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", style = Tf.t.etiqueta, color = if (i == s.indice) Tf.c.azul else Tf.c.suave, modifier = Modifier.weight(1f).padding(start = 4.dp))
                        Menu(
                            listOf(
                                OpcionMenu("Duplicar", Iconos.Duplicar) { s.duplicarHoja(i) },
                                OpcionMenu("Mover antes", Iconos.Atras) { s.moverHoja(i, i - 1) },
                                OpcionMenu("Mover después", Iconos.Adelante) { s.moverHoja(i, i + 1) },
                                OpcionMenu(if (x.hojas.size > 1) "Quitar" else "Vaciar", Iconos.Eliminar, peligro = true) { quitar = i }
                            ), descripcion = "Opciones de la hoja ${i + 1}"
                        )
                    }
                }
            }
            item(key = "nueva") {
                Box(Modifier.width(118.dp).aspectRatio(0.77f).clip(RoundedCornerShape(5.dp)).border(1.5.dp, Tf.c.linea, RoundedCornerShape(5.dp)).clickable { s.irA(x.hojas.lastIndex); s.agregarHoja() }.semantics { contentDescription = "Agregar hoja al final" }, contentAlignment = Alignment.Center) { Icon(Iconos.Crear, null, Modifier.size(30.dp), tint = Tf.c.suave) }
            }
        }
    }
    quitar?.let { i -> DialogoConfirmar(if (x.hojas.size > 1) "¿Quitar la hoja ${i + 1}?" else "¿Vaciar la hoja?", "Se quita todo lo que tiene. Puedes deshacerlo mientras la nota siga abierta.", if (x.hojas.size > 1) "Quitar" else "Vaciar", { quitar = null; s.quitarHoja(i) }, { quitar = null }) }
}

@Composable
private fun PanelCapas(s: SesionNota) {
    val h = s.hoja ?: return
    val c = Tf.c
    var nueva by remember { mutableStateOf(false) }
    var renombrar by remember { mutableStateOf<Capa?>(null) }
    var quitar by remember { mutableStateOf<Capa?>(null) }
    // arriba en la lista es arriba en la hoja
    h.capas.reversed().forEach { x ->
        val aqui = x.id == s.capaActiva
        val cuantos = h.elementos.count { it.capa == x.id }
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(Pieza).background(if (aqui) c.azulTinte else c.superficie).border(1.dp, if (aqui) c.azul else c.linea, Pieza).clickable { s.usarCapa(x.id) }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(x.nombre, style = Tf.t.fuerte, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (cuantos == 1) "1 elemento" else "$cuantos elementos") + if (aqui) ", aquí se escribe" else "", style = Tf.t.pie, color = c.suave)
            }
            BotonIcono(if (x.visible) Iconos.Ver else Iconos.NoVer, if (x.visible) "Ocultar ${x.nombre}" else "Mostrar ${x.nombre}", { s.cambiarCapa(x.copy(visible = !x.visible)) }, tinte = if (x.visible) c.texto else c.tenue)
            BotonIcono(if (x.bloqueada) Iconos.Candado else Iconos.CandadoAbierto, if (x.bloqueada) "Desbloquear ${x.nombre}" else "Bloquear ${x.nombre}", { s.cambiarCapa(x.copy(bloqueada = !x.bloqueada)) }, tinte = if (x.bloqueada) c.azul else c.tenue)
            Menu(
                listOfNotNull(
                    OpcionMenu("Elegir lo que tiene", Iconos.Lazo) { s.elegirCapa(x.id) }, OpcionMenu("Subir", Iconos.Arriba) { s.moverCapa(x.id, true) }, OpcionMenu("Bajar", Iconos.Abajo) { s.moverCapa(x.id, false) },
                    OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = x }, if (h.capas.size > 1) OpcionMenu("Quitar", Iconos.Eliminar, peligro = true) { if (cuantos == 0) s.quitarCapa(x.id) else quitar = x } else null
                ), descripcion = "Opciones de ${x.nombre}"
            )
        }
    }
    BotonLinea("Agregar capa", { nueva = true }, Modifier.fillMaxWidth().padding(top = 10.dp), Iconos.Crear)
    if (nueva) DialogoTexto("Nueva capa", listOf("Imágenes", "Dibujos", "Anotaciones", "Fondo").firstOrNull { t -> h.capas.none { it.nombre == t } } ?: "Capa ${h.capas.size + 1}", "Nombre", "Agregar", { nueva = false; s.agregarCapa(it.trim()) }, { nueva = false })
    renombrar?.let { x -> DialogoTexto("Renombrar capa", x.nombre, "Nombre", "Renombrar", { v -> renombrar = null; s.cambiarCapa(x.copy(nombre = v.trim())) }, { renombrar = null }) }
    quitar?.let { x -> DialogoConfirmar("¿Quitar la capa «${x.nombre}»?", "Se quita con todo lo que tiene. Puedes deshacerlo mientras la nota siga abierta.", "Quitar", { quitar = null; s.quitarCapa(x.id) }, { quitar = null }) }
}

@Composable
private fun PanelGuias(s: SesionNota, a: Ayudas, onCambio: (Ayudas) -> Unit, lienzo: LienzoNota?) {
    val h = s.hoja ?: return
    Grupo { Interruptor("Figuras inteligentes", a.formas, { onCambio(a.copy(formas = it)) }, detalle = "Al dibujar un círculo, un rectángulo o una flecha, ofrece cambiarlo por uno regular") }
    Grupo(Modifier.padding(top = 12.dp)) {
        Interruptor("Regla", a.regla, { onCambio(a.copy(regla = it)) }, detalle = "Muévela con un dedo, gírala con dos y traza apoyándote en su orilla")
        Raya()
        Interruptor("Medidas en las orillas", a.medidas, { onCambio(a.copy(medidas = it)) }, detalle = "En centímetros")
    }
    Subtitulo("Cuadrícula de apoyo", Modifier.padding(top = 16.dp, bottom = 6.dp))
    Grupo {
        Interruptor("Mostrar", a.cuadricula, { onCambio(a.copy(cuadricula = it)) }, detalle = "Solo se ve aquí; no sale al exportar")
        Raya()
        Interruptor("Ajustar los objetos a ella", a.ajustarCuadricula, { onCambio(a.copy(ajustarCuadricula = it)) })
    }
    Deslizador("Separación", a.paso / PX_MM, 2f..25f, "${(a.paso / PX_MM).roundToInt()} mm", { onCambio(a.copy(paso = mm(it.roundToInt().toFloat()))) }, Modifier.padding(top = 10.dp))
    Subtitulo("Guías", Modifier.padding(top = 10.dp, bottom = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BotonLinea("Horizontal", { val (_, y) = lienzo?.centroVisible() ?: (0f to h.papel.alto / 2); s.agregarGuia(Guia(false, y)); onCambio(a.copy(verGuias = true)) }, Modifier.weight(1f), Iconos.Crear)
        BotonLinea("Vertical", { val (x, _) = lienzo?.centroVisible() ?: (h.papel.ancho / 2 to 0f); s.agregarGuia(Guia(true, x)); onCambio(a.copy(verGuias = true)) }, Modifier.weight(1f), Iconos.Crear)
    }
    Text("Con «Elegir y mover» se arrastran; fuera de la hoja se quitan.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(vertical = 8.dp))
    Grupo {
        Interruptor("Mostrar las guías", a.verGuias, { onCambio(a.copy(verGuias = it)) }, detalle = when (h.guias.size) { 0 -> "Esta hoja no tiene"; 1 -> "Esta hoja tiene 1"; else -> "Esta hoja tiene ${h.guias.size}" })
        Raya()
        Interruptor("Ajustar los objetos a las guías", a.ajustarGuias, { onCambio(a.copy(ajustarGuias = it)) })
        Raya()
        Interruptor("Alinear con otros objetos", a.alinear, { onCambio(a.copy(alinear = it)) }, detalle = "Enseña una línea cuando quedan a la par")
    }
    if (h.guias.isNotEmpty()) BotonTexto("Quitar todas las guías", { s.quitarGuias() }, peligro = true)
}

@Composable
private fun PanelPlantillas(s: SesionNota, onLista: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    var guardar by remember { mutableStateOf(false) }
    var renombrar by remember { mutableStateOf<Plantilla?>(null) }
    var quitar by remember { mutableStateOf<Plantilla?>(null) }
    val propias by n.plantillas.todas.collectAsState()
    val h = s.hoja ?: return
    if (!h.vacia) Mensaje("La plantilla se agrega en una hoja nueva: lo que tienes en esta no cambia.", Modifier.padding(bottom = 12.dp))
    @Composable fun tarjeta(p: Plantilla, propia: Boolean) = Column(Modifier.width(104.dp).clip(RoundedCornerShape(5.dp)).clickable { alcance.launch { p.aplicar(s, n); onLista() } }) {
        MarcoHoja(Modifier.fillMaxWidth().height(134.dp)) { MiniaturaPlantilla(p) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.nombre, style = Tf.t.pie, color = Tf.c.texto, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp))
            if (propia) Menu(listOf(OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = p }, OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { quitar = p }), descripcion = "Opciones de ${p.nombre}")
        }
    }
    if (propias.isNotEmpty()) {
        Subtitulo("Mis plantillas", Modifier.padding(bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { propias.forEach { tarjeta(it, true) } }
        Subtitulo("Incluidas", Modifier.padding(top = 14.dp, bottom = 8.dp))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Plantillas.INCLUIDAS.forEach { tarjeta(it, false) } }
    BotonLinea("Guardar esta hoja como plantilla", { guardar = true }, Modifier.fillMaxWidth().padding(top = 16.dp), Iconos.Plantilla)
    if (guardar) DialogoTexto("Guardar como plantilla", "", "Nombre", "Guardar", { v -> guardar = false; alcance.launch { n.plantillas.guardar(v.trim(), h, s.carpeta.imagenes); avisar.con("Plantilla guardada", Iconos.Plantilla) } }, { guardar = false }, nota = "Se guarda el papel y todo lo que tiene la hoja.")
    renombrar?.let { p -> DialogoTexto("Renombrar plantilla", p.nombre, "Nombre", "Renombrar", { v -> renombrar = null; alcance.launch { n.plantillas.renombrar(p, v.trim()) } }, { renombrar = null }) }
    quitar?.let { p -> DialogoConfirmar("¿Eliminar «${p.nombre}»?", "Las notas que hiciste con ella no cambian.", "Eliminar", { quitar = null; alcance.launch { n.plantillas.eliminar(p) } }, { quitar = null }) }
}

@Composable
internal fun MiniaturaPlantilla(p: Plantilla) {
    val n = LocalNucleo.current
    val b by produceState<android.graphics.Bitmap?>(null, p) {
        value = n.imagen("plantilla|${p.id}|${p.modificada}") { n.tintaLista(); withContext(Dispatchers.Default) { val h = p.hoja(); val k = 320 / h.papel.ancho; android.graphics.Bitmap.createBitmap(320, (h.papel.alto * k).toInt(), android.graphics.Bitmap.Config.ARGB_8888).also { n.pintor(p.imagenes ?: java.io.File("")).pintar(it, h, k) } } }
    }
    b?.let { Image(it.asImageBitmap(), p.nombre, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
}
