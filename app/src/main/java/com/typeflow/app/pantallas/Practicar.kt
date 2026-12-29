package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.lienzo.HojaPractica
import com.typeflow.app.lienzo.LienzoTinta
import com.typeflow.app.lienzo.Muestra
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.lienzo.cajaDe
import com.typeflow.app.lienzo.esMuestraValida
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.ConMargenes
import com.typeflow.app.ui.Desplazable
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.entrada
import com.typeflow.app.ui.margenInferior
import java.util.UUID
import kotlinx.coroutines.launch
import org.json.JSONArray

// ---------------------------------------------------------------- elegir qué practicar
@Composable
internal fun PantallaPracticarLetras() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val perfiles by n.tipografias.todas.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Barra("Practicar letras", { nav.atras() })
        if (perfiles.isEmpty()) {
            Vacio(
                "Primero crea una tipografía", "Vas a dibujar cada letra varias veces y la app escribirá con esas formas. Puedes parar cuando quieras: lo que lleves se guarda solo.",
                icono = Iconos.Practicar, accion = "Crear tipografía", onAccion = { nav.ir(Pantalla.NuevaTipografia) }
            )
            return@Column
        }
        Desplazable(abajo = margenInferior(), espacio = 12.dp) {
            perfiles.sortedByDescending { it.modificado }.forEach { p -> TarjetaPractica(p) }
            BotonLinea("Crear otra tipografía", { nav.ir(Pantalla.NuevaTipografia) }, Modifier.fillMaxWidth().padding(top = 6.dp), Iconos.TipografiaNueva)
        }
    }
}

@Composable
private fun TarjetaPractica(p: Perfil) {
    val nav = LocalNavegador.current
    val (hechas, total) = Practica.avance(p)
    Column(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).clickable { nav.ir(Pantalla.Perfil, p.id) }.padding(16.dp)) {
        Text(p.nombre, style = Tf.t.seccion, color = Tf.c.texto)
        Text((if (p.esCursiva) "Cursiva" else "Molde") + ", $hechas de $total muestras", style = Tf.t.nota, color = Tf.c.suave)
        Progreso(hechas / total.toFloat(), Modifier.padding(vertical = 13.dp))
        val sigue = Practica.siguiente(p)
        if (sigue != null) BotonLapiz(if (hechas == 0) "Empezar" else "Continuar con «${Practica.rotulo(sigue)}»", { nav.ir(Pantalla.Captura, p.id, sigue.clave) }, Modifier.fillMaxWidth())
        else BotonLinea("Ver mis letras", { nav.ir(Pantalla.Perfil, p.id) }, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun PantallaPracticarMate() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val p by n.tipografias.simbolos.collectAsState()
    val (hechas, total) = Practica.avance(p)
    var vaciar by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Barra("Practicar matemáticas", { nav.atras() }) {
            if (p.total > 0) Menu(listOf(OpcionMenu("Borrar mis símbolos", Iconos.Eliminar, peligro = true) { vaciar = true }))
        }
        RejillaPractica(p, Modifier.weight(1f)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    Text("Tus símbolos sustituyen a los de la app en todos tus cálculos. Los que no practiques salen con una forma de respaldo.", style = Tf.t.cuerpo, color = Tf.c.suave)
                    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Progreso(hechas / total.toFloat(), Modifier.weight(1f))
                        Text("$hechas de $total", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(start = 12.dp))
                    }
                    Practica.siguiente(p)?.let { s ->
                        BotonLapiz(if (hechas == 0) "Empezar" else "Continuar con «${Practica.rotulo(s)}»", { nav.ir(Pantalla.Captura, Tipografias.SIMBOLOS, s.clave) }, Modifier.fillMaxWidth().padding(top = 14.dp))
                    }
                    Grupo(Modifier.padding(top = 14.dp)) {
                        Fila("Formato de la respuesta", { nav.ir(Pantalla.FormatoRespuesta) }, icono = Iconos.Recuadro, detalle = "Dibuja cómo subrayas o encierras el resultado")
                    }
                }
            }
        }
    }
    if (vaciar) {
        val alcance = rememberCoroutineScope()
        DialogoConfirmar(
            "¿Borrar tus símbolos?", "Se eliminan las ${p.total} muestras de símbolos. Los documentos que ya hiciste no cambian.", "Borrar todo",
            { vaciar = false; alcance.launch { n.tipografias.eliminar(Tipografias.SIMBOLOS) } }, { vaciar = false }
        )
    }
}

/** Casillas con cada signo: con tu trazo si ya lo dibujaste, con el modelo tenue si no. */
@Composable
internal fun RejillaPractica(p: Perfil, modifier: Modifier = Modifier, filtro: Avance? = null, completar: Boolean = false, encabezado: LazyGridScope.() -> Unit) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val portadas by produceState(emptyMap<String, Muestra>(), p.id, p.modificado) { value = n.tipografias.portadas(p.id) }
    val molde by produceState(emptyMap<String, List<Trazo>>()) { value = runCatching { n.guias(Perfil.MOLDE) }.getOrDefault(emptyMap()) }
    val propio by produceState(emptyMap<String, List<Trazo>>(), p.estilo) { value = if (p.estilo == Perfil.MOLDE) emptyMap() else runCatching { n.guias(p.estilo) }.getOrDefault(emptyMap()) }
    ConMargenes(modifier.fillMaxWidth(), ancho = 920.dp) { margenes -> LazyVerticalGrid(
        GridCells.Adaptive(64.dp), Modifier.fillMaxSize(), contentPadding = margenes,
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        encabezado()
        Practica.grupos(p).forEach { entero ->
            val g = if (filtro == null) entero else entero.copy(ejercicios = entero.ejercicios.filter { it.obligatorio && Practica.estado(p, it) == filtro }, detalle = null)
            if (g.ejercicios.isEmpty()) return@forEach
            item(key = "g_" + g.id, span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 14.dp)) {
                    val listos = entero.ejercicios.count { Practica.completo(p, it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.nombre, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.weight(1f))
                        Text("$listos de ${entero.ejercicios.size}", style = Tf.t.nota, color = Tf.c.suave)
                    }
                    g.detalle?.let { Text(it, style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
            items(g.ejercicios, key = { g.id + it.clave }, span = { GridItemSpan(if (!it.esTexto || it.signo.length <= 2) 1 else if (it.signo.length <= 9) minOf(2, maxLineSpan) else minOf(4, maxLineSpan)) }) { e ->
                Casilla(p, e, portadas[e.clave]?.trazos, if (e.guia == p.estilo) propio[e.signo] ?: molde[e.signo] else molde[e.signo]) { nav.ir(Pantalla.Captura, p.id, e.clave + if (completar) COMPLETAR else "") }
            }
        }
    } }
}

@Composable
private fun Casilla(p: Perfil, e: Ejercicio, mia: List<Trazo>?, modelo: List<Trazo>?, onClick: () -> Unit) {
    val c = Tf.c
    val hechas = minOf(p.conteos[e.clave] ?: 0, e.muestras)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(c.superficie).border(1.dp, if (hechas >= e.muestras) c.texto.copy(alpha = 0.35f) else c.linea, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick).semantics { contentDescription = "${Practica.rotulo(e)}, ${e.nombre}, $hechas de ${e.muestras} muestras" }.padding(horizontal = 5.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
            if (mia != null) DibujoTrazos(mia, Modifier.fillMaxSize(), c.texto)
            else if (e.esTexto) Text(e.signo, style = Tf.t.etiqueta, color = c.tenue, textAlign = TextAlign.Center)
            else if (modelo != null) DibujoTrazos(modelo, Modifier.fillMaxSize(), c.tenue.copy(alpha = 0.55f))
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (e.muestras > 5) 1.dp else 3.dp)) {
            repeat(e.muestras) { i -> Box(Modifier.size(width = if (e.muestras > 5) 4.dp else 7.dp, height = 3.dp).clip(RoundedCornerShape(2.dp)).background(if (i < hechas) c.lapiz else c.linea)) }
        }
    }
}

/** Trazos en unidades de guía, a la misma escala para todas las letras: así se ve si una quedó chica. */
@Composable
internal fun DibujoTrazos(trazos: List<Trazo>, modifier: Modifier, color: Color, grosor: Float = 0.12f) {
    val caja = remember(trazos) { cajaDe(trazos) }
    Canvas(modifier) {
        val b = caja ?: return@Canvas
        val alto = HojaPractica.ASC + HojaPractica.DESC + 0.3f
        val k = minOf(size.height / alto, size.width / (b.ancho + 0.3f))
        val x0 = (size.width - b.ancho * k) / 2 - b.x0 * k
        val base = (size.height - alto * k) / 2 + (HojaPractica.ASC + 0.15f) * k
        pintarTrazos(trazos, x0, base, k, color, grosor * k)
    }
}

internal fun DrawScope.pintarTrazos(trazos: List<Trazo>, x0: Float, base: Float, k: Float, color: Color, grosor: Float) {
    val p = Path()
    for (t in trazos) {
        if (t.n == 0) continue
        if (t.largo * k < 1.5f) {
            drawCircle(color, grosor * 0.75f, Offset(t.x(0) * k + x0, t.y(0) * k + base))
            continue
        }
        p.moveTo(t.x(0) * k + x0, t.y(0) * k + base)
        for (i in 1 until t.n) p.lineTo(t.x(i) * k + x0, t.y(i) * k + base)
    }
    drawPath(p, color, style = Stroke(grosor, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

// ---------------------------------------------------------------- captura
/** Qué tan cerca se ve la hoja de dibujo y hacia dónde está corrida. Cambia el espacio para escribir, nunca la forma de la letra. */
internal data class Espacio(val k: Float = 1f, val dx: Float = 0f, val dy: Float = 0f) {
    fun acercar(x: Float, y: Float, f: Float, w: Float, h: Float): Espacio {
        val n = (k * f).coerceIn(MIN, MAX); val r = n / k
        // el punto bajo los dedos se queda en su lugar
        return Espacio(n, (x - w / 2) * (1 - r) + dx * r, (y - h / 2) * (1 - r) + dy * r).dentro(w, h)
    }
    fun mover(x: Float, y: Float, w: Float, h: Float) = copy(dx = dx + x, dy = dy + y).dentro(w, h)
    private fun dentro(w: Float, h: Float) = copy(dx = dx.coerceIn(-w * 0.5f * k, w * 0.5f * k), dy = dy.coerceIn(-h * 0.5f * k, h * 0.5f * k))

    companion object {
        const val MIN = 0.4f; const val MAX = 3f
        val Guardar = androidx.compose.runtime.saveable.listSaver<Espacio, Float>({ listOf(it.k, it.dx, it.dy) }, { Espacio(it[0], it[1], it[2]) })
    }
}

private val SaverTrazos = Saver<List<Trazo>, String>(
    save = { l -> JSONArray().also { a -> l.forEach { a.put(it.aJson()) } }.toString() },
    restore = { s -> JSONArray(s).let { a -> (0 until a.length()).map { Trazo.deJson(a.getJSONArray(it)) } } }
)

private class Guia(val partes: List<Pair<List<Trazo>, Float>>, val referencia: List<Trazo>)

/** El modelo que se ve detrás. Con [referencia] es la letra de esa tipografía, si ya la tiene; si no, el modelo de siempre. */
private suspend fun Nucleo.guiaDe(e: Ejercicio, referencia: String = "", indice: Int = 0): Guia = if (e.esTexto) {
    Guia(e.signo.split(" ").map { guiaPalabra(it) }, emptyList())
} else {
    val suyas = if (referencia.startsWith(Tipografias.PROPIA)) tipografias.muestras(referencia.removePrefix(Tipografias.PROPIA), e.clave) else emptyList()
    val suya = suyas.getOrNull(indice % maxOf(1, suyas.size))?.trazos?.let { l -> cajaDe(l)?.let { c -> l.map { t -> t.transformar { x, y -> x - c.x0 to y } } } }
    val g = guias(if (suya == null && referencia.startsWith(Tipografias.MODELO)) (referencia.removePrefix(Tipografias.MODELO).takeIf { e.guia != Perfil.MATE && guias(it).containsKey(e.signo) } ?: e.guia) else e.guia)
    val t = suya ?: g[e.signo].orEmpty().ifEmpty { guias(Perfil.MOLDE)[e.signo].orEmpty() }
    val ref = g["ref:" + e.signo].orEmpty()
    val ancho = cajaDe(t + ref)?.x1 ?: 1f
    Guia(listOf(t to ancho), ref)
}

/** Lo más que mide una «a» en la hoja de práctica: más grande ya no se dibuja con la soltura de escribir. */
internal val ALTO_PRACTICA = 120.dp

private val PUNTOS = setOf(".", ",", ":", ";", "·", "…", "′", "'", "´", "\"")

/** Al final de la clave: se vino a completar una tipografía, no a practicar. */
internal const val COMPLETAR = "|completar"

/**
 * Dibujar las muestras de un signo, una tras otra. Cada OK guarda y pasa a la siguiente. Al [completar] una tipografía solo se
 * piden las que faltan, y se puede elegir de qué letra sale la guía.
 */
@Composable
internal fun PantallaCaptura(id: String, dato: String) {
    val completar = dato.endsWith(COMPLETAR)
    val claveInicial = dato.removeSuffix(COMPLETAR)
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val vibrar = LocalHapticFeedback.current
    val todas by n.tipografias.todas.collectAsState()
    val simbolos by n.tipografias.simbolos.collectAsState()
    val perfil = if (id == Tipografias.SIMBOLOS) simbolos else todas.firstOrNull { it.id == id }
    if (perfil == null) {
        Column { Barra("Practicar", { nav.atras() }); Vacio("Esta tipografía ya no existe", "Puede que la hayas eliminado.") }
        return
    }
    var clave by rememberSaveable { mutableStateOf(claveInicial.ifEmpty { Practica.siguiente(perfil)?.clave ?: Practica.grupos(perfil)[0].ejercicios[0].clave }) }
    val e = Practica.ejercicio(perfil, clave) ?: Practica.grupos(perfil)[0].ejercicios[0]
    var muestras by remember(clave) { mutableStateOf<List<Muestra>?>(null) }
    var indice by rememberSaveable(clave) { mutableIntStateOf(-1) }
    var trazos by rememberSaveable(clave, stateSaver = SaverTrazos) { mutableStateOf(emptyList<Trazo>()) }
    var lapiz by rememberSaveable { mutableStateOf(false) }
    var conGuia by rememberSaveable { mutableStateOf(n.ajustes.practicarGuia) }
    var guardando by remember { mutableStateOf(false) }
    var terminado by remember { mutableStateOf(false) }
    var elegirGuia by remember { mutableStateOf(false) }
    val referencia = if (completar) n.tipografias.referencia(perfil) else ""
    val guia by produceState<Guia?>(null, clave, referencia, if (referencia.startsWith(Tipografias.PROPIA)) indice else 0) { value = runCatching { n.guiaDe(e, referencia, indice.coerceAtLeast(0)) }.getOrNull() }
    var espacio by rememberSaveable(stateSaver = Espacio.Guardar) { mutableStateOf(Espacio()) }

    fun elegir(i: Int, lista: List<Muestra>) {
        indice = i
        trazos = lista.getOrNull(i)?.trazos.orEmpty()
    }
    LaunchedEffect(clave) {
        val l = n.tipografias.muestras(id, clave)
        muestras = l
        if (indice < 0) elegir(if (l.size >= e.muestras) 0 else l.size, l)
    }

    fun aceptar() {
        val lista = muestras ?: return
        if (guardando || indice < 0) return
        if (!esMuestraValida(trazos, e.signo in PUNTOS)) { avisar("Dibuja primero ${if (e.esTexto) "«${e.signo}»" else "el signo"} sobre la guía."); return }
        guardando = true
        alcance.launch {
            try {
                val i = minOf(indice, lista.size)
                val corrige = i < lista.size
                val m = Muestra(
                    if (corrige) lista[i].id else UUID.randomUUID().toString().take(8), trazos, e.posiciones[i], if (e.esTexto) e.signo else "", lapiz, System.currentTimeMillis()
                )
                n.tipografias.guardar(id, clave, i, m)
                vibrar.performHapticFeedback(HapticFeedbackType.LongPress)
                val nueva = n.tipografias.muestras(id, clave)
                muestras = nueva
                if (corrige) avisar("Muestra ${i + 1} corregida")
                else if (nueva.size < e.muestras) elegir(nueva.size, nueva)
                else {
                    val p = n.tipografias.buscar(id) ?: perfil
                    val sigue = Practica.siguiente(p, clave)
                    if (sigue == null) { terminado = true; elegir(0, nueva) } else clave = sigue.clave
                }
            } catch (x: java.io.IOException) {
                avisar("No se pudo guardar la muestra. Revisa que el teléfono tenga espacio libre.")
            } finally { guardando = false }
        }
    }

    val (hechas, total) = Practica.avance(perfil)
    val titulo = if (e.esTexto) "«${e.signo}»" else if (e.clave.startsWith("lower_") || e.clave.startsWith("upper_")) "Letra ${e.signo}" else e.nombre.replaceFirstChar { it.uppercase() }
    val detalle = if (e.clave.startsWith("lower_") || e.clave.startsWith("upper_")) e.nombre.replaceFirstChar { it.uppercase() } else perfil.nombre

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Barra(titulo, { nav.atras() }, detalle) {
            BotonIcono(Iconos.Ver, if (conGuia) "Ocultar guía" else "Mostrar guía", { conGuia = !conGuia; n.ajustes.practicarGuia = conGuia }, activo = conGuia)
            Menu(
                listOf(
                    OpcionMenu(if (id == Tipografias.SIMBOLOS) "Ver todos los símbolos" else "Ver todas las letras", Iconos.Tipografia) {
                        if (id == Tipografias.SIMBOLOS) nav.reemplazar(Pantalla.PracticarMate) else nav.reemplazar(Pantalla.Perfil, id)
                    },
                    OpcionMenu("Borrar esta muestra", Iconos.Eliminar, peligro = true) {
                        val l = muestras.orEmpty()
                        if (indice in l.indices) alcance.launch {
                            n.tipografias.quitar(id, clave, indice)
                            val nueva = n.tipografias.muestras(id, clave)
                            muestras = nueva
                            elegir(minOf(indice, nueva.size), nueva)
                        } else trazos = emptyList()
                    }
                )
            )
        }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Progreso(if (total > 0) hechas / total.toFloat() else 0f, Modifier.weight(1f))
            Text("$hechas de $total", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(start = 12.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val acostado = maxHeight < 440.dp && maxWidth > maxHeight
            val hoja: @Composable (Modifier) -> Unit = { m ->
                HojaDeCaptura(e, guia, conGuia, trazos, m, espacio, { espacio = it }, onLapiz = { lapiz = true }) { trazos = trazos + it }
            }
            val controles: @Composable ColumnScope.() -> Unit = {
                Casilleros(e, muestras.orEmpty(), indice) { i -> elegir(i, muestras.orEmpty()) }
                val ya = indice in muestras.orEmpty().indices
                if (completar && !e.esTexto) Row(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(Tf.c.superficie).border(1.dp, Tf.c.linea, RoundedCornerShape(10.dp))
                        .clickable { elegirGuia = true }.padding(horizontal = 12.dp, vertical = 9.dp).testTag("completar_con"), verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Completar con", style = Tf.t.nota, color = Tf.c.suave)
                    Text(n.tipografias.nombreDe(referencia), style = Tf.t.etiqueta, color = Tf.c.texto, modifier = Modifier.padding(horizontal = 7.dp))
                    androidx.compose.material3.Icon(Iconos.Abajo, null, Modifier.size(14.dp), tint = Tf.c.suave)
                }
                Text(
                    listOfNotNull("Muestra ${indice.coerceAtLeast(0) + 1} de ${e.muestras}", e.posiciones.getOrNull(indice)?.let { Practica.lugar(it) }, if (ya) "ya guardada" else null).joinToString(", "),
                    style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center
                )
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotonIcono(Iconos.Atras, "Signo anterior", { Practica.vecino(perfil, clave, -1)?.let { clave = it.clave } }, habilitado = Practica.vecino(perfil, clave, -1) != null)
                    BotonIcono(Iconos.Adelante, "Signo siguiente", { Practica.vecino(perfil, clave, 1)?.let { clave = it.clave } }, habilitado = Practica.vecino(perfil, clave, 1) != null)
                    Spacer(Modifier.weight(1f))
                    BotonIcono(Iconos.Deshacer, "Quitar el último trazo", { trazos = trazos.dropLast(1) }, habilitado = trazos.isNotEmpty())
                    BotonIcono(Iconos.Goma, "Borrar lo dibujado", { trazos = emptyList() }, habilitado = trazos.isNotEmpty())
                    BotonLapiz(if (ya) "Guardar" else "OK", { aceptar() }, Modifier.padding(start = 8.dp).width(118.dp).testTag("ok"), habilitado = trazos.isNotEmpty() && !guardando)
                }
            }
            if (acostado) Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                hoja(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(330.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, content = controles)
            } else Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)) {
                hoja(Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp))
                // en una tableta las flechas y el OK quedan juntos, no en orillas opuestas
                Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth(), content = controles)
            }
        }
    }
    if (elegirGuia) PanelCompletarCon(perfil) { elegirGuia = false }
    if (terminado) DialogoTerminado(perfil, { terminado = false }) {
        terminado = false
        if (id == Tipografias.SIMBOLOS) nav.reemplazar(Pantalla.PracticarMate) else nav.reemplazar(Pantalla.Perfil, id)
    }
}

@Composable
private fun DialogoTerminado(p: Perfil, onCerrar: () -> Unit, onVer: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        modifier = Modifier.entrada(), onDismissRequest = onCerrar, containerColor = Tf.c.superficie, shape = RoundedCornerShape(18.dp),
        title = { Text("Completaste todas las muestras", style = Tf.t.titulo, color = Tf.c.texto) },
        text = { Text(if (p.estilo == Perfil.MATE) "Tus cálculos nuevos ya salen con tus símbolos." else "«${p.nombre}» ya puede escribir por ti. Pruébala o corrige la letra que quieras.", style = Tf.t.cuerpo, color = Tf.c.suave) },
        confirmButton = { BotonTexto("Ver resultado", onVer) }, dismissButton = { BotonTexto("Seguir aquí", onCerrar) }
    )
}

/** Las muestras del signo en su orden. Tocar una la trae a la hoja para repetirla o corregirla. */
@Composable
private fun Casilleros(e: Ejercicio, lista: List<Muestra>, indice: Int, onElegir: (Int) -> Unit) {
    val c = Tf.c
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        repeat(e.muestras) { i ->
            val aqui = i == indice
            val disponible = i <= lista.size
            Box(
                Modifier.size(width = if (e.esTexto) 104.dp else 56.dp, height = 56.dp).clip(RoundedCornerShape(9.dp)).background(if (i < lista.size) c.papel else c.hundido)
                    .border(if (aqui) 2.dp else 1.dp, if (aqui) c.azul else c.linea, RoundedCornerShape(9.dp)).clickable(enabled = disponible) { onElegir(i) }
                    .semantics { contentDescription = "Muestra ${i + 1}" + if (i < lista.size) ", guardada" else ", vacía" }.padding(5.dp),
                contentAlignment = Alignment.Center
            ) {
                if (i < lista.size) DibujoTrazos(lista[i].trazos, Modifier.fillMaxSize(), Color(0xFF33363C))
                else Text("${i + 1}", style = Tf.t.etiqueta, color = if (aqui) c.azul else c.tenue)
            }
        }
    }
}

/** Por dónde se empieza cada trazo y, cuando hay varios, en qué orden. */
private fun DrawScope.marcarInicios(ts: List<Trazo>, medidor: TextMeasurer, cifra: TextStyle, visible: Float, punto: (Trazo, Int) -> Offset) {
    val azul = Color(0xFF2F63AE)
    if (ts.size < 2) {
        ts.forEach { t -> if (t.n > 2) drawCircle(azul.copy(alpha = 0.6f * visible), 6.dp.toPx(), punto(t, 0)) }
        return
    }
    val puestos = mutableListOf<Offset>()
    ts.forEachIndexed { k, t ->
        if (t.n == 0) return@forEachIndexed
        // si dos trazos salen del mismo lugar, el segundo número se corre sobre su propio trazo
        val c = (0 until t.n).map { punto(t, it) }.firstOrNull { p -> puestos.all { (it - p).getDistance() > 17.dp.toPx() } } ?: punto(t, 0)
        puestos += c
        drawCircle(azul.copy(alpha = 0.8f * visible), 8.dp.toPx(), c)
        val m = medidor.measure("${k + 1}", cifra)
        drawText(m, topLeft = c - Offset(m.size.width / 2f, m.size.height / 2f), alpha = visible)
    }
}

/** La hoja: pauta de cuatro líneas, el modelo tenue detrás y, encima, el lienzo donde se dibuja. */
@Composable
private fun HojaDeCaptura(e: Ejercicio, guia: Guia?, conGuia: Boolean, trazos: List<Trazo>, modifier: Modifier, espacio: Espacio, onEspacio: (Espacio) -> Unit, onLapiz: () -> Unit, onTrazo: (Trazo) -> Unit) {
    val c = Tf.c
    val mayuscula = e.clave.startsWith("upper_")
    val letra = mayuscula || e.clave.startsWith("lower_") || e.esTexto
    BoxWithConstraints(modifier.clip(Pieza).background(c.papel).border(1.dp, c.linea, Pieza)) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.toPx() }
        val h = with(d) { maxHeight.toPx() }
        val tope = with(d) { ALTO_PRACTICA.toPx() }
        val entera = remember(guia, w, h) {
            guia?.let { g -> if (e.esTexto) HojaPractica.paraTexto(g.partes.map { it.second }, w, h, tope) else HojaPractica.paraSigno(g.partes[0].second, w, h, tope) }
        }
        val hoja = remember(entera, espacio) { entera?.acercada(espacio.k, w / 2, h / 2, espacio.dx, espacio.dy) }
        // si lo dibujado se acerca a la orilla el espacio crece solo: nada se corta y la letra conserva su forma
        LaunchedEffect(trazos) {
            val hp = hoja ?: return@LaunchedEffect
            val c = cajaDe(trazos.map { hp.aLienzo(it) }) ?: return@LaunchedEffect
            val aire = 0.05f * minOf(w, h)
            val fuera = maxOf(aire - c.x0, c.x1 - (w - aire), aire - c.y0, c.y1 - (h - aire))
            if (fuera > 0) onEspacio(espacio.acercar(w / 2, h / 2, 1f - (fuera + aire) / (minOf(w, h) / 2), w, h))
        }
        val aparece by animateFloatAsState(if (hoja != null && conGuia) 1f else 0f, tween(220), label = "guía")
        val medidor = rememberTextMeasurer()
        val cifra = Tf.t.pie.copy(color = Color.White, fontSize = 11.sp, lineHeight = 13.sp)
        Canvas(Modifier.fillMaxSize()) {
            val hp = hoja ?: return@Canvas
            for (f in hp.filas) {
                val yBase = f.base
                // la franja azul dice hasta dónde llega la letra: baja en minúsculas, alta en mayúsculas
                val alto = if (mayuscula) HojaPractica.ASC else 1f
                if (letra) drawRect(c.renglon.copy(alpha = 0.22f), Offset(0f, yBase - alto * hp.xh), androidx.compose.ui.geometry.Size(size.width, alto * hp.xh))
                val fina = 1.dp.toPx()
                drawLine(c.renglon.copy(alpha = 0.55f), Offset(0f, yBase - HojaPractica.ASC * hp.xh), Offset(size.width, yBase - HojaPractica.ASC * hp.xh), fina)
                drawLine(c.renglon.copy(alpha = 0.55f), Offset(0f, yBase - hp.xh), Offset(size.width, yBase - hp.xh), fina)
                drawLine(c.renglon.copy(alpha = 0.55f), Offset(0f, yBase + HojaPractica.DESC * hp.xh), Offset(size.width, yBase + HojaPractica.DESC * hp.xh), fina)
                drawLine(Color(0xFF7FA3CF), Offset(0f, yBase), Offset(size.width, yBase), 1.6.dp.toPx())
            }
            val g = guia ?: return@Canvas
            if (g.referencia.isNotEmpty()) {
                val q = hp.filas[0].pauta
                pintarTrazos(g.referencia, q.x0, q.base, hp.xh, Color(0xFF8A919C).copy(alpha = 0.75f), 0.09f * hp.xh)
            }
            if (aparece > 0f) {
                var x = 0f
                for ((ts, ancho) in g.partes) {
                    val q = hp.filas.first { x >= it.desde - 0.01f && x <= it.hasta + 0.01f }.pauta
                    pintarTrazos(ts, q.x0 + x * hp.xh, q.base, hp.xh, Color(0xFF2F63AE).copy(alpha = 0.20f * aparece), 0.15f * hp.xh)
                    if (!e.esTexto) marcarInicios(ts, medidor, cifra, aparece) { t, i -> Offset(q.x0 + (x + t.x(i)) * hp.xh, q.base + t.y(i) * hp.xh) }
                    x += ancho + HojaPractica.ENTRE_PALABRAS
                }
            }
        }
        val actual = androidx.compose.runtime.rememberUpdatedState(espacio)
        if (hoja != null) {
            val tinta = Color(0xFF3A3C41).toArgb()
            AndroidView(
                factory = { ctx -> LienzoTinta(ctx).apply { contentDescription = "Zona para dibujar"; this.tinta = tinta } },
                modifier = Modifier.fillMaxSize().testTag("lienzo"),
                update = { v ->
                    v.radio = 0.05f * hoja.xh
                    v.alTerminar = { t -> onTrazo(hoja.aGuia(t)) }
                    v.alUsarLapiz = onLapiz
                    v.alAcercar = { x, y, dx, dy, k -> onEspacio(actual.value.mover(dx, dy, w, h).acercar(x, y, k, w, h)) }
                    v.trazos = trazos.map { hoja.aLienzo(it) }
                }
            )
        }
        Column(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.82f)).border(1.dp, Color(0x22000000), RoundedCornerShape(12.dp))) {
            @Composable fun boton(i: androidx.compose.ui.graphics.vector.ImageVector, d: String, si: Boolean = true, f: () -> Unit) = androidx.compose.material3.Icon(
                i, d, Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = si, onClick = f).padding(11.dp).size(20.dp), tint = Color(0xFF3A4048).copy(alpha = if (si) 1f else 0.3f)
            )
            boton(Iconos.Acercar, "Acercar", espacio.k < Espacio.MAX) { onEspacio(espacio.acercar(w / 2, h / 2, 1.25f, w, h)) }
            boton(Iconos.Alejar, "Alejar", espacio.k > Espacio.MIN) { onEspacio(espacio.acercar(w / 2, h / 2, 0.8f, w, h)) }
            if (espacio != Espacio()) boton(Iconos.Ajustada, "Ver la hoja completa") { onEspacio(Espacio()) }
        }
        if (trazos.isEmpty()) AnimatedContent(e.clave, Modifier.align(Alignment.BottomCenter), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(100)) }, label = "ayuda") { _ ->
            Text(
                when {
                    e.esTexto -> "Escribe «${e.signo}» sin separar las letras"
                    mayuscula -> "Dibuja la «${e.signo}» mayúscula: llega a la línea de arriba"
                    letra -> "Dibuja la «${e.signo}» minúscula sobre la guía"
                    e.signo == "exponente" || e.signo == "subindice" -> "Escribe solo el número chico; la x ya está"
                    else -> "Dibuja sobre la guía"
                },
                style = Tf.t.nota, color = Color(0xFF6B7280), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp)
            )
        }
    }
}
