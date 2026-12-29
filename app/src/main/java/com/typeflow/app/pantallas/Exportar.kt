package com.typeflow.app.pantallas

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Original
import com.typeflow.app.datos.Salida
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.nota.Papel
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Algo que cubre la pantalla sin salir de ella: al cerrarlo, lo de abajo sigue como estaba, con su historial y todo. */
@Composable
internal fun Encima(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = slideInVertically(tween(230)) { it / 5 } + fadeIn(tween(170)), exit = slideOutVertically(tween(180)) { it / 6 } + fadeOut(tween(130))) {
        Box(Modifier.fillMaxSize().background(Tf.c.fondo).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }) { content() }
    }
}

/** Una opción entre varias, del ancho de su texto. */
@Composable
internal fun <T> Opciones(opciones: List<Pair<T, String>>, elegida: T, onElegir: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        opciones.forEach { (v, nombre) ->
            val si = v == elegida
            Text(
                nombre, style = Tf.t.etiqueta, color = if (si) Tf.c.azul else Tf.c.texto, maxLines = 1,
                modifier = Modifier.clip(Pieza).background(if (si) Tf.c.azulTinte else Tf.c.superficie).border(1.dp, if (si) Tf.c.azul else Tf.c.linea, Pieza).clickable(role = Role.RadioButton) { onElegir(v) }.semantics { selected = si }.padding(horizontal = 14.dp, vertical = 11.dp)
            )
        }
    }
}

/** Exportar con la página a la vista: lo que se ve arriba es lo que sale, porque lo pinta la misma función. */
@Composable
internal fun PantallaExportar(t: Trabajo, pagina: Int, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var o by remember(t.id) { mutableStateOf<Original?>(null) }
    var falla by remember { mutableStateOf<String?>(null) }
    var s by remember { mutableStateOf(Salida()) }
    var p by remember { mutableIntStateOf(pagina) }
    var vista by remember { mutableStateOf<Bitmap?>(null) }
    var proporcion by remember { mutableFloatStateOf(0.77f) }
    var avance by remember { mutableStateOf<String?>(null) }
    var mas by remember { mutableStateOf(false) }
    BackHandler { if (avance == null) onCerrar() }
    LaunchedEffect(t.id) { runCatching { n.exportar.abrir(t) }.onSuccess { o = it; p = pagina.coerceIn(0, it.cuantas - 1) }.onFailure { falla = mensajeDe(it, "No se pudo abrir.") } }
    LaunchedEffect(o, p, s.copy(paginas = emptySet(), calidad = 0, puntos = 0)) {
        val x = o ?: return@LaunchedEffect
        if (s.formato == Salida.Formato.Texto || s.formato == Salida.Formato.Word) return@LaunchedEffect
        delay(40)
        runCatching { n.exportar.pagina(x, p, s, 76f) }.onSuccess { b -> vista = b; proporcion = b.width / b.height.toFloat() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; falla = mensajeDe(it, "No se pudo preparar la vista previa.") }
    }
    var texto by remember { mutableStateOf("") }
    LaunchedEffect(o, p) { o?.let { x -> texto = runCatching { x.texto(p) }.getOrDefault("") } }
    val soloTexto = s.formato == Salida.Formato.Texto || s.formato == Salida.Formato.Word

    fun hacer(mal: String, f: suspend (Original) -> String?) {
        val x = o ?: return
        avance = "Preparando"
        n.alcance.launch {
            runCatching { f(x) }.onSuccess { m -> avance = null; if (m != null) { onCerrar(); avisar(m) } }.onFailure { android.util.Log.e("TypeflowExportar", mal, it); avance = null; falla = mensajeDe(it, mal) }
        }
    }
    fun paso(i: Int, de: Int) { avance = if (de > 1) "Página ${i + 1} de $de" else "Preparando" }

    @Composable fun previa(m: Modifier) = BoxWithConstraints(m.background(Tf.c.hundido).testTag("vista_exportar"), contentAlignment = Alignment.Center) {
        val x = o
        if (x == null) { if (falla == null) Cargando(Modifier, "Abriendo"); return@BoxWithConstraints }
        val alto = maxHeight - 28.dp; val ancho = maxWidth - 40.dp
        val w = minOf(ancho, alto * proporcion)
        if (soloTexto) Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp).fillMaxSize().shadow(2.dp).background(Color.White).verticalScroll(rememberScrollState()).padding(18.dp)) {
            Text(texto.ifBlank { "Esta página no tiene texto." }, style = Tf.t.cuerpo, color = if (texto.isBlank()) Color(0xFF8A9099) else Color(0xFF23272E))
        } else vista?.let { b ->
            Box(Modifier.width(w).aspectRatio(proporcion).shadow(3.dp)) {
                // sobre cuadritos se ve qué queda transparente
                if (s.fondo == Salida.Fondo.Transparente && s.formato != Salida.Formato.Pdf && s.formato != Salida.Formato.Jpg) Canvas(Modifier.fillMaxSize()) { drawRect(Color.White); val c = 8.dp.toPx(); for (i in 0..(size.width / c).toInt()) for (j in 0..(size.height / c).toInt()) if ((i + j) % 2 == 0) drawRect(Color(0xFFE4E7EB), androidx.compose.ui.geometry.Offset(i * c, j * c), androidx.compose.ui.geometry.Size(c, c)) } else Box(Modifier.fillMaxSize().background(Color.White))
                Image(b.asImageBitmap(), "Así va a quedar la página ${p + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
        }
        if (x.cuantas > 1) Row(Modifier.align(Alignment.BottomCenter).padding(8.dp).clip(Pieza).background(Tf.c.superficie.copy(alpha = 0.92f)), verticalAlignment = Alignment.CenterVertically) {
            BotonIcono(Iconos.Atras, "Página anterior", { p-- }, Modifier.height(40.dp), habilitado = p > 0)
            Text("${p + 1} de ${x.cuantas}", style = Tf.t.nota, color = Tf.c.texto)
            BotonIcono(Iconos.Adelante, "Página siguiente", { p++ }, Modifier.height(40.dp), habilitado = p < x.cuantas - 1)
        }
    }

    @Composable fun ajustes(m: Modifier) = Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
        falla?.let { Mensaje(it, Modifier.padding(bottom = 12.dp), error = true) { falla = null } }
        Opciones(Salida.Formato.entries.map { it to it.nombre }, s.formato, { f -> s = s.copy(formato = f) }, Modifier.testTag("formatos"))
        Text(
            when (s.formato) {
                Salida.Formato.Pdf -> "Para imprimir o entregar. Se puede buscar y copiar lo que dice."
                Salida.Formato.Png -> "Imagen sin pérdida, también con fondo transparente."
                Salida.Formato.Jpg -> "Imagen ligera, para mandar por mensaje."
                Salida.Formato.Svg -> "Dibujo vectorial: se edita en Inkscape, Illustrator o Figma. El lápiz va sin su grano."
                Salida.Formato.Word -> "Solo el texto, para seguir editándolo en Word o Documentos."
                Salida.Formato.Texto -> "Solo el texto, sin formato."
            }, style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 10.dp, bottom = 14.dp)
        )
        val x = o
        if (x != null && x.cuantas > 1) {
            Subtitulo("Páginas", Modifier.padding(bottom = 6.dp))
            val cual = if (s.paginas.isEmpty()) "todas" else if (s.paginas == setOf(p)) "esta" else "algunas"
            Segmentos(listOf("todas" to "Todas", "esta" to "Solo esta", "algunas" to "Elegir"), cual, { v -> s = s.copy(paginas = when (v) { "todas" -> emptySet(); "esta" -> setOf(p); else -> setOf(p, if (p + 1 < x.cuantas) p + 1 else p - 1) }) })
            AnimatedVisibility(cual == "algunas", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(x.cuantas) { i ->
                        val si = i in s.paginas
                        Text("${i + 1}", style = Tf.t.etiqueta, color = if (si) Tf.c.azul else Tf.c.suave, modifier = Modifier.clip(Pieza).background(if (si) Tf.c.azulTinte else Tf.c.superficie).border(1.dp, if (si) Tf.c.azul else Tf.c.linea, Pieza).clickable { val q = if (si) s.paginas - i else s.paginas + i; if (q.isNotEmpty()) s = s.copy(paginas = q) }.padding(horizontal = 15.dp, vertical = 10.dp))
                    }
                }
            }
        }
        if (!soloTexto) {
            Subtitulo("Fondo", Modifier.padding(top = 14.dp, bottom = 6.dp))
            val fondos = Salida.Fondo.entries.filter { it != Salida.Fondo.Transparente || s.formato == Salida.Formato.Png || s.formato == Salida.Formato.Svg }
            Opciones(fondos.map { it to it.nombre }, if (s.fondo in fondos) s.fondo else Salida.Fondo.Blanco, { s = s.copy(fondo = it) })
        }
        BotonTexto(if (mas) "Menos opciones" else "Más opciones", { mas = !mas }, Modifier.padding(top = 6.dp))
        AnimatedVisibility(mas, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                if (s.formato != Salida.Formato.Texto) {
                    Subtitulo("Tamaño de la página", Modifier.padding(top = 4.dp, bottom = 6.dp))
                    Opciones(listOf("" to "Como está") + Papel.TAMANOS.map { it.first to it.first }, s.tamano, { s = s.copy(tamano = it) })
                    Subtitulo("Orientación", Modifier.padding(top = 14.dp, bottom = 6.dp))
                    Segmentos(listOf("" to "Como está", "v" to "Vertical", "h" to "Horizontal"), s.orientacion, { s = s.copy(orientacion = it) })
                    Deslizador("Orilla", s.margen, 0f..30f, if (s.margen < 0.5f) "Sin orilla" else "${s.margen.roundToInt()} mm", { s = s.copy(margen = it.roundToInt().toFloat()) }, Modifier.padding(top = 14.dp))
                }
                if (s.formato in listOf(Salida.Formato.Pdf, Salida.Formato.Png, Salida.Formato.Jpg)) {
                    Subtitulo("Resolución", Modifier.padding(top = 8.dp, bottom = 6.dp))
                    Opciones(listOf(120 to "Pantalla, 120", 200 to "Normal, 200", 300 to "Impresión, 300", 400 to "Máxima, 400"), s.puntos, { s = s.copy(puntos = it) })
                    Text("Puntos por pulgada. Se pinta de nuevo a esa resolución: no se estira.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 6.dp))
                }
                if (s.formato == Salida.Formato.Pdf || s.formato == Salida.Formato.Jpg) Deslizador("Calidad", s.calidad.toFloat(), 60f..100f, "${s.calidad} %", { s = s.copy(calidad = it.roundToInt()) }, Modifier.padding(top = 14.dp))
                if (!soloTexto && x != null && x.tiene.size > 1) {
                    Subtitulo("Qué se incluye", Modifier.padding(top = 12.dp, bottom = 6.dp))
                    Grupo {
                        Salida.Que.entries.filter { it in x.tiene }.forEachIndexed { i, q ->
                            if (i > 0) Raya()
                            Interruptor(q.nombre, q !in s.sin, { si -> s = s.copy(sin = if (si) s.sin - q else s.sin + q) }, detalle = if (q == Salida.Que.Audios) "Solo el dibujo de la marca: en una página no puede sonar" else null)
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Barra("Exportar", onCerrar, t.titulo)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 720.dp) Row(Modifier.fillMaxSize()) { previa(Modifier.weight(1f).fillMaxHeight()); ajustes(Modifier.width(380.dp).fillMaxHeight()) }
            else Column(Modifier.fillMaxSize()) { previa(Modifier.fillMaxWidth().weight(0.95f)); ajustes(Modifier.fillMaxWidth().weight(1f)) }
        }
        Pie {
            val listo = o != null && avance == null && !(soloTexto && texto.isBlank() && o?.cuantas == 1)
            BotonLinea("Compartir", {
                hacer("No se pudo compartir.") { x ->
                    val i = n.exportar.compartir(x, s, ::paso)
                    try { contexto.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null } catch (e: ActivityNotFoundException) { "No hay ninguna app para compartir." }
                }
            }, Modifier.weight(1f), Iconos.Compartir, habilitado = listo)
            BotonLapiz(avance ?: "Guardar ${s.formato.nombre}", { hacer("No se pudo guardar.") { x -> n.exportar.guardar(x, s, avance = ::paso) } }, Modifier.weight(1.3f).testTag("guardar_archivo"), Iconos.Descargar, habilitado = listo, ocupado = avance != null)
        }
    }
}
