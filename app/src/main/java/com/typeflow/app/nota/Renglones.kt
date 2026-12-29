package com.typeflow.app.nota

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Reparte trazos escritos a mano en renglones, de arriba hacia abajo, y dentro de cada uno en el orden en que se hicieron. */
internal object Renglones {
    /** Un trazo, o varios que forman una misma letra, y su caja. */
    class Pieza(val i: List<Int>, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        val alto get() = y1 - y0; val ancho get() = x1 - x0; val cy get() = (y0 + y1) / 2; val cx get() = (x0 + x1) / 2
        operator fun plus(p: Pieza) = Pieza((i + p.i).sorted(), min(x0, p.x0), min(y0, p.y0), max(x1, p.x1), max(y1, p.y1))
    }

    private class Grupo(p: Pieza) {
        val piezas = arrayListOf(p)
        val centro get() = mediana(piezas)
        val x0 get() = piezas.minOf { it.x0 }
        val x1 get() = piezas.maxOf { it.x1 }
        /** El centro cerca de una pieza: un renglón que sube o baja se sigue por sus letras vecinas, no por su promedio. */
        fun centro(p: Pieza) = mediana(piezas.sortedBy { max(0f, max(it.x0 - p.x1, p.x0 - it.x1)) }.take(6))
        private fun mediana(l: List<Pieza>): Float { val t = l.map { it.cy }.sorted(); return if (t.size % 2 == 1) t[t.size / 2] else (t[t.size / 2 - 1] + t[t.size / 2]) / 2 }
    }

    fun pieza(i: Int, puntos: FloatArray): Pieza {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (k in 0 until puntos.size / 4) { x0 = min(x0, puntos[k * 4]); x1 = max(x1, puntos[k * 4]); y0 = min(y0, puntos[k * 4 + 1]); y1 = max(y1, puntos[k * 4 + 1]) }
        return Pieza(listOf(i), x0, y0, x1, y1)
    }

    private fun alto(l: List<Pieza>): Float { val a = l.map { it.alto }.filter { it > 6f }.sorted(); return if (a.isEmpty()) 30f else a[(a.size * 0.86f).toInt().coerceAtMost(a.lastIndex)] }

    /** Cuánto sube o baja lo escrito al avanzar: la pendiente con la que las letras caen en menos alturas distintas. */
    private fun pendiente(l: List<Pieza>, h: Float): Float {
        val a = l.filter { it.alto > h * 0.3f }
        if (a.size < 8) return 0f
        val xm = a.map { it.cx }.average().toFloat()
        fun junto(m: Float): Float {
            val y = a.map { it.cy - m * (it.cx - xm) }.sorted(); var s = 0f
            for (i in y.indices) { var j = i + 1; while (j < y.size && y[j] - y[i] < h * 0.6f) { s += 1f - (y[j] - y[i]) / (h * 0.6f); j++ } }
            return s
        }
        return (-14..14).map { it * 0.0125f }.maxByOrNull { junto(it) * (1f - 0.3f * abs(it)) }!!
    }

    /** Índices de los trazos de cada renglón. */
    fun repartir(torcidas: List<Pieza>): List<List<Int>> {
        if (torcidas.isEmpty()) return emptyList()
        val h0 = alto(torcidas); val m0 = pendiente(torcidas, h0); val xm = torcidas.map { it.cx }.average().toFloat()
        val l = if (m0 == 0f) torcidas else torcidas.map { p -> val d = m0 * (p.cx - xm); Pieza(p.i, p.x0, p.y0 - d, p.x1, p.y1 - d) }
        // puntos, comas, acentos y guiones no dicen por sí solos en qué renglón van: se dejan para el final
        val (chicas, grandes) = l.partition { it.alto < h0 * 0.3f && it.ancho < h0 * 0.6f }
        // una letra hecha de varios trazos (la punta de una «t», el palo de una «d») cuenta como una sola pieza
        val letras = juntar(grandes.ifEmpty { l }, h0)
        val h = alto(letras)
        val g = ArrayList<Grupo>()
        var actual: Grupo? = null
        for (p in letras) {
            fun lejos(x: Grupo) = lejos(p, x) / h
            val cerca = g.minByOrNull { lejos(it) }
            val a = actual
            val suyo = if (a != null && lejos(a) < CERCA && (cerca == null || lejos(a) < lejos(cerca) + 0.25f)) a else cerca?.takeIf { lejos(it) < CERCA }
            if (suyo != null) suyo.piezas += p else g += Grupo(p)
            actual = suyo ?: g.last()
        }
        // un renglón partido en dos porque empezó con una letra que sube o baja mucho
        g.sortBy { it.centro }
        var i = 0
        while (i < g.size - 1) {
            val a = g[i]; val b = g[i + 1]
            val (chico, grande) = if (a.piezas.size < b.piezas.size) a to b else b to a
            if (b.centro - a.centro < h * 0.6f || chico.piezas.all { lejos(it, grande) < h * CERCA }) { a.piezas += b.piezas; g.removeAt(i + 1); i = maxOf(0, i - 1) } else i++
        }
        // Acentos grandes y tildes que quedaron formando un renglón fantasma: tienen poca tinta y están mucho más cerca de
        // otro que lo que hay de renglón a renglón. Cada uno se va con las letras que tiene al lado.
        fun tinta(x: Grupo) = x.piezas.sumOf { (it.alto + it.ancho).toDouble() }
        fun separados(a: Grupo, b: Grupo) = a.piezas.map { abs(it.cy - b.centro(it)) }.sorted().let { it[it.size / 2] }
        val mayor = g.maxOf { tinta(it) }
        val entre = g.filter { tinta(it) > mayor * 0.3 }.zipWithNext { a, b -> separados(a, b) }.minOrNull()?.takeIf { it > h * 1.2f } ?: (h * 2.4f)
        for (a in g.sortedBy { tinta(it) }) {
            val otros = g.filter { it !== a }
            val b = otros.minByOrNull { separados(a, it) } ?: break
            if (tinta(a) > tinta(b) * 0.4 || separados(a, b) > entre * 0.62f) continue
            a.piezas.toList().forEach { p -> otros.minByOrNull { x -> (if (p.cy < x.centro(p)) 0.8f else 1f) * abs(p.cy - x.centro(p)) }!!.piezas += p }
            g.remove(a)
        }
        if (grandes.isNotEmpty()) for (p in chicas) {
            // un acento va encima de su letra y una coma al pie de la suya: gana el renglón más cercano
            g.minByOrNull { x -> val m = x.centro(p); val dy = if (p.cy < m) (m - p.cy) * 0.85f else (p.cy - m) * 1.15f; val dx = max(0f, max(x.x0 - p.cx, p.cx - x.x1)); dy + dx * 0.2f }!!.piezas += p
        }
        return g.sortedBy { x -> val q = x.piezas.filter { it.alto >= h * 0.3f }; (if (q.isEmpty()) x.piezas else q).map { it.cy }.sorted().let { it[it.size / 2] } }.map { x -> x.piezas.flatMap { it.i }.sorted() }
    }

    /** Une los trazos que están uno sobre otro y casi se tocan, sin llegar a juntar dos renglones. */
    private fun juntar(l: List<Pieza>, h: Float): List<Pieza> {
        val r = l.toMutableList()
        var otra = true
        while (otra) {
            otra = false
            var i = 0
            while (i < r.size) {
                val a = r[i]
                val j = r.indices.firstOrNull { k ->
                    val b = r[k]
                    k != i && min(a.x1, b.x1) - max(a.x0, b.x0) > 0.3f * min(max(a.ancho, h * 0.1f), max(b.ancho, h * 0.1f)) - h * 0.12f && max(a.y0, b.y0) - min(a.y1, b.y1) < h * 0.5f && max(a.y1, b.y1) - min(a.y0, b.y0) < h * 1.9f
                }
                if (j != null) { r[minOf(i, j)] = a + r[j]; r.removeAt(maxOf(i, j)); otra = true } else i++
            }
        }
        return r.sortedBy { it.i.first() }
    }

    /** Qué tan lejos pasa una pieza del centro de un renglón. Una letra alta o una que baja lo cruza, y entonces es cero. */
    private fun lejos(p: Pieza, g: Grupo): Float { val m = g.centro(p); return max(0f, max(p.y0 - m, m - p.y1)) }

    private const val CERCA = 0.72f
}
