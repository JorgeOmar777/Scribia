package com.typeflow.app.foto

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Rectángulo dentro de una foto, en fracciones de su ancho y su alto. */
internal data class Marco(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    companion object { val COMPLETO = Marco(0f, 0f, 1f, 1f) }
}

/** Cuatro esquinas dentro de una foto, en fracciones: arriba izquierda, arriba derecha, abajo derecha, abajo izquierda. */
internal data class Cuadro(val p: List<Offset>) {
    /** Las esquinas siguen siendo un cuadrilátero sin cruces y con un tamaño útil. */
    fun valido(): Boolean {
        for (i in 0 until 4) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            if ((b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) <= 0.0025f) return false
        }
        return true
    }

    companion object {
        fun de(m: Marco) = Cuadro(listOf(Offset(m.x0, m.y0), Offset(m.x1, m.y0), Offset(m.x1, m.y1), Offset(m.x0, m.y1)))
    }
}

/** Dónde queda una imagen dentro de la caja que la muestra completa. */
internal fun encuadre(w: Float, h: Float, iw: Int, ih: Int): Rect {
    val k = min(w / iw, h / ih)
    val x = (w - iw * k) / 2
    val y = (h - ih * k) / 2
    return Rect(x, y, x + iw * k, y + ih * k)
}

/**
 * Foto con un recuadro. Se puede trazar uno nuevo arrastrando sobre la foto —empieza justo donde se puso
 * el dedo, para no dejar fuera la primera letra—, estirar una esquina o un lado, o moverlo completo.
 */
@Composable
internal fun ElegirMarco(foto: Bitmap, marco: Marco, onCambio: (Marco) -> Unit, modifier: Modifier = Modifier) {
    val actual by rememberUpdatedState(marco)
    val cambiar by rememberUpdatedState(onCambio)
    SobreFoto(foto, Cuadro.de(marco), modifier.testTag("marco")) { r, cerca ->
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            val m = actual
            fun frac(o: Offset) = Offset(((o.x - r.left) / r.width).coerceIn(0f, 1f), ((o.y - r.top) / r.height).coerceIn(0f, 1f))
            val px = Rect(r.left + m.x0 * r.width, r.top + m.y0 * r.height, r.left + m.x1 * r.width, r.top + m.y1 * r.height)
            val izq = abs(d.position.x - px.left) < cerca; val der = abs(d.position.x - px.right) < cerca
            val arr = abs(d.position.y - px.top) < cerca; val aba = abs(d.position.y - px.bottom) < cerca
            val dentroX = d.position.x > px.left - cerca && d.position.x < px.right + cerca
            val dentroY = d.position.y > px.top - cerca && d.position.y < px.bottom + cerca
            val completa = m == Marco.COMPLETO
            val estira = dentroX && dentroY && (izq || der || arr || aba)
            val mueve = !estira && !completa && px.contains(d.position)
            val inicio = frac(d.position)
            var empezo = false
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) break
                if (!empezo && (c.position - d.position).getDistance() < viewConfiguration.touchSlop) continue
                empezo = true
                val f = frac(c.position)
                cambiar(
                    when {
                        estira -> Marco(
                            if (izq) min(f.x, m.x1 - 0.05f) else m.x0, if (arr) min(f.y, m.y1 - 0.05f) else m.y0,
                            if (der && !izq) max(f.x, m.x0 + 0.05f) else m.x1, if (aba && !arr) max(f.y, m.y0 + 0.05f) else m.y1
                        )
                        mueve -> {
                            val dx = (f.x - inicio.x).coerceIn(-m.x0, 1 - m.x1); val dy = (f.y - inicio.y).coerceIn(-m.y0, 1 - m.y1)
                            Marco(m.x0 + dx, m.y0 + dy, m.x1 + dx, m.y1 + dy)
                        }
                        else -> Marco(min(inicio.x, f.x), min(inicio.y, f.y), max(inicio.x, f.x), max(inicio.y, f.y))
                    }
                )
                c.consume()
            }
        }
    }
}

/** Foto con cuatro esquinas sueltas: para marcar una hoja que salió inclinada o en perspectiva. */
@Composable
internal fun ElegirCuadro(foto: Bitmap, cuadro: Cuadro, onCambio: (Cuadro) -> Unit, modifier: Modifier = Modifier) {
    val actual by rememberUpdatedState(cuadro)
    val cambiar by rememberUpdatedState(onCambio)
    SobreFoto(foto, cuadro, modifier.testTag("cuadro")) { r, cerca ->
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            val q = actual
            fun px(o: Offset) = Offset(r.left + o.x * r.width, r.top + o.y * r.height)
            val esquina = (0 until 4).minBy { (px(q.p[it]) - d.position).getDistance() }.takeIf { (px(q.p[it]) - d.position).getDistance() < cerca * 2 }
            // sin esquina cerca: un lado (mueve sus dos puntas) o, desde el centro, todo el cuadro
            val lado = if (esquina != null) null else (0 until 4).firstOrNull { distancia(d.position, px(q.p[it]), px(q.p[(it + 1) % 4])) < cerca }
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) break
                val m = Offset((c.position.x - d.position.x) / r.width, (c.position.y - d.position.y) / r.height)
                val mueve = { i: Int -> esquina == i || lado == i || (lado != null && (lado + 1) % 4 == i) || (esquina == null && lado == null) }
                val n = Cuadro(q.p.mapIndexed { i, o -> if (mueve(i)) Offset((o.x + m.x).coerceIn(0f, 1f), (o.y + m.y).coerceIn(0f, 1f)) else o })
                if (n.valido()) cambiar(n)
                c.consume()
            }
        }
    }
}

private fun distancia(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a
    val t = (((p - a).x * ab.x + (p - a).y * ab.y) / max(1f, ab.getDistanceSquared())).coerceIn(0f, 1f)
    return (p - (a + ab * t)).getDistance()
}

@Composable
private fun SobreFoto(foto: Bitmap, q: Cuadro, modifier: Modifier, gestos: suspend PointerInputScope.(Rect, Float) -> Unit) {
    val imagen = remember(foto) { foto.asImageBitmap() }
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val margen = with(d) { 14.dp.toPx() }
        val w = with(d) { maxWidth.toPx() }
        val h = with(d) { maxHeight.toPx() }
        val r = remember(w, h, foto) { encuadre(w - 2 * margen, h - 2 * margen, foto.width, foto.height).translate(margen, margen) }
        val cerca = with(d) { 26.dp.toPx() }
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Fotografía. Arrastra para marcar el área." }.pointerInput(r) { gestos(r, cerca) }) {
            drawImage(imagen, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(max(1, r.width.roundToInt()), max(1, r.height.roundToInt())))
            val p = q.p.map { Offset(r.left + it.x * r.width, r.top + it.y * r.height) }
            fun Path.cuadro() { moveTo(p[0].x, p[0].y); for (i in 1..3) lineTo(p[i].x, p[i].y); close() }
            drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(r); cuadro() }, Color(0x9914161A))
            drawPath(Path().apply { cuadro() }, Color(0xFFF7BE22), style = Stroke(2.2.dp.toPx()))
            p.forEach { o ->
                drawCircle(Color(0xFF24272D), 9.dp.toPx(), o)
                drawCircle(Color(0xFFF7BE22), 6.5.dp.toPx(), o)
            }
        }
    }
}
