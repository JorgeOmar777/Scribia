package com.typeflow.app.pantallas

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Papel
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.toque
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Una frase de la presentación: qué se escribe, con qué letra y con qué herramienta. */
internal data class Frase(val texto: String, val letra: RefTipografia, val tinta: String, val calculo: Boolean = false, val dicho: String = texto)

/** Un ejemplo ya escrito por el motor: su imagen terminada y el camino que siguió la punta. */
internal class Escrito(val imagen: ImageBitmap, val ancho: Int, val alto: Int, val base: Float, val pluma: Float, private val trazos: List<FloatArray>) {
    /** Dónde empieza y termina cada trazo, contando también lo que tarda la mano en pasar de uno a otro. */
    private val desde = FloatArray(trazos.size)
    private val largo = FloatArray(trazos.size)
    val total: Float

    init {
        var s = 0f
        trazos.forEachIndexed { i, t ->
            if (i > 0) { val a = trazos[i - 1]; s += SALTO * hypot(t[0] - a[a.size - 2], t[1] - a[a.size - 1]) + 5f }
            desde[i] = s
            for (k in 2 until t.size step 2) largo[i] += hypot(t[k] - t[k - 2], t[k + 1] - t[k - 1])
            s += maxOf(largo[i], 7f)                          // un punto también lleva su tiempo
        }
        total = s
    }

    /** Deja en [camino] lo escrito hasta ahí y dice dónde está la punta y cuánto va levantada del papel, de 0 a 1. */
    fun hasta(s: Float, camino: Path): Pair<Offset, Float> {
        camino.rewind()
        var punta = Offset(trazos[0][0], trazos[0][1])
        var alza = 0f
        for (i in trazos.indices) {
            val t = trazos[i]
            if (s < desde[i]) {
                // va por el aire hacia el siguiente trazo
                val a = trazos[i - 1]; val fin = desde[i - 1] + maxOf(largo[i - 1], 7f)
                val u = ((s - fin) / (desde[i] - fin)).coerceIn(0f, 1f)
                punta = Offset(a[a.size - 2] + (t[0] - a[a.size - 2]) * u, a[a.size - 1] + (t[1] - a[a.size - 1]) * u)
                alza = sin(u * Math.PI).toFloat()
                break
            }
            var queda = s - desde[i]
            camino.moveTo(t[0], t[1])
            if (t.size == 2) camino.lineTo(t[0] + 0.1f, t[1])
            punta = Offset(t[0], t[1])
            for (k in 2 until t.size step 2) {
                val d = hypot(t[k] - t[k - 2], t[k + 1] - t[k - 1])
                val u = if (d <= queda || d == 0f) 1f else queda / d
                punta = Offset(t[k - 2] + (t[k] - t[k - 2]) * u, t[k - 1] + (t[k + 1] - t[k - 1]) * u)
                camino.lineTo(punta.x, punta.y)
                queda -= d
                if (queda <= 0f) break
            }
            if (s < desde[i] + maxOf(largo[i], 7f)) break
        }
        return punta to alza
    }

    companion object {
        private const val SALTO = 0.55f

        suspend fun de(n: Nucleo, e: Frase, nitidez: Float): Escrito? = runCatching {
            val o = JSONObject(Motor.texto("ejemplo_animado", refAJson(n, e.letra), e.texto, e.tinta, e.calculo, nitidez))
            if (!o.has("png")) return null
            withContext(Dispatchers.Default) {
                val b = Base64.decode(o.getString("png"), Base64.DEFAULT)
                val c = o.getJSONArray("camino")
                Escrito(
                    BitmapFactory.decodeByteArray(b, 0, b.size).asImageBitmap(), o.getInt("w"), o.getInt("h"), o.getDouble("base").toFloat(), o.getDouble("pluma").toFloat(),
                    (0 until c.length()).map { i -> c.getJSONArray(i).let { t -> FloatArray(t.length()) { k -> t.getDouble(k).toFloat() } } }.filter { it.size >= 2 }
                ).takeIf { it.trazos.isNotEmpty() }
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
    }
}

/** Las frases que se van turnando: primero la letra y la herramienta elegidas, luego las demás letras que tiene la persona. */
internal fun ejemplosPara(elegida: RefTipografia, tinta: String, propias: List<RefTipografia>, incluidas: List<String>): List<Frase> {
    val letras = (listOf(elegida) + propias + incluidas.map { RefTipografia(false, it) }).distinct().take(4)
    fun letra(i: Int) = letras[i % letras.size]
    val suave = if (tinta == "grafito:4B") "2B" else "4B"
    return listOf(
        Frase("Esta es mi letra", letra(0), tinta),
        Frase(if (letras.size > 1) "y esta, con lápiz $suave" else "así, con lápiz $suave", letra(1), "grafito:$suave"),
        Frase("también en tinta azul", letra(2), "tinta:azul"),
        Frase("x^2 + 3x = 10", letra(3), "grafito:HB", calculo = true, dicho = "x al cuadrado más 3x igual a 10"),
        Frase("o en rojo, para corregir", letra(0), "tinta:rojo")
    )
}

/**
 * La primera impresión de la app: un pedazo de cuaderno donde un lápiz escribe «Esta es mi letra» y luego otras frases,
 * con las letras de la persona y con distintas herramientas. Es escritura real del motor, trazo por trazo. Cada frase se
 * queda quieta el tiempo de leerla con calma, y al terminar vuelve a empezar. Tocarla pasa a la siguiente.
 */
@Composable
internal fun Presentacion(n: Nucleo) {
    val nav = LocalNavegador.current
    val quieto = LocalSinAnimacion.current
    val estilo by n.ajustes.estilo.collectAsState()
    val perfiles by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val ejemplos = remember(estilo.tipografia, estilo.tinta, perfiles, incluidas) {
        ejemplosPara(estilo.tipografia, estilo.tinta, perfiles.filter { Practica.terminada(it) }.sortedByDescending { it.modificado }.map { RefTipografia(true, it.id) }, incluidas)
    }
    val memoria = remember(ejemplos) { HashMap<Frase, Escrito>() }
    var cual by rememberSaveable { mutableIntStateOf(0) }
    var salto by remember { mutableIntStateOf(0) }
    var a by remember { mutableStateOf<Pair<Frase, Escrito>?>(null) }
    val avance = remember { Animatable(if (quieto) 1f else 0f) }
    val lapiz = remember { Animatable(0f) }
    val visible = remember { Animatable(1f) }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    val nitidez = with(LocalDensity.current) { nitidez(RENGLON) }
    LaunchedEffect(ejemplos, salto, quieto) {
        // solo se mueve mientras se está viendo
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var fallas = 0
            suspend fun escrito(e: Frase): Escrito? = memoria[e] ?: Escrito.de(n, e, nitidez)?.also { memoria[e] = it }
            while (true) {
                val e = ejemplos[cual % ejemplos.size]
                val hecho = escrito(e)
                if (hecho == null) { if (++fallas > ejemplos.size || quieto) break; cual = (cual + 1) % ejemplos.size; continue }
                fallas = 0
                if (a != null && visible.value > 0f && !quieto && a?.first != e) visible.animateTo(0f, tween(260))
                visible.snapTo(1f)
                if (quieto) { avance.snapTo(1f); a = e to hecho; break }
                avance.snapTo(0f); lapiz.snapTo(0f)
                a = e to hecho
                lapiz.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
                avance.animateTo(1f, tween(duracion(hecho), easing = LinearEasing))
                lapiz.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
                coroutineScope {
                    // la siguiente se va preparando mientras se lee esta
                    val siguiente = async { escrito(ejemplos[(cual + 1) % ejemplos.size]) }
                    delay(2900L + e.texto.length * 45L)
                    siguiente.await()
                }
                visible.animateTo(0f, tween(480))
                cual = (cual + 1) % ejemplos.size
            }
        }
    }
    val e = a?.first ?: ejemplos[cual % ejemplos.size]
    val camino = remember { Path() }
    val pie = conQue(n, e)
    Column(Modifier.fillMaxWidth()) {
        Papel(
            Modifier.fillMaxWidth().height(RENGLON * 2 + 20.dp).border(1.dp, Tf.c.linea.copy(alpha = 0.6f)).semantics { contentDescription = "${e.dicho}. $pie" }
                .toque { if (!quieto) { cual = (cual + 1) % ejemplos.size; salto++ } }, RENGLON, MARGEN
        ) {
            val f = a?.first
            val mina = f?.let { Color(n.tinta(it.tinta).color) } ?: Color.Unspecified
            Canvas(Modifier.fillMaxSize()) { a?.second?.let { pintarEscrito(it, camino, mina, f?.tinta?.startsWith("grafito") == true, avance.value, lapiz.value, visible.value) } }
        }
        Row(Modifier.fillMaxWidth().clickable { nav.ir(Pantalla.Tipografias) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(pie, Modifier.weight(1f), label = "con qué", transitionSpec = { fadeIn(tween(if (quieto) 0 else 260, if (quieto) 0 else 120)) togetherWith fadeOut(tween(if (quieto) 0 else 140)) }) {
                Text(it, style = Tf.t.nota, color = Tf.c.suave)
            }
            Text("Elegir letra", style = Tf.t.etiqueta, color = Tf.c.azul)
        }
    }
}

private val RENGLON = 46.dp
private val MARGEN = 44.dp

/** Una frase apoyada en la segunda raya, hasta donde va la punta, con el lápiz encima. */
private fun DrawScope.pintarEscrito(s: Escrito, camino: Path, mina: Color, madera: Boolean, avance: Float, lapiz: Float, visible: Float) {
    val x0 = (MARGEN + 14.dp).toPx()
    val k = min(RENGLON.toPx() / 62f, (size.width - x0 - 16.dp.toPx()) / s.ancho)
    val todo = IntSize(s.ancho, s.alto)
    val y0 = RENGLON.toPx() * 2 - s.base * k - 2.dp.toPx()
    val (p, alza) = s.hasta(avance * s.total, camino)
    withTransform({ translate(x0, y0); scale(k, k, Offset.Zero) }) {
        if (avance >= 1f) drawImage(s.imagen, dstSize = todo, alpha = visible)
        else {
            // solo se ve la parte de la escritura por donde ya pasó la punta
            drawIntoCanvas { it.saveLayer(Rect(0f, 0f, s.ancho.toFloat(), s.alto.toFloat()), Paint().apply { alpha = visible }) }
            if (avance > 0f) drawPath(camino, Color.Black, style = Stroke(s.pluma * 2.1f + 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawImage(s.imagen, dstSize = todo, blendMode = BlendMode.SrcIn)
            drawIntoCanvas { it.restore() }
        }
    }
    // al terminar, el lápiz se levanta y se va por donde vino
    if (lapiz > 0f) clipRect { dibujarLapiz(Offset(x0 + p.x * k, y0 + p.y * k), mina, madera, if (avance >= 1f) 0f else alza, lapiz) }
}

/** Cuánto tarda en escribirse: unos 330 px por segundo, el paso de una mano sin prisa. */
private fun duracion(s: Escrito) = (s.total / 0.33f).toInt().coerceIn(900, 4200)

/** Una frase en un pedazo de cuaderno. Cada vez que cambia, un lápiz la vuelve a escribir. */
@Composable
internal fun FraseQueSeEscribe(n: Nucleo, f: Frase, modifier: Modifier = Modifier) {
    val quieto = LocalSinAnimacion.current
    var a by remember { mutableStateOf<Pair<Frase, Escrito>?>(null) }
    val avance = remember { Animatable(0f) }
    val lapiz = remember { Animatable(0f) }
    val camino = remember { Path() }
    val nitidez = with(LocalDensity.current) { nitidez(RENGLON) }
    LaunchedEffect(f) {
        val s = Escrito.de(n, f, nitidez) ?: return@LaunchedEffect
        avance.snapTo(if (quieto) 1f else 0f); lapiz.snapTo(0f)
        a = f to s
        if (quieto) return@LaunchedEffect
        lapiz.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        avance.animateTo(1f, tween(duracion(s), easing = LinearEasing))
        lapiz.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
    }
    val pie = conQue(n, f)
    Papel(modifier.fillMaxWidth().height(RENGLON * 2 + 20.dp).semantics { contentDescription = "${f.dicho}. $pie" }, RENGLON, MARGEN) {
        val g = a?.first
        val mina = g?.let { Color(n.tinta(it.tinta).color) } ?: Color.Unspecified
        Canvas(Modifier.fillMaxSize()) { a?.second?.let { pintarEscrito(it, camino, mina, g?.tinta?.startsWith("grafito") == true, avance.value, lapiz.value, 1f) } }
    }
}

@Composable
private fun conQue(n: Nucleo, e: Frase): String {
    val nombre = if (e.letra.propia) "«${n.tipografias.buscar(e.letra.id)?.nombre ?: "tu letra"}»" else Tipografias.nombreIncluida(e.letra.id)
    return "Con la letra $nombre y ${nombreTinta(n.tinta(e.tinta)).replaceFirstChar { it.lowercase() }}"
}

/**
 * Un lápiz recargado hacia la derecha, con la punta en ese lugar de la hoja: de madera para los grafitos y digital para las
 * tintas. [alza]: va por el aire entre dos trazos. [presencia]: de 0 (todavía no llega) a 1 (escribiendo).
 */
private fun DrawScope.dibujarLapiz(punta: Offset, mina: Color, madera: Boolean, alza: Float, presencia: Float) {
    if (presencia <= 0f) return
    val u = 1.dp.toPx()
    val lejos = 1f - presencia
    val p = punta + Offset(alza * 2.5f * u + lejos * 26 * u, -alza * 5f * u - lejos * 30 * u)
    // su sombra sobre el papel, más separada mientras más alto va
    val d = 2.2f + alza * 3f + lejos * 9f
    withTransform({ translate(p.x + d * u * 1.1f, p.y + d * u); rotate(-47f, Offset.Zero) }) {
        val s = Path().apply { moveTo(0f, 0f); lineTo(15 * u, -4.4f * u); lineTo(112 * u, -4.4f * u); lineTo(112 * u, 4.4f * u); lineTo(15 * u, 4.4f * u); close() }
        drawPath(s, Color.Black, alpha = 0.07f * presencia)
    }
    withTransform({ translate(p.x, p.y); rotate(-47f, Offset.Zero) }) {
        val r = 4.4f * u
        fun franja(x0: Float, x1: Float, y0: Float, y1: Float, c: Color) = drawRect(c, Offset(x0 * u, y0 * r), Size((x1 - x0) * u, (y1 - y0) * r), presencia)
        fun cono(x0: Float, x1: Float, a: Float, b: Float, y0: Float, y1: Float, c: Color) =
            drawPath(Path().apply { moveTo(x0 * u, y0 * a); lineTo(x1 * u, y0 * b); lineTo(x1 * u, y1 * b); lineTo(x0 * u, y1 * a); close() }, c, presencia)
        if (madera) {
            val palo = Color(0xFFF7BE22)
            cono(0f, 5f, 0.3f * u, 1.5f * u, -1f, 1f, mina)
            cono(5f, 15f, 1.5f * u, r, -1f, 1f, Color(0xFFE8CBA0))
            cono(5f, 15f, 1.5f * u, r, 0.35f, 1f, Color(0xFFD9B585))
            franja(15f, 92f, -1f, 1f, palo)
            franja(15f, 92f, -1f, -0.42f, lerp(palo, Color.White, 0.38f))
            franja(15f, 92f, 0.45f, 1f, lerp(palo, Color(0xFF7A5200), 0.3f))
            franja(92f, 99f, -1f, 1f, Color(0xFFC3C8D1)); franja(94.5f, 96f, -1f, 1f, Color(0xFF9AA1AE))
            drawRoundRect(Color(0xFFE28C96), Offset(99 * u, -r), Size(9 * u, 2 * r), CornerRadius(3 * u), alpha = presencia)
        } else {
            val cuerpo = Color(0xFFEDEFF3)
            cono(0f, 9f, 0.5f * u, 2.6f * u, -1f, 1f, mina)
            cono(9f, 17f, 2.6f * u, r, -1f, 1f, Color(0xFFD5D9E0))
            franja(17f, 112f, -1f, 1f, cuerpo)
            franja(17f, 112f, 0.4f, 1f, Color(0xFFCED3DB))
            franja(17f, 112f, -1f, -0.62f, Color.White)
            franja(24f, 28f, -1f, 1f, mina)
        }
    }
}
