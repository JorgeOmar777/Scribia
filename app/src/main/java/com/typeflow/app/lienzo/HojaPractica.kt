package com.typeflow.app.lienzo

import kotlin.math.abs
import kotlin.math.min

/**
 * Cómo se reparte la hoja de práctica. Una letra va centrada y grande; una frase se parte en varios
 * renglones para que quepa a un tamaño cómodo, pero se guarda seguida, como si fuera uno solo.
 */
internal class HojaPractica(val xh: Float, val filas: List<Fila>) {
    /** [desde] y [hasta]: tramo de la muestra (en alturas de «a») que se escribe en este renglón. */
    class Fila(val pauta: Pauta, val desde: Float, val hasta: Float) {
        val base get() = pauta.base
    }

    /** Pasa un trazo recién dibujado a la muestra continua; el renglón se decide por su altura. */
    fun aGuia(t: Trazo): Trazo {
        val y = medio(t, 1)
        return filas.minBy { abs(y - (it.base - 0.5f * xh)) }.pauta.aGuia(t)
    }

    fun aLienzo(t: Trazo): Trazo {
        val x = medio(t, 0)
        return filas.minBy { if (x < it.desde) it.desde - x else if (x > it.hasta) x - it.hasta else 0f }.pauta.aLienzo(t)
    }

    /** La misma hoja más cerca o más lejos: [k] veces más grande alrededor del centro (cx, cy) y corrida (dx, dy). */
    fun acercada(k: Float, cx: Float, cy: Float, dx: Float, dy: Float): HojaPractica = if (k == 1f && dx == 0f && dy == 0f) this else HojaPractica(
        xh * k, filas.map { Fila(Pauta(cx + (it.pauta.x0 - cx) * k + dx, cy + (it.pauta.base - cy) * k + dy, xh * k), it.desde, it.hasta) }
    )

    private fun medio(t: Trazo, eje: Int): Float {
        var a = Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until t.n) { val v = t.datos[i * 4 + eje]; if (v < a) a = v; if (v > b) b = v }
        return (a + b) / 2
    }

    companion object {
        const val ASC = 1.9f
        const val DESC = 0.9f
        /** Aire arriba y abajo de las líneas, en alturas de «a». */
        private const val AIRE = 0.35f
        const val ENTRE_PALABRAS = 0.9f
        private const val ALTO = ASC + DESC + 2 * AIRE

        /** [ancho]: lo que mide el modelo del signo. */
        fun paraSigno(ancho: Float, w: Float, h: Float, tope: Float): HojaPractica {
            val util = maxOf(ancho, 1f)
            val xh = min(min(h / ALTO, w * 0.8f / util), tope)
            val base = (h - ALTO * xh) / 2 + (AIRE + ASC) * xh
            return HojaPractica(xh, listOf(Fila(Pauta((w - ancho * xh) / 2, base, xh), -1f, ancho + 1f)))
        }

        /** [anchos]: lo que mide cada palabra del modelo. Elige el número de renglones que deja la letra más grande. */
        fun paraTexto(anchos: List<Float>, w: Float, h: Float, tope: Float): HojaPractica {
            val margen = w * 0.05f
            var mejor: Pair<Float, List<IntRange>> = 0f to listOf(anchos.indices)
            for (n in 1..min(anchos.size, 5)) {
                val cortes = partir(anchos, n)
                val largo = cortes.maxOf { largoDe(anchos, it) }
                val xh = min(min((w - 2 * margen) / largo, h / (n * (ALTO - AIRE) + AIRE)), tope)
                if (xh > mejor.first) mejor = xh to cortes
            }
            val (xh, cortes) = mejor
            val alto = (cortes.size * (ALTO - AIRE) + AIRE) * xh
            var desde = 0f
            val filas = cortes.mapIndexed { i, r ->
                val largo = largoDe(anchos, r)
                val base = (h - alto) / 2 + (i * (ALTO - AIRE) + AIRE + ASC) * xh
                val x0 = if (cortes.size == 1) (w - largo * xh) / 2 else margen
                Fila(Pauta(x0 - desde * xh, base, xh), desde, desde + largo).also { desde += largo + ENTRE_PALABRAS }
            }
            return HojaPractica(xh, filas)
        }

        private fun largoDe(anchos: List<Float>, r: IntRange) = r.map { anchos[it] }.sum() + ENTRE_PALABRAS * (r.count() - 1)

        /** Reparte las palabras en [n] renglones seguidos dejando el más largo lo más corto posible. */
        private fun partir(anchos: List<Float>, n: Int): List<IntRange> {
            if (n <= 1) return listOf(anchos.indices)
            return (1..anchos.size - (n - 1)).map { k ->
                val primero = 0 until k
                val resto = partir(anchos.drop(k), n - 1).map { it.first + k..it.last + k }
                listOf(primero) + resto
            }.minBy { p -> p.maxOf { largoDe(anchos, it) } }
        }
    }
}
