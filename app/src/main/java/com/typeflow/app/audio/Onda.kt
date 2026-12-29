package com.typeflow.app.audio

import java.io.File

/** El contorno de una grabación: su volumen veinte veces por segundo, un byte cada uno. Con esto se dibuja la onda sin volver a abrir el sonido. */
internal object Onda {
    const val POR_SEGUNDO = 20

    fun byte(pico: Float): Byte = (kotlin.math.sqrt(pico.coerceIn(0f, 1f)) * 255).toInt().toByte()

    /** [n] barras de 0 a 1 que resumen la grabación completa. */
    fun barras(f: File, n: Int): FloatArray? {
        if (!f.isFile || f.length() == 0L) return null
        return barras(f.readBytes(), n)
    }

    fun barras(b: ByteArray, n: Int): FloatArray {
        val s = FloatArray(n) { i ->
            val a = (i.toLong() * b.size / n).toInt(); val z = ((i + 1L) * b.size / n).toInt().coerceIn(a + 1, maxOf(a + 1, b.size))
            var m = 0
            for (j in a until minOf(z, b.size)) m = maxOf(m, b[j].toInt() and 0xFF)
            m / 255f
        }
        // una clase grabada desde el fondo del salón se oye bajito: la onda se ajusta a lo más alto que hubo
        val m = s.max().coerceAtLeast(0.12f)
        return FloatArray(n) { s[it] / m }
    }
}
