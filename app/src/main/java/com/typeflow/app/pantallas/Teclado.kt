package com.typeflow.app.pantallas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------- las teclas
private enum class Que { Signo, Mayusculas, Borrar, Hoja, Acento, Espacio, Salto }

/** Una tecla. [otras] son los signos que salen al dejarla presionada. */
private class Tecla(val id: String, val peso: Float = 1f, val que: Que = Que.Signo, val otras: String = "", val nombre: String = id)

private class Puesta(val t: Tecla, val r: Rect)

/** Un signo escrito por la persona, con la altura de una mayúscula = 100 y la línea base en 0. */
internal class Glifo(val ancho: Float, val prestado: Boolean, val trazo: Path)

private val LARGAS = mapOf(
    "a" to "á", "e" to "é", "i" to "í", "o" to "ó", "u" to "úü", "n" to "ñ", "." to "…", "-" to "–—", "?" to "¿", "!" to "¡", "\"" to "«»", "$" to "€", "0" to "°", "+" to "±", "=" to "≠≈",
    "<" to "≤", ">" to "≥", "/" to "÷", "*" to "×"
)
private const val NUMEROS = "1234567890"
private val DICHOS = mapOf(
    "." to "punto", "," to "coma", ";" to "punto y coma", ":" to "dos puntos", "¿" to "abre pregunta", "?" to "cierra pregunta", "¡" to "abre admiración", "!" to "cierra admiración",
    "(" to "abre paréntesis", ")" to "cierra paréntesis", "\"" to "comillas", "'" to "apóstrofo", "-" to "guion", "_" to "guion bajo", "/" to "diagonal", "@" to "arroba", "#" to "gato", "$" to "pesos",
    "&" to "et", "*" to "asterisco", "+" to "más", "=" to "igual", "%" to "por ciento", "°" to "grados", "€" to "euro", "…" to "puntos suspensivos"
)

private fun fila(signos: String) = signos.map { Tecla(it.toString(), otras = LARGAS[it.toString()].orEmpty(), nombre = DICHOS[it.toString()] ?: it.toString()) }
private val RETROCESO = Tecla("borrar", 1.5f, Que.Borrar, nombre = "Borrar")
private val SALTO = Tecla("salto", 1.5f, Que.Salto, nombre = "Renglón nuevo")

/** Las hojas del teclado: letras y dos de signos. Cada fila suma diez teclas de ancho. */
private fun hojaDeTeclas(cual: Int, numeros: Boolean): List<List<Tecla>> = when (cual) {
    0 -> listOfNotNull(
        if (numeros) fila(NUMEROS) else null, fila("qwertyuiop"), fila("asdfghjklñ"),
        listOf(Tecla("mayusculas", 1.5f, Que.Mayusculas, nombre = "Mayúsculas")) + fila("zxcvbnm") + RETROCESO,
        listOf(Tecla("signos", 1.5f, Que.Hoja, nombre = "Números y signos"), Tecla("acento", 1f, Que.Acento, otras = "¨", nombre = "Acento")) + fila(",") + Tecla("espacio", 4f, Que.Espacio, nombre = "Espacio") + fila(".") + SALTO
    )
    1 -> listOf(
        fila(NUMEROS), fila("¿?¡!()\"'-_"), listOf(Tecla("mas_signos", 1.5f, Que.Hoja, nombre = "Más signos")) + fila(":;/+=*%") + RETROCESO,
        listOf(Tecla("letras", 1.5f, Que.Hoja, nombre = "Letras")) + fila(",") + Tecla("espacio", 5f, Que.Espacio, nombre = "Espacio") + fila(".") + SALTO
    )
    else -> listOf(
        fila("@#$€&°<>[]"), fila("{}×÷±√π≠≈∞"), listOf(Tecla("signos", 1.5f, Que.Hoja, nombre = "Números y signos")) + fila("≤≥«»|~…") + RETROCESO,
        listOf(Tecla("letras", 1.5f, Que.Hoja, nombre = "Letras")) + fila(",") + Tecla("espacio", 5f, Que.Espacio, nombre = "Espacio") + fila(".") + SALTO
    )
}

/** Todo lo que se puede teclear: se piden de una vez los dibujos de cada signo. */
private val TODOS: String = buildString {
    for (h in 0..2) hojaDeTeclas(h, true).flatten().filter { it.que == Que.Signo }.forEach { append(it.id); append(it.otras) }
    append("´¨")
}.let { s -> (s + s.uppercase()).toSet().joinToString("") }

private val AGUDAS = mapOf("a" to "á", "e" to "é", "i" to "í", "o" to "ó", "u" to "ú")

private fun conAcento(ch: String, acento: String): String {
    val m = ch.lowercase()
    val r = when { acento == "´" -> AGUDAS[m]; acento == "¨" && m == "u" -> "ü"; else -> null } ?: return ch
    return if (ch == m) r else r.uppercase()
}

private fun disponer(filas: List<List<Tecla>>, ancho: Float, alto: Float, aireX: Float, aireY: Float): List<Puesta> = filas.flatMapIndexed { f, l ->
    val unidad = ancho / 10f
    var x = (10f - l.sumOf { it.peso.toDouble() }.toFloat()) / 2 * unidad
    l.map { t -> Puesta(t, Rect(x + aireX / 2, f * (alto + aireY) + aireY / 2, x + t.peso * unidad - aireX / 2, f * (alto + aireY) + aireY / 2 + alto)).also { x += t.peso * unidad } }
}

/** Lo que el teclado recuerda entre una tecla y otra. */
@Stable
private class EstadoTeclado {
    var hoja by mutableIntStateOf(0)
    var fija by mutableStateOf(false)
    /** Mayúscula solo para la siguiente letra. Null: lo que toque según la frase. */
    var una by mutableStateOf<Boolean?>(null)
    /** Si lo que sigue empieza una frase, sabido al teclear, sin esperar a que se pinte. */
    var frase by mutableStateOf<Boolean?>(null)
    var acento by mutableStateOf("")
    var globo by mutableStateOf<Globo?>(null)
    val abajo = mutableStateMapOf<Tecla, Int>()
    var cierra = false
    var ultimaMayuscula = 0L
}

private class Globo(val de: Puesta, val opciones: List<String>, val elegida: Int, val largo: Boolean)

/** El dedo que tiene presionada una tecla. */
private class Dedo(var en: Puesta, var x0: Float, var tarea: Job? = null, var hecho: Boolean = false, var cursor: Boolean = false, var pasos: Int = 0)

/**
 * El teclado de TypeFlow. Sus teclas están escritas con la letra elegida; las que esa letra no tiene se ven tenues.
 * Admite dos pulgares a la vez, signos al dejar presionado y deslizar en la barra de espacio para mover el cursor.
 */
@Composable
private fun Teclas(s: SesionEditor, glifos: Map<String, Glifo>, nombreLetra: String, altoTecla: Dp, numeros: Boolean, automatica: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.c
    val e = remember { EstadoTeclado() }
    val vista = LocalView.current
    val alcance = rememberCoroutineScope()
    val avisar = LocalAvisar.current
    val frase = s.escritura?.frase == true
    // tecleando más rápido de lo que se pinta, lo que llega de la hoja ya es viejo: manda lo que se acaba de teclear
    LaunchedEffect(s.escritura) { if (!s.enCamino) e.frase = null }
    val mayus = e.fija || (e.una ?: (automatica && (e.frase ?: frase)))
    val mayusAhora by rememberUpdatedState(mayus)
    val glifosAhora by rememberUpdatedState(glifos)

    fun escribir(ch: String) {
        // se pregunta a la sesión en este momento: el gesto que llama aquí se creó con el teclado y un valor suelto se le quedaría viejo
        val empezaba = e.frase ?: (s.escritura?.frase == true)
        s.teclear("escribir", ch)
        val u = ch.last()
        e.frase = when { u == '\n' -> true; u.isWhitespace() -> e.cierra || empezaba; else -> false }
        if (!u.isWhitespace()) e.cierra = u in ".!?…" || (e.cierra && u in "\"»)")
        if (u == '\n') e.cierra = false
        e.una = null; e.acento = ""
    }
    fun soltar(t: Tecla, elegida: String? = null) {
        when (t.que) {
            Que.Signo -> {
                val base = elegida ?: t.id
                val ch = conAcento(if (mayusAhora) base.uppercase() else base, e.acento)
                if (glifosAhora.isNotEmpty() && ch !in glifosAhora && ch.lowercase() !in glifosAhora) avisar("Esta letra no tiene «$ch». Agrégalo en su tipografía.") else escribir(ch)
            }
            Que.Espacio -> {
                val signo = e.hoja
                escribir(" ")
                // después de un signo casi siempre siguen letras; después de un número, no
                if (signo != 0 && e.abajo.isEmpty() && !ultimoEsNumero(s)) e.hoja = 0
            }
            Que.Salto -> escribir("\n")
            Que.Hoja -> e.hoja = when (t.id) { "signos" -> 1; "mas_signos" -> 2; else -> 0 }
            Que.Acento -> e.acento = elegida ?: if (e.acento.isEmpty()) "´" else ""
            Que.Mayusculas -> {
                val ahora = System.currentTimeMillis()
                if (ahora - e.ultimaMayuscula < 320 && !e.fija) { e.fija = true; e.una = null } else if (e.fija) { e.fija = false; e.una = false } else e.una = !mayusAhora
                e.ultimaMayuscula = ahora
            }
            Que.Borrar -> s.teclear("borrar", 1)
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val d = LocalDensity.current
        val anchura = constraints.maxWidth.toFloat()
        val filas = remember(e.hoja, numeros) { hojaDeTeclas(e.hoja, numeros) }
        // al cambiar de hoja el teclado conserva su altura: la vista no brinca
        val total = if (numeros) 5 else 4
        val alto = if (filas.size < total) altoTecla * total / filas.size + 6.dp * (total - filas.size) / filas.size else altoTecla
        val puestas = remember(filas, constraints.maxWidth, alto) { with(d) { disponer(filas, constraints.maxWidth.toFloat(), alto.toPx(), 5.dp.toPx(), 6.dp.toPx()) } }
        val puestasAhora by rememberUpdatedState(puestas)

        fun en(p: Offset): Puesta? {
            val l = puestasAhora
            val f = l.minOfOrNull { abs(it.r.center.y - p.y) } ?: return null
            return l.filter { abs(it.r.center.y - p.y) - f < 1f }.minByOrNull { if (p.x in it.r.left..it.r.right) 0f else minOf(abs(p.x - it.r.left), abs(p.x - it.r.right)) }
        }

        Box(
            Modifier.fillMaxWidth().height((altoTecla + 6.dp) * total).testTag("teclas").pointerInput(Unit) {
                val dedos = HashMap<PointerId, Dedo>()
                val paso = 11.dp.toPx()

                fun globoDe(p: Puesta, opciones: List<String>? = null, x: Float = 0f) {
                    e.globo = if (opciones == null) Globo(p, listOf(p.t.id), 0, false) else Globo(p, opciones, elegir(p, opciones.size, x, size.width.toFloat(), 40.dp.toPx()), true)
                }
                fun baja(k: Dedo) {
                    val p = k.en
                    e.abajo[p.t] = (e.abajo[p.t] ?: 0) + 1
                    if (p.t.que == Que.Signo) globoDe(p)
                    k.tarea?.cancel()
                    k.tarea = when {
                        p.t.que == Que.Borrar -> alcance.launch {
                            delay(380)
                            var i = 0
                            while (true) { s.teclear("borrar", if (i > 26) 3 else 1); i++; if (i % 3 == 0) vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); delay(52) }
                        }
                        p.t.otras.isNotEmpty() -> alcance.launch { delay(330); vista.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); globoDe(p, p.t.otras.map { it.toString() }, k.x0) }
                        else -> null
                    }
                }
                fun sube(k: Dedo) {
                    k.tarea?.cancel()
                    val n = (e.abajo[k.en.t] ?: 1) - 1
                    if (n <= 0) e.abajo.remove(k.en.t) else e.abajo[k.en.t] = n
                }
                fun termina(k: Dedo) {
                    if (k.hecho) return
                    k.hecho = true
                    val g = e.globo
                    sube(k)
                    if (k.en.t.que == Que.Mayusculas || k.en.t.que == Que.Borrar || k.cursor) return
                    val otra = g?.takeIf { it.largo && it.de === k.en }?.let { it.opciones.getOrNull(it.elegida) }
                    if (g?.de === k.en) e.globo = null
                    soltar(k.en.t, otra)
                }
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        for (ch in ev.changes) {
                            val k = dedos[ch.id]
                            if (ch.changedToDownIgnoreConsumed()) {
                                val p = en(ch.position) ?: continue
                                // al escribir con dos pulgares, la tecla anterior vale en cuanto baja la siguiente
                                dedos.values.filter { it.en.t.que == Que.Signo || it.en.t.que == Que.Espacio }.forEach { termina(it) }
                                val x = Dedo(p, ch.position.x)
                                dedos[ch.id] = x
                                vista.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                baja(x)
                                if (p.t.que == Que.Mayusculas || p.t.que == Que.Borrar) soltar(p.t)
                            } else if (k != null && ch.changedToUpIgnoreConsumed()) { termina(k); dedos.remove(ch.id) }
                            else if (k != null && ch.pressed && !k.hecho) {
                                val g = e.globo
                                if (k.en.t.que == Que.Espacio) {
                                    val dx = ch.position.x - k.x0
                                    if (!k.cursor && abs(dx) > paso * 1.6f) { k.cursor = true; k.x0 = ch.position.x; vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                    else if (k.cursor) {
                                        val n = (dx / paso).toInt() - k.pasos
                                        if (n != 0) { k.pasos += n; s.teclear("mover", if (n > 0) "derecha" else "izquierda", false, abs(n)) }
                                    }
                                } else if (g != null && g.largo && g.de === k.en) {
                                    val i = elegir(g.de, g.opciones.size, ch.position.x, size.width.toFloat(), 40.dp.toPx())
                                    if (i != g.elegida) e.globo = Globo(g.de, g.opciones, i, true)
                                } else if (k.en.t.que == Que.Signo) {
                                    val p = en(ch.position)
                                    if (p != null && p !== k.en && p.t.que == Que.Signo && !k.en.r.inflate(4.dp.toPx()).contains(ch.position)) { sube(k); k.en = p; k.x0 = ch.position.x; baja(k) }
                                }
                            }
                            ch.consume()
                        }
                    }
                }
            }
        ) {
            for (p in puestas) androidx.compose.runtime.key(p.t.id) {
                Cara(p, e, mayus, glifos, nombreLetra) { soltar(p.t) }
            }
            e.globo?.let { g -> if (g.de in puestas) GloboDeTecla(g, mayus, glifos, anchura) }
        }
    }
}

private fun ultimoEsNumero(s: SesionEditor) = s.ultimaTecla.lastOrNull()?.isDigit() == true

/** Qué opción del globo queda bajo el dedo. */
private fun elegir(p: Puesta, n: Int, x: Float, ancho: Float, casilla: Float): Int {
    val x0 = (p.r.center.x - n * casilla / 2).coerceIn(0f, maxOf(0f, ancho - n * casilla))
    return ((x - x0) / casilla).toInt().coerceIn(0, n - 1)
}

/** Lo que se ve de una tecla. El toque lo recibe el teclado completo; aquí solo se describe para los lectores de pantalla. */
@Composable
private fun Cara(p: Puesta, e: EstadoTeclado, mayus: Boolean, glifos: Map<String, Glifo>, nombreLetra: String, onAccion: () -> Unit) {
    val c = Tf.c
    val d = LocalDensity.current
    val t = p.t
    val abajo = t in e.abajo
    val activa = (t.que == Que.Mayusculas && mayus) || (t.que == Que.Acento && e.acento.isNotEmpty())
    val fondo = when {
        t.que == Que.Salto -> if (abajo) c.lapiz.copy(alpha = 0.75f) else c.lapiz
        abajo -> c.azulTinte
        activa -> c.superficie
        t.que == Que.Signo || t.que == Que.Espacio -> c.superficie
        else -> c.linea.copy(alpha = 0.55f)
    }
    Box(
        with(d) { Modifier.offset { IntOffset(p.r.left.roundToInt(), p.r.top.roundToInt()) }.size(p.r.width.toDp(), p.r.height.toDp()) }
            .clip(RoundedCornerShape(8.dp)).background(fondo).then(if (activa) Modifier.border(1.5.dp, c.azul, RoundedCornerShape(8.dp)) else Modifier)
            .testTag("tecla_${t.id}").semantics { contentDescription = if (mayus && t.que == Que.Signo && t.id.length == 1 && t.id[0].isLetter()) "${t.nombre} mayúscula" else t.nombre; role = Role.Button; onClick { onAccion(); true } },
        contentAlignment = Alignment.Center
    ) {
        when (t.que) {
            Que.Signo -> Signo(if (mayus) t.id.uppercase() else t.id, glifos, Modifier.fillMaxSize())
            Que.Mayusculas -> Icon(if (e.fija) Iconos.MayusculasFijas else Iconos.Mayusculas, null, Modifier.size(22.dp), tint = if (activa) c.azul else c.texto)
            Que.Borrar -> Icon(Iconos.Retroceso, null, Modifier.size(23.dp), tint = c.texto)
            Que.Salto -> Icon(Iconos.Salto, null, Modifier.size(22.dp), tint = c.sobreLapiz)
            Que.Acento -> Text(e.acento.ifEmpty { "´" }, style = Tf.t.titulo, color = if (activa) c.azul else c.texto)
            Que.Hoja -> Text(when (t.id) { "signos" -> "?123"; "mas_signos" -> "{&}"; else -> "abc" }, style = Tf.t.etiqueta, color = c.texto, maxLines = 1)
            Que.Espacio -> Text(nombreLetra, style = Tf.t.pie, color = c.tenue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

/** Un signo con la letra de la persona; si esa letra no lo tiene, con la de la app y más tenue. */
@Composable
private fun Signo(ch: String, glifos: Map<String, Glifo>, modifier: Modifier, tono: Color = Color.Unspecified) {
    val c = Tf.c
    val g = glifos[ch]
    if (g == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(ch, style = Tf.t.seccion, color = if (glifos.isEmpty()) c.texto.copy(alpha = 0.35f) else c.tenue) }
        return
    }
    val color = if (tono != Color.Unspecified) tono else if (g.prestado) c.suave else c.texto
    Canvas(modifier) {
        val k0 = size.height * 0.42f / 100f
        val k = if (g.ancho * k0 > size.width * 0.82f) size.width * 0.82f / g.ancho else k0
        translate((size.width - g.ancho * k) / 2, size.height * 0.70f) {
            scale(k, k, Offset.Zero) { drawPath(g.trazo, color, style = Stroke(1.75.dp.toPx() / k, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

/** El signo en grande sobre el dedo que lo tapa y, al dejarlo presionado, los que se parecen. */
@Composable
private fun GloboDeTecla(g: Globo, mayus: Boolean, glifos: Map<String, Glifo>, ancho: Float) {
    val c = Tf.c
    val d = LocalDensity.current
    val casilla = with(d) { (if (g.largo) 40.dp else 46.dp).toPx() }
    val alto = with(d) { 54.dp.toPx() }
    val total = casilla * g.opciones.size
    val x = (g.de.r.center.x - total / 2).coerceIn(0f, maxOf(0f, ancho - total))
    Row(
        Modifier.zIndex(4f).offset { IntOffset(x.roundToInt(), (g.de.r.top - alto - 5.dp.toPx()).roundToInt()) }.shadow(7.dp, RoundedCornerShape(11.dp)).clip(RoundedCornerShape(11.dp)).background(c.superficie)
            .border(1.dp, c.linea, RoundedCornerShape(11.dp))
    ) {
        g.opciones.forEachIndexed { i, o ->
            val si = g.largo && i == g.elegida
            Box(with(d) { Modifier.size(casilla.toDp(), alto.toDp()) }.background(if (si) c.azul else Color.Transparent)) {
                Signo(if (mayus) o.uppercase() else o, glifos, Modifier.fillMaxSize(), if (si) Color.White else Color.Unspecified)
            }
        }
    }
}

/** Los dibujos de las teclas con una letra. Se piden una vez por letra. */
private suspend fun glifosDe(letra: String, memoria: HashMap<String, Map<String, Glifo>>): Map<String, Glifo> = memoria[letra] ?: run {
    val o = Motor.json("teclado_teclas", TODOS)
    o.keys().asSequence().associateWith { ch ->
        val g = o.getJSONObject(ch)
        val t = g.getJSONArray("t")
        Glifo(g.getDouble("w").toFloat(), g.getInt("p") == 1, Path().apply {
            for (i in 0 until t.length()) {
                val a = t.getJSONArray(i)
                moveTo(a.getDouble(0).toFloat(), a.getDouble(1).toFloat())
                if (a.length() == 2) lineTo(a.getDouble(0).toFloat() + 0.1f, a.getDouble(1).toFloat())
                for (k in 2 until a.length() step 2) lineTo(a.getDouble(k).toFloat(), a.getDouble(k + 1).toFloat())
            }
        })
    }.also { memoria[letra] = it }
}

// ---------------------------------------------------------------- el panel de abajo
/** El teclado completo: herramientas de escritura arriba y, debajo, las teclas o las opciones de letra y de color. */
@Composable
internal fun PanelTeclado(s: SesionEditor, bajo: Boolean, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val c = Tf.c
    val quieto = LocalSinAnimacion.current
    val e = s.escritura ?: return
    var panel by rememberSaveable { mutableStateOf("") }
    var todo by rememberSaveable { mutableStateOf(false) }
    var numeros by remember { mutableStateOf(n.ajustes.dato("teclado_numeros", "")) }
    var automatica by remember { mutableStateOf(n.ajustes.dato("teclado_mayuscula", "si") == "si") }
    val memoria = remember(s) { HashMap<String, Map<String, Glifo>>() }
    val glifos by produceState(emptyMap<String, Glifo>(), e.letra) { runCatching { glifosDe(e.letra, memoria) }.onSuccess { value = it } }
    val propias by n.tipografias.todas.collectAsState()
    val nombre = remember(e.letra, propias) { s.nombreDeLetra(e.letra) }
    val conf = LocalConfiguration.current
    val altoTecla = when { bajo -> 35.dp; conf.smallestScreenWidthDp >= 600 -> 54.dp; conf.screenHeightDp < 700 -> 42.dp; else -> 46.dp }
    // en una pantalla alta caben los números; en las demás se llega a ellos con ?123
    val conNumeros = if (numeros.isEmpty()) !bajo && conf.screenHeightDp >= 760 else numeros == "si"
    val altura = (altoTecla + 6.dp) * (if (conNumeros) 5 else 4) + 10.dp
    LaunchedEffect(e.seleccion.isNotEmpty()) { if (e.seleccion.isNotEmpty()) todo = false }

    Column(Modifier.fillMaxWidth().background(c.hundido)) {
        BarraDeEscritura(s, e, nombre, panel, bajo, { panel = if (panel == it) "" else it }, onCerrar)
        Raya()
        AnimatedContent(
            panel, label = "panel_teclado",
            transitionSpec = {
                if (quieto) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (slideInVertically(spring(stiffness = 700f)) { it / 5 } + fadeIn(tween(130))) togetherWith (slideOutVertically(tween(110)) { it / 6 } + fadeOut(tween(90)))
            }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().height(altura), contentAlignment = Alignment.TopCenter
        ) { cual ->
            when (cual) {
                "letra" -> PanelLetra(s, e, todo) { todo = it }
                "hoja" -> PanelHoja(s, e)
                "tinta" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                    AQue(e, todo) { todo = it }
                    SelectorTinta(e.tinta, { s.ponerTinta(it, todo) })
                }
                "ajustes" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.widthIn(max = 620.dp)) {
                        Interruptor("Fila de números", conNumeros, { v -> numeros = if (v) "si" else "no"; n.ajustes.guardarDato("teclado_numeros", numeros) }, detalle = "Siempre a la vista, arriba de las letras")
                        Raya()
                        Interruptor("Mayúscula al empezar una frase", automatica, { v -> automatica = v; n.ajustes.guardarDato("teclado_mayuscula", if (v) "si" else "no") })
                        Text(
                            "Deja presionada una vocal para acentuarla, o usa la tecla ´ antes de ella. Desliza el dedo sobre la barra de espacio para mover el cursor, y toca dos veces la tecla de mayúsculas para dejarlas fijas.",
                            style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
                else -> Box(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp), contentAlignment = Alignment.TopCenter) {
                    Teclas(s, glifos, nombre, altoTecla, conNumeros, automatica, Modifier.widthIn(max = 900.dp))
                }
            }
        }
    }
}

/**
 * La hoja, su tamaño, los márgenes y el aire de un documento que ya tiene texto. No hay que guardar ni regenerar para ver cada
 * cambio: en la hoja de arriba el texto se reparte otra vez, con las mismas letras, y las guías van con el dedo.
 */
@Composable
private fun PanelHoja(s: SesionEditor, e: Escritura) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val fondos by n.fondos.todos.collectAsState()
    var ajustes by remember { mutableStateOf<Pair<Estilo, JSONObject>?>(null) }
    // al abrir el panel, y cuando deshacer o rehacer regresan otra hoja
    LaunchedEffect(e.hoja) { if (!s.enCamino) { val x = runCatching { s.ajustesDeLaHoja() }.getOrNull(); if (!s.enCamino) ajustes = x } }
    val esFoto = ajustes?.second?.optString("tipo") == "foto"
    val m = ajustes?.first?.margenes
    val util = s.util
    LaunchedEffect(m, util, esFoto) {
        s.guias = when {
            esFoto || util == null -> null
            m != null -> floatArrayOf(m.izquierdo, m.superior, -m.derecho, -m.inferior).also { g -> for (i in 0..3) g[i] = (g[i] * Trabajos.PX_MM).toFloat() }
            else -> floatArrayOf(util[0], Float.NaN, util[1], Float.NaN)
        }
    }
    DisposableEffect(Unit) { onDispose { s.guias = null } }
    fun poner(nuevo: Estilo, hoja: JSONObject) { ajustes = nuevo to hoja; s.ponerHoja(nuevo, hoja) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp).testTag("panel_hoja"), horizontalAlignment = Alignment.CenterHorizontally) {
        val (x, hoja) = ajustes ?: return@Column
        SelectorHoja(x.fondo, { id ->
            val f = fondos.firstOrNull { it.id == id }
            if (f != null && id != x.fondo) alcance.launch { x.copy(fondo = id).let { y -> runCatching { s.hojaPara(y, f) }.onSuccess { poner(y, it) }.onFailure { avisar(mensajeDe(it, "No se pudo usar esa hoja.")) } } }
        }, borde = 16)
        Column(Modifier.widthIn(max = 620.dp).padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            if (esFoto) Mensaje("Esta hoja es una foto: mide lo que la foto, y el texto se queda dentro del área que marcaste en Mis fondos.")
            else {
                AjustesPagina(x, Modifier.padding(bottom = 14.dp)) { y -> poner(y, y.hojaDe(hoja)) }
                AjustesMargenes(x) { poner(it, hoja) }
            }
            Spacer(Modifier.height(10.dp))
            EspacioDeLaLetra(x) { poner(it, hoja) }
        }
    }
}

/** Lo que se cambia: lo que se escriba, lo seleccionado o el documento entero. */
@Composable
private fun AQue(e: Escritura, todo: Boolean, onTodo: (Boolean) -> Unit) {
    Segmentos(
        listOf("esto" to if (e.seleccion.isNotEmpty()) "Lo seleccionado" else "Lo que escriba ahora", "todo" to "Todo el documento"), if (todo) "todo" else "esto", { onTodo(it == "todo") },
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
    )
}

@Composable
private fun PanelLetra(s: SesionEditor, e: Escritura, todo: Boolean, onTodo: (Boolean) -> Unit) {
    val n = LocalNucleo.current
    val propias by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val listas = remember(propias) { propias.filter { it.total > 0 } }
    LazyColumn(Modifier.fillMaxSize().testTag("letras"), contentPadding = PaddingValues(top = 10.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { AQue(e, todo, onTodo) }
        item { Opcion(s, s.nombreDeLetra(""), "La de este documento", null, e.letra.isEmpty()) { s.ponerLetra(null, todo) } }
        items(listas, key = { it.id }) { p -> Opcion(s, p.nombre, if (Practica.terminada(p)) "Tuya" else "Tuya, sin terminar", RefTipografia(true, p.id), e.letra == p.id) { s.ponerLetra(RefTipografia(true, p.id), todo) } }
        items(incluidas, key = { "incluida:$it" }) { k -> Opcion(s, Tipografias.nombreIncluida(k), "Incluida", RefTipografia(false, k), e.letra == "incluida:$k") { s.ponerLetra(RefTipografia(false, k), todo) } }
    }
}

@Composable
private fun Opcion(s: SesionEditor, nombre: String, detalle: String, ref: RefTipografia?, elegida: Boolean, onClick: () -> Unit) {
    val n = LocalNucleo.current
    val c = Tf.c
    Column(
        Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Pieza)
            .selectable(selected = elegida, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(nombre, style = Tf.t.fuerte, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(detalle, style = Tf.t.pie, color = c.suave, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 1)
            if (elegida) Icon(Iconos.Listo, null, Modifier.size(19.dp), tint = c.azul)
        }
        if (ref != null) Box(Modifier.padding(top = 6.dp)) { TiraEscrita(n, ref, "Así escribe esta letra", "tinta:negro", firma = if (ref.propia) n.tipografias.buscar(ref.id)?.modificado else null) }
    }
}

/** Letra, tamaño, color y selección, siempre a la mano. Con algo seleccionado aparecen copiar, cortar y volver a escribir. */
@Composable
private fun BarraDeEscritura(s: SesionEditor, e: Escritura, nombre: String, panel: String, bajo: Boolean, onPanel: (String) -> Unit, onCerrar: () -> Unit) {
    val c = Tf.c
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var elegir by remember { mutableStateOf(false) }
    val hay = e.seleccion.isNotEmpty()
    val portapapeles = remember { contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    fun copiar(cortar: Boolean) = alcance.launch {
        val t = s.copiarSeleccion()
        if (t.isEmpty()) return@launch
        portapapeles.setPrimaryClip(ClipData.newPlainText("TypeFlow", t))
        if (cortar) s.teclear("borrar", 1) else avisar("Copiado")
    }
    fun pegar() {
        val t = portapapeles.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(contexto)?.toString().orEmpty()
        if (t.isBlank()) avisar("No hay nada copiado") else s.teclear("escribir", t)
    }
    Row(Modifier.fillMaxWidth().height(if (bajo) 44.dp else 50.dp).background(c.superficie), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).animateContentSize(tween(140)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (hay) {
                BotonIcono(Iconos.Copiar, "Copiar", { copiar(false) })
                BotonIcono(Iconos.Cortar, "Cortar", { copiar(true) })
                BotonIcono(Iconos.Pegar, "Pegar", { pegar() })
                BotonIcono(Iconos.Reescribir, "Regenerar lo seleccionado", { s.teclear("regenerar") })
            }
            // letra
            Row(
                Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(if (panel == "letra") c.azulTinte else c.hundido).clickable(onClickLabel = "Cambiar tipografía") { onPanel("letra") }
                    .padding(horizontal = 11.dp).testTag("elegir_letra"), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Iconos.Tipografia, null, Modifier.size(20.dp), tint = if (panel == "letra") c.azul else c.texto)
                Text(nombre, style = Tf.t.etiqueta, color = if (panel == "letra") c.azul else c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 7.dp).widthIn(max = 116.dp))
            }
            // tamaño
            BotonIcono(Iconos.LetraMenos, "Letra más chica", { s.ponerTamano(paso(e.tamano, -1), false) }, habilitado = e.tamano > TAMANOS.first() + 0.01f)
            Text("${(e.tamano * 100).roundToInt()} %", style = Tf.t.pie, color = c.suave, maxLines = 1)
            BotonIcono(Iconos.LetraMas, "Letra más grande", { s.ponerTamano(paso(e.tamano, 1), false) }, habilitado = e.tamano < TAMANOS.last() - 0.01f)
            // color
            val t = n.tinta(e.tinta)
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (panel == "tinta") c.azulTinte else Color.Transparent).clickable(onClickLabel = "Color y lápiz") { onPanel("tinta") }
                    .semantics { contentDescription = "Color y lápiz" }, contentAlignment = Alignment.Center
            ) { Box(Modifier.size(22.dp).clip(CircleShape).background(Color(t.color)).border(1.5.dp, if (c.oscuro) c.suave else c.linea, CircleShape)) }
            if (!hay) BotonIcono(Iconos.Pegar, "Pegar", { pegar() })
            Box {
                BotonIcono(Iconos.ElegirTexto, "Seleccionar", { elegir = true }, activo = hay)
                DropdownMenu(expanded = elegir, onDismissRequest = { elegir = false }, containerColor = c.superficie, shape = RoundedCornerShape(12.dp)) {
                    listOf("palabra" to "Palabra", "frase" to "Frase", "renglon" to "Renglón", "parrafo" to "Párrafo", "pagina" to "Página", "todo" to "Todo el documento").forEach { (k, t) ->
                        DropdownMenuItem(text = { Text(t, style = Tf.t.cuerpo, color = c.texto) }, onClick = { elegir = false; s.teclear("elegir", k) })
                    }
                    if (hay) DropdownMenuItem(text = { Text("Quitar selección", style = Tf.t.cuerpo, color = c.azul) }, onClick = { elegir = false; s.teclear("elegir", "nada") })
                }
            }
            BotonIcono(Iconos.Margenes, "Hoja y márgenes", { onPanel("hoja") }, activo = panel == "hoja")
            BotonIcono(Iconos.Atras, "Cursor a la izquierda", { s.teclear("mover", "izquierda") })
            BotonIcono(Iconos.Adelante, "Cursor a la derecha", { s.teclear("mover", "derecha") })
            BotonIcono(Iconos.Ajustes, "Ajustes del teclado", { onPanel("ajustes") }, activo = panel == "ajustes")
        }
        Box(Modifier.width(1.dp).height(26.dp).background(c.linea))
        if (panel.isNotEmpty()) BotonIcono(Iconos.Teclado, "Volver al teclado", { onPanel("") }, tinte = c.azul)
        else BotonIcono(Iconos.GuardarTeclado, "Guardar el teclado", onCerrar)
    }
}

private val TAMANOS = listOf(0.6f, 0.7f, 0.8f, 0.9f, 1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
private fun paso(k: Float, hacia: Int): Float = if (hacia > 0) TAMANOS.firstOrNull { it > k + 0.01f } ?: TAMANOS.last() else TAMANOS.lastOrNull { it < k - 0.01f } ?: TAMANOS.first()

// ---------------------------------------------------------------- teclado físico
/** Un teclado conectado a la tableta o al teléfono escribe igual que el de la pantalla. */
@Composable
internal fun Modifier.tecladoFisico(s: SesionEditor, activo: Boolean): Modifier {
    val contexto = LocalContext.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val foco = remember { FocusRequester() }
    val muerta = remember { intArrayOf(0) }
    LaunchedEffect(activo) { if (activo) runCatching { foco.requestFocus() } }
    if (!activo) return this
    return this.focusRequester(foco).onPreviewKeyEvent { k -> atender(k, s, muerta, contexto, { t -> alcance.launch { copiarDe(s, contexto, t, avisar) } }) }.focusable()
}

private suspend fun copiarDe(s: SesionEditor, contexto: Context, cortar: Boolean, avisar: (String) -> Unit) {
    val t = s.copiarSeleccion()
    if (t.isEmpty()) return
    (contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("TypeFlow", t))
    if (cortar) s.teclear("borrar", 1) else avisar("Copiado")
}

private fun atender(k: KeyEvent, s: SesionEditor, muerta: IntArray, contexto: Context, copiar: (Boolean) -> Unit): Boolean {
    if (s.escritura == null || k.type != KeyEventType.KeyDown) return false
    val mas = k.isShiftPressed
    if (k.isCtrlPressed) {
        when (k.key) {
            Key.Z -> s.teclear(if (mas) "rehacer" else "deshacer")
            Key.Y -> s.teclear("rehacer")
            Key.A -> s.teclear("elegir", "todo")
            Key.C -> copiar(false)
            Key.X -> copiar(true)
            Key.V -> (contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(contexto)?.toString()?.takeIf { it.isNotEmpty() }?.let { s.teclear("escribir", it) }
            else -> return false
        }
        return true
    }
    when (k.key) {
        Key.Backspace -> s.teclear("borrar", 1)
        Key.Delete -> s.teclear("borrar", 1, true)
        Key.Enter, Key.NumPadEnter -> s.teclear("escribir", "\n")
        Key.Tab -> s.teclear("escribir", "    ")
        Key.DirectionLeft -> s.teclear("mover", "izquierda", mas)
        Key.DirectionRight -> s.teclear("mover", "derecha", mas)
        Key.DirectionUp -> s.teclear("mover", "arriba", mas)
        Key.DirectionDown -> s.teclear("mover", "abajo", mas)
        Key.MoveHome -> s.teclear("mover", "inicio", mas)
        Key.MoveEnd -> s.teclear("mover", "fin", mas)
        else -> {
            val u = k.nativeKeyEvent.unicodeChar
            if (u == 0) return false
            if (u and KeyCharacterMap.COMBINING_ACCENT != 0) { muerta[0] = u and KeyCharacterMap.COMBINING_ACCENT_MASK; return true }
            val junto = if (muerta[0] != 0) KeyCharacterMap.getDeadChar(muerta[0], u) else 0
            muerta[0] = 0
            val ch = if (junto != 0) junto else u
            if (ch < 32) return false
            s.teclear("escribir", String(Character.toChars(ch)))
        }
    }
    return true
}
