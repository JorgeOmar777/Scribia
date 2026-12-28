package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.Tinta
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Formato
import com.typeflow.app.datos.Margenes
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.ANCHO_LECTURA
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.Dibujo
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.MarcoHoja
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

private const val MUESTRA_TEXTO = "Con esta letra, este lápiz y esta hoja se van a escribir mis próximos trabajos."
private const val MUESTRA_CALCULO = "x = \\frac{-b + \\sqrt{b^{2} - 4ac}}{2a}\nx = \\frac{-3 + 5}{2} = 1"

/** Ajustes de escritura: todo lo que decide cómo se ve un documento nuevo, con una muestra real arriba. */
@Composable
internal fun PantallaEscritura(calculo: Boolean) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val estilo by n.ajustes.estilo.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Barra("Ajustes de escritura", { nav.atras() })
        VistaDelEstilo(estilo, calculo, Modifier.fillMaxWidth().height(176.dp))
        Raya()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Bloque("Tipografía") { ListaTipografias(dentro = true) }
            Bloque("Lápiz y tinta", lleno = true) { SelectorTinta(estilo.tinta, { t -> n.ajustes.cambiarEstilo { it.copy(tinta = t) } }) }
            Bloque("Hoja", lleno = true, accion = "Mis fondos", onAccion = { nav.ir(Pantalla.Fondos) }) { SelectorHoja(estilo.fondo, { f -> n.ajustes.cambiarEstilo { it.copy(fondo = f) } }) }
            Bloque("Tamaño y espacio") { AjustesTamano(estilo) { n.ajustes.elegirEstilo(it) } }
            Bloque("Márgenes") { AjustesMargenes(estilo) { n.ajustes.elegirEstilo(it) } }
            Bloque("Respuesta de los cálculos") { AjustesRespuesta(estilo) { n.ajustes.elegirEstilo(it) } }
            BotonTexto(
                "Volver a los valores iniciales", { n.ajustes.cambiarEstilo { Estilo(tipografia = it.tipografia) } },
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 22.dp)
            )
        }
    }
}

@Composable
private fun Bloque(titulo: String, lleno: Boolean = false, accion: String? = null, onAccion: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().padding(top = 20.dp)) {
        Seccion(titulo, Modifier.padding(start = 20.dp, end = 12.dp, bottom = 6.dp), accion, onAccion)
        Column(if (lleno) Modifier else Modifier.padding(horizontal = 20.dp), content = content)
    }
}

/** Trozo de hoja escrito por el motor con la configuración actual. */
@Composable
internal fun VistaDelEstilo(estilo: Estilo, calculo: Boolean, modifier: Modifier = Modifier, texto: String? = null) {
    val n = LocalNucleo.current
    val fondos by n.fondos.todos.collectAsState()
    val tipografias by n.tipografias.todas.collectAsState()
    val simbolos by n.tipografias.simbolos.collectAsState()
    val subrayado by n.ajustes.subrayado.collectAsState()
    val recuadro by n.ajustes.recuadro.collectAsState()
    BoxWithConstraints(modifier.background(Tf.c.papel)) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.toPx() }.roundToInt().coerceIn(320, 1300)
        val h = with(d) { maxHeight.toPx() * (w / maxWidth.toPx()) }.roundToInt()
        var vista by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
        val firma = tipografias.firstOrNull { it.id == estilo.tipografia.id }?.let { "${it.modificado}${it.respaldo}${it.conectada}" }
        LaunchedEffect(estilo, calculo, w, h, fondos.size, firma, simbolos.modificado, subrayado, recuadro, texto) {
            if (vista != null) delay(180)            // al arrastrar un deslizador solo se pinta la última posición
            runCatching {
                val conf = n.trabajos.configuracion(estilo, File(""), congelar = false).put("semilla", 8)
                Motor.imagen("vista_estilo", if (calculo) Tipo.CALCULO else Tipo.TEXTO, texto ?: if (calculo) MUESTRA_CALCULO else MUESTRA_TEXTO, conf.toString(), w, h)
            }.getOrNull()?.let { vista = it }
        }
        val im = vista
        if (im != null) Image(im.asImageBitmap(), "Muestra de cómo se verá", Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
        else {
            // la primera vez el motor tiene que abrir la tipografía: si se nota la espera, se dice
            val tarda by produceState(false) { delay(400); value = true }
            if (tarda) Cargando(Modifier.align(Alignment.Center))
        }
    }
}

// ---------------------------------------------------------------- lápiz y tinta
/** Grafito y tintas en dos grupos distintos: son materiales, no tonos de un mismo color. */
@Composable
internal fun SelectorTinta(elegida: String, onElegir: (String) -> Unit, borde: Int = 20) {
    val n = LocalNucleo.current
    val tintas by n.tintas.collectAsState()
    val (grafitos, liquidas) = tintas.partition { it.esGrafito }
    Column {
        listOf("Lápiz de grafito" to grafitos, "Tinta" to liquidas).forEachIndexed { i, (nombre, lista) ->
            Subtitulo(nombre, Modifier.padding(start = borde.dp, top = if (i > 0) 14.dp else 0.dp, bottom = 7.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = borde.dp)) {
                items(lista, key = { it.id }) { t -> MuestraTinta(t, t.id == elegida) { onElegir(t.id) } }
            }
        }
    }
}

@Composable
private fun MuestraTinta(t: Tinta, elegida: Boolean, onClick: () -> Unit) {
    val n = LocalNucleo.current
    val c = Tf.c
    Column(
        Modifier.width(112.dp).clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Pieza)
            .selectable(selected = elegida, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Dibujo(t.id, null, Modifier.fillMaxWidth().height(56.dp).background(c.papel).padding(vertical = 4.dp)) { n.imagenGuardada("tinta|${t.id}") { Motor.imagen("muestra_tinta", t.id, 300, 130) } }
        Text(t.nombre, style = Tf.t.etiqueta, color = c.texto, maxLines = 1, modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp))
    }
}

// ---------------------------------------------------------------- hoja
@Composable
internal fun SelectorHoja(elegida: String, onElegir: (String) -> Unit, borde: Int = 20) {
    val n = LocalNucleo.current
    val fondos by n.fondos.todos.collectAsState()
    val estado = rememberLazyListState()
    LaunchedEffect(fondos.isNotEmpty()) { fondos.indexOfFirst { it.id == elegida }.takeIf { it > 1 }?.let { estado.scrollToItem(it - 1) } }
    LazyRow(state = estado, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = borde.dp)) {
        items(fondos, key = { it.id }) { f ->
            Column(Modifier.width(92.dp).selectable(selected = f.id == elegida, role = Role.RadioButton, onClick = { onElegir(f.id) }), horizontalAlignment = Alignment.CenterHorizontally) {
                MarcoHoja(Modifier.width(92.dp).height(119.dp), elegida = f.id == elegida) { MiniaturaFondo(f, Modifier.fillMaxSize()) }
                Text(f.nombre, style = Tf.t.pie, color = if (f.id == elegida) Tf.c.azul else Tf.c.texto, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
internal fun MiniaturaFondo(f: Fondo, modifier: Modifier = Modifier, ancho: Int = 260) {
    val n = LocalNucleo.current
    Dibujo(f.firma to f.creado, f.nombre, modifier, ContentScale.Crop, Alignment.TopCenter) { n.miniaturaFondo(f, ancho) }
}

internal suspend fun Nucleo.miniaturaFondo(f: Fondo, ancho: Int) = imagenGuardada("fondo|${f.firma}|$ancho|${if (f.esFoto) File(f.datos.optString("imagen")).lastModified() else 0}") { Motor.imagen("miniatura_fondo", f.firma, ancho) }

// ---------------------------------------------------------------- medidas
@Composable
internal fun AjustesTamano(e: Estilo, onCambio: (Estilo) -> Unit) {
    fun p(v: Float) = "${(v * 100).roundToInt()} %"
    Deslizador("Tamaño de la letra", e.tamano, 0.75f..1.4f, p(e.tamano), { onCambio(e.copy(tamano = it)) })
    Deslizador("Espacio entre letras", e.espaciado, 0.6f..1.6f, p(e.espaciado), { onCambio(e.copy(espaciado = it)) })
    Deslizador("Espacio entre palabras", e.espaciadoPalabras, 0.6f..2f, p(e.espaciadoPalabras), { onCambio(e.copy(espaciadoPalabras = it)) })
}

@Composable
internal fun AjustesMargenes(e: Estilo, onCambio: (Estilo) -> Unit) {
    val n = LocalNucleo.current
    val fondos by n.fondos.todos.collectAsState()
    val f = fondos.firstOrNull { it.id == e.fondo }
    if (f?.esFoto == true) {
        Mensaje("Esta hoja es una foto: el texto se queda dentro del área que marcaste. Para moverla, modifica el fondo en Mis fondos.")
        return
    }
    val propios by produceState<Margenes?>(null, f?.firma) { value = f?.let { runCatching { margenesDe(it) }.getOrNull() } }
    Grupo { Interruptor("Usar los de la hoja", e.margenes == null, { v -> onCambio(e.copy(margenes = if (v) null else propios ?: Margenes(20f, 14f, 24f, 16f))) }, detalle = "Cada diseño trae los suyos") }
    AnimatedVisibility(e.margenes != null) {
        val m = e.margenes ?: return@AnimatedVisibility
        fun mm(v: Float) = "${v.roundToInt()} mm"
        Column(Modifier.padding(top = 10.dp)) {
            Deslizador("Izquierdo", m.izquierdo, 5f..70f, mm(m.izquierdo), { onCambio(e.copy(margenes = m.copy(izquierdo = it))) })
            Deslizador("Derecho", m.derecho, 5f..70f, mm(m.derecho), { onCambio(e.copy(margenes = m.copy(derecho = it))) })
            Deslizador("Superior", m.superior, 5f..90f, mm(m.superior), { onCambio(e.copy(margenes = m.copy(superior = it))) })
            Deslizador("Inferior", m.inferior, 5f..70f, mm(m.inferior), { onCambio(e.copy(margenes = m.copy(inferior = it))) })
        }
    }
}

/** Márgenes con los que viene una hoja digital, en milímetros. */
internal suspend fun margenesDe(f: Fondo): Margenes {
    val g = Motor.json("geometria_json", f.firma)
    fun v(k: String) = (g.optDouble(k, 100.0) / Trabajos.PX_MM).toFloat()
    return Margenes(v("izq"), v("der"), ((g.optDouble("primera", 230.0) - 50) / Trabajos.PX_MM).toFloat(), v("inf"))
}

// ---------------------------------------------------------------- respuesta
@Composable
internal fun AjustesRespuesta(e: Estilo, onCambio: (Estilo) -> Unit) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val simbolos by n.tipografias.simbolos.collectAsState()
    Segmentos(
        listOf(Formato.NORMAL to "Normal", Formato.SUBRAYADA to "Subrayada", Formato.RECUADRO to "Recuadro"), e.formato, { onCambio(e.copy(formato = it)) }
    )
    AnimatedVisibility(e.formato != Formato.NORMAL) {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmentos(listOf("ultima" to "Solo la última", "cada" to "La de cada ejercicio"), e.aplicar, { onCambio(e.copy(aplicar = it)) })
            BotonLinea("Dibujar mi ${if (e.formato == Formato.SUBRAYADA) "subrayado" else "recuadro"}", { nav.ir(Pantalla.FormatoRespuesta) }, Modifier.fillMaxWidth(), Iconos.Lapiz)
        }
    }
    if (simbolos.total > 0) Grupo(Modifier.padding(top = 12.dp)) {
        Interruptor("Usar mis símbolos matemáticos", e.simbolosPropios, { onCambio(e.copy(simbolosPropios = it)) }, detalle = "${simbolos.conteos.size} símbolos dibujados por ti")
    }
}
