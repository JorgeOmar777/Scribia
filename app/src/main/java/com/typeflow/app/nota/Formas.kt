package com.typeflow.app.nota

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reconoce una figura en un trazo hecho a mano. Solo propone: quien dibuja decide si la quiere, y ante la duda no
 * se propone nada, porque la mayoría de los trazos son letras.
 */
internal object Formas {
    /** Lo que parece ser el trazo. */
    sealed interface Propuesta { val nombre: String }
    data class Recta(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val flecha: Boolean) : Propuesta { override val nombre get() = if (flecha) "flecha" else "línea recta" }
    data class Cerrada(val clase: Clase, val x: Float, val y: Float, val ancho: Float, val alto: Float, val giro: Float, override val nombre: String) : Propuesta

    private const val N = 96

    /** [puntos]: cuatro números por punto, como en un [Rasgo]. Medidas de hoja. */
    fun reconocer(puntos: FloatArray): Propuesta? {
        val n = puntos.size / 4
        if (n < 3) return null
        val (xs, ys, largo) = parejos(FloatArray(n) { puntos[it * 4] }, FloatArray(n) { puntos[it * 4 + 1] }, N) ?: return null
        val ancho = xs.max() - xs.min(); val alto = ys.max() - ys.min(); val diagonal = hypot(ancho, alto)
        if (diagonal < 60f) return null                       // de este tamaño son las letras y los acentos
        recta(xs, ys, largo)?.let { return it }
        flecha(xs, ys)?.let { return it }
        val hueco = hypot(xs.first() - xs.last(), ys.first() - ys.last())
        if (hueco > 0.22f * diagonal || min(ancho, alto) < 34f || largo > diagonal * 3.9f) return null
        return cerrada(xs, ys, diagonal)
    }

    /** Dos trazos seguidos que juntos hacen una flecha: el palo y la punta. */
    fun conPunta(palo: Recta, puntos: FloatArray): Recta? {
        if (palo.flecha) return null
        val n = puntos.size / 4
        if (n < 3) return null
        val (xs, ys, largo) = parejos(FloatArray(n) { puntos[it * 4] }, FloatArray(n) { puntos[it * 4 + 1] }, 48) ?: return null
        val l = hypot(palo.x1 - palo.x0, palo.y1 - palo.y0)
        if (largo < 0.08f * l || largo > 1.1f * l) return null
        // el vértice es el punto más alejado de la cuerda entre sus dos extremos
        val i = xs.indices.maxBy { distancia(xs[it], ys[it], xs.first(), ys.first(), xs.last(), ys.last()) }
        if (i < 6 || i > xs.size - 7) return null
        val cerca = max(26f, 0.14f * l)
        for (alReves in listOf(false, true)) {
            val px = if (alReves) palo.x0 else palo.x1; val py = if (alReves) palo.y0 else palo.y1
            val qx = if (alReves) palo.x1 else palo.x0; val qy = if (alReves) palo.y1 else palo.y0
            if (hypot(xs[i] - px, ys[i] - py) > cerca) continue
            val a = angulo(px, py, qx, qy, xs.first(), ys.first()); val b = angulo(px, py, qx, qy, xs.last(), ys.last())
            // una ceja a cada lado del palo, abiertas hacia atrás
            if (a * b < 0 && abs(a) in 10f..78f && abs(b) in 10f..78f) return Recta(qx, qy, px, py, true)
        }
        return null
    }

    // ------------------------------------------------------------ abiertas
    private fun recta(xs: FloatArray, ys: FloatArray, largo: Float): Recta? {
        val cuerda = hypot(xs.last() - xs.first(), ys.last() - ys.first())
        if (cuerda < 80f || cuerda < 0.93f * largo) return null
        val lejos = xs.indices.maxOf { distancia(xs[it], ys[it], xs.first(), ys.first(), xs.last(), ys.last()) }
        if (lejos > max(5f, 0.05f * cuerda)) return null
        return enderezar(xs.first(), ys.first(), xs.last(), ys.last(), false)
    }

    /** Palo y punta en un solo trazo: va derecho, y al llegar regresa a hacer las cejas. */
    private fun flecha(xs: FloatArray, ys: FloatArray): Recta? {
        // la punta se pisa dos veces, antes y después de la primera ceja: cuenta la primera
        val lejos = xs.indices.maxOf { hypot(xs[it] - xs[0], ys[it] - ys[0]) }
        val cerca = xs.indices.first { hypot(xs[it] - xs[0], ys[it] - ys[0]) > 0.955f * lejos }
        val i = (cerca..min(N - 1, cerca + N / 12)).maxBy { hypot(xs[it] - xs[0], ys[it] - ys[0]) }
        if (i < N * 0.36f || i > N - 7) return null
        val l = hypot(xs[i] - xs[0], ys[i] - ys[0])
        if (l < 90f || (0..i).maxOf { distancia(xs[it], ys[it], xs[0], ys[0], xs[i], ys[i]) } > max(6f, 0.06f * l)) return null
        val resto = (i + 1 until N)
        if (resto.maxOf { hypot(xs[it] - xs[i], ys[it] - ys[i]) } > 0.55f * l) return null
        val lejanos = resto.filter { hypot(xs[it] - xs[i], ys[it] - ys[i]) > 0.09f * l }
        if (lejanos.size < 3) return null
        val a = lejanos.map { angulo(xs[i], ys[i], xs[0], ys[0], xs[it], ys[it]) }
        if (a.any { abs(it) > 82f }) return null
        return if (a.any { it > 12f } && a.any { it < -12f }) enderezar(xs[0], ys[0], xs[i], ys[i], true) else null
    }

    /** Si va casi horizontal o casi vertical, se endereza del todo. */
    private fun enderezar(x0: Float, y0: Float, x1: Float, y1: Float, flecha: Boolean): Recta {
        val a = abs(Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble()))).let { min(it, 180 - it) }
        return when { a < 4.5 -> ((y0 + y1) / 2).let { Recta(x0, it, x1, it, flecha) }; a > 85.5 -> ((x0 + x1) / 2).let { Recta(it, y0, it, y1, flecha) }; else -> Recta(x0, y0, x1, y1, flecha) }
    }

    // ------------------------------------------------------------ cerradas
    private fun cerrada(xs: FloatArray, ys: FloatArray, diagonal: Float): Propuesta? {
        val e = elipse(xs, ys)
        val v = vertices(xs, ys, diagonal * 0.058f)
        val poligono = if (v.size in 3..4) (xs.indices.map { i -> v.indices.minOf { j -> val a = v[j]; val b = v[(j + 1) % v.size]; distancia(xs[i], ys[i], a.first, a.second, b.first, b.second) } }.average().toFloat() / diagonal) else 1f
        // lo que se aparta cada una, en fracciones de la diagonal; una elipse floja y un rectángulo flojo no se proponen
        if (e.second < 0.026f && e.second < poligono * 1.1f) return redondear(e.first)
        if (poligono > 0.030f) return if (e.second < 0.032f) redondear(e.first) else null
        return if (v.size == 4) cuadrilatero(v) else triangulo(v)
    }

    private fun redondear(f: Cerrada): Cerrada {
        val r = min(f.ancho, f.alto) / max(f.ancho, f.alto)
        if (r > 0.84f) { val d = (f.ancho + f.alto) / 2; return f.copy(x = f.x + (f.ancho - d) / 2, y = f.y + (f.alto - d) / 2, ancho = d, alto = d, giro = 0f, nombre = "círculo") }
        // una elipse casi derecha se endereza
        val g = ((f.giro % 180) + 180) % 180
        return when { g < 12 || g > 168 -> f.copy(giro = 0f); g in 78f..102f -> f.copy(x = f.x + (f.ancho - f.alto) / 2, y = f.y + (f.alto - f.ancho) / 2, ancho = f.alto, alto = f.ancho, giro = 0f); else -> f }
    }

    /** Elipse con los mismos momentos que la curva, y cuánto se aparta la curva de ella. */
    private fun elipse(xs: FloatArray, ys: FloatArray): Pair<Cerrada, Float> {
        val n = xs.size
        // el centro y los ejes salen del área encerrada: un pedazo repasado dos veces no los mueve
        var area = 0.0; var cx = 0.0; var cy = 0.0
        val ox = xs[0].toDouble(); val oy = ys[0].toDouble()
        for (i in 0 until n) { val j = (i + 1) % n; val ax = xs[i] - ox; val ay = ys[i] - oy; val bx = xs[j] - ox; val by = ys[j] - oy; val k = ax * by - bx * ay; area += k; cx += (ax + bx) * k; cy += (ay + by) * k }
        if (abs(area) < 1.0) return Cerrada(Clase.Elipse, 0f, 0f, 1f, 1f, 0f, "elipse") to 1f
        cx = cx / (3 * area) + ox; cy = cy / (3 * area) + oy
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) { val j = (i + 1) % n; val ax = xs[i] - cx; val ay = ys[i] - cy; val bx = xs[j] - cx; val by = ys[j] - cy; val k = ax * by - bx * ay; sxx += (ax * ax + ax * bx + bx * bx) * k; syy += (ay * ay + ay * by + by * by) * k; sxy += (ax * by + 2 * ax * ay + 2 * bx * by + bx * ay) * k }
        sxx /= 6 * area; syy /= 6 * area; sxy /= 12 * area
        val t = 0.5 * atan2(2 * sxy, sxx - syy)
        val m = (sxx + syy) / 2; val d = sqrt(((sxx - syy) / 2) * ((sxx - syy) / 2) + sxy * sxy)
        val a = 2 * sqrt(max(1.0, m + d)); val b = 2 * sqrt(max(1.0, m - d))
        var error = 0.0
        for (i in 0 until n) { val u = (xs[i] - cx) * cos(t) + (ys[i] - cy) * sin(t); val v = -(xs[i] - cx) * sin(t) + (ys[i] - cy) * cos(t); val r = sqrt((u / a) * (u / a) + (v / b) * (v / b)); error += abs(r - 1) * hypot(u, v) / max(r, 0.2) }
        return Cerrada(Clase.Elipse, (cx - a).toFloat(), (cy - b).toFloat(), (2 * a).toFloat(), (2 * b).toFloat(), Math.toDegrees(t).toFloat(), "elipse") to (error / n / (2 * hypot(a, b))).toFloat()
    }

    /** Esquinas de la curva cerrada: Douglas-Peucker y después fuera las que casi no doblan o están pegadas a otra. */
    private fun vertices(xs: FloatArray, ys: FloatArray, eps: Float): List<Pair<Float, Float>> {
        val cx = xs.average().toFloat(); val cy = ys.average().toFloat()
        val a = xs.indices.maxBy { hypot(xs[it] - cx, ys[it] - cy) }
        val b = xs.indices.maxBy { hypot(xs[it] - xs[a], ys[it] - ys[a]) }
        val i0 = min(a, b); val i1 = max(a, b)
        val v = ArrayList<Pair<Float, Float>>()
        fun parte(i: Int, j: Int) {                            // i y j pueden dar la vuelta
            val p = i % N; val q = j % N
            var peor = -1; var lejos = eps
            for (k in i + 1 until j) { val d = distancia(xs[k % N], ys[k % N], xs[p], ys[p], xs[q], ys[q]); if (d > lejos) { lejos = d; peor = k } }
            if (peor >= 0) { parte(i, peor); parte(peor, j) } else v += xs[p] to ys[p]
        }
        parte(i0, i1); parte(i1, i0 + N)
        var cambio = true
        while (cambio && v.size > 3) {
            cambio = false
            val lado = v.indices.map { val p = v[it]; val q = v[(it + 1) % v.size]; hypot(p.first - q.first, p.second - q.second) }
            val corto = lado.indices.minBy { lado[it] }
            if (lado[corto] < 0.16f * lado.max()) { val p = v[corto]; val q = v[(corto + 1) % v.size]; v[corto] = (p.first + q.first) / 2 to (p.second + q.second) / 2; v.removeAt((corto + 1) % v.size); cambio = true; continue }
            val recto = v.indices.maxBy { abs(vuelta(v, it)) }
            if (abs(vuelta(v, recto)) > 150f) { v.removeAt(recto); cambio = true }
        }
        return v
    }

    /** Ángulo interior en una esquina: 180 es seguir derecho. */
    private fun vuelta(v: List<Pair<Float, Float>>, i: Int): Float { val p = v[(i + v.size - 1) % v.size]; val q = v[i]; val r = v[(i + 1) % v.size]; return angulo(q.first, q.second, p.first, p.second, r.first, r.second) }

    private fun cuadrilatero(v: List<Pair<Float, Float>>): Propuesta? {
        val x0 = v.minOf { it.first }; val x1 = v.maxOf { it.first }; val y0 = v.minOf { it.second }; val y1 = v.maxOf { it.second }
        val w = x1 - x0; val h = y1 - y0
        // rombo: cada esquina a la mitad de un lado de su caja
        val medio = v.all { (x, y) -> val u = (x - x0) / w; val t = (y - y0) / h; min(min(hypot(u - 0.5f, t), hypot(u - 0.5f, t - 1f)), min(hypot(u, t - 0.5f), hypot(u - 1f, t - 0.5f))) < 0.17f }
        if (medio) return Cerrada(Clase.Rombo, x0, y0, w, h, 0f, "rombo")
        if (v.indices.any { abs(abs(vuelta(v, it)) - 90f) > 21f }) return null
        fun lado(i: Int): Triple<Float, Float, Float> { val p = v[i]; val q = v[(i + 1) % 4]; return Triple(q.first - p.first, q.second - p.second, hypot(q.first - p.first, q.second - p.second)) }
        val (ax, ay, al) = lado(0); val (bx, by, bl) = lado(1); val (cx, cy, cl) = lado(2); val (dx, dy, dl) = lado(3)
        if (abs(al - cl) > 0.24f * max(al, cl) || abs(bl - dl) > 0.24f * max(bl, dl)) return null
        // dirección media de los lados opuestos
        var g = Math.toDegrees(atan2((ay - cy).toDouble(), (ax - cx).toDouble()))
        val g2 = Math.toDegrees(atan2((by - dy).toDouble(), (bx - dx).toDouble())) - 90
        var dif = (g2 - g) % 180; if (dif > 90) dif -= 180; if (dif < -90) dif += 180
        g += dif / 2
        var ancho = (al + cl) / 2; var alto = (bl + dl) / 2
        g = ((g % 180) + 180) % 180
        if (g > 135) g -= 180 else if (g > 45) { g -= 90; val t = ancho; ancho = alto; alto = t }
        if (abs(g) < 9) g = 0.0
        val mx = v.map { it.first }.average().toFloat(); val my = v.map { it.second }.average().toFloat()
        val cuadrado = min(ancho, alto) / max(ancho, alto) > 0.88f
        if (cuadrado) { val m = (ancho + alto) / 2; ancho = m; alto = m }
        return Cerrada(Clase.Rectangulo, mx - ancho / 2, my - alto / 2, ancho, alto, g.toFloat(), if (cuadrado) "cuadrado" else "rectángulo")
    }

    /** Solo los triángulos parados sobre su base, que son los que se dibujan en apuntes y diagramas. */
    private fun triangulo(v: List<Pair<Float, Float>>): Propuesta? {
        if (v.size != 3) return null
        val x0 = v.minOf { it.first }; val x1 = v.maxOf { it.first }; val y0 = v.minOf { it.second }; val y1 = v.maxOf { it.second }
        val arriba = v.minBy { it.second }; val base = v.filter { it != arriba }
        if (abs(base[0].second - base[1].second) > 0.16f * (y1 - y0) || abs((arriba.first - x0) / (x1 - x0) - 0.5f) > 0.17f) return null
        return Cerrada(Clase.Triangulo, x0, y0, x1 - x0, y1 - y0, 0f, "triángulo")
    }

    // ------------------------------------------------------------ cuentas
    /** Ángulo con signo, en grados, entre las direcciones de (ox, oy) hacia a y hacia b. */
    private fun angulo(ox: Float, oy: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        var d = atan2((by - oy).toDouble(), (bx - ox).toDouble()) - atan2((ay - oy).toDouble(), (ax - ox).toDouble())
        while (d > PI) d -= 2 * PI
        while (d < -PI) d += 2 * PI
        return Math.toDegrees(d).toFloat()
    }

    /** La misma curva con [n] puntos a la misma distancia, algo suavizada, y lo que mide. */
    private fun parejos(x: FloatArray, y: FloatArray, n: Int): Triple<FloatArray, FloatArray, Float>? {
        val s = FloatArray(x.size)
        for (i in 1 until x.size) s[i] = s[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1])
        val largo = s.last()
        if (largo < 1f) return null
        val a = FloatArray(n); val b = FloatArray(n)
        var j = 0
        for (i in 0 until n) {
            val t = largo * i / (n - 1)
            while (j < x.size - 2 && s[j + 1] < t) j++
            val f = ((t - s[j]) / max(1e-4f, s[j + 1] - s[j])).coerceIn(0f, 1f)
            a[i] = x[j] + f * (x[j + 1] - x[j]); b[i] = y[j] + f * (y[j + 1] - y[j])
        }
        fun suave(v: FloatArray) = FloatArray(n) { i -> if (i == 0 || i == n - 1) v[i] else (v[i - 1] + 2 * v[i] + v[i + 1]) / 4 }
        return Triple(suave(a), suave(b), largo)
    }
}
