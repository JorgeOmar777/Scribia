package com.typeflow.app.audio

import java.nio.ByteBuffer

/** El oído del reconocedor de voz, en cpp/voz.c: espectro, volumen y cambio de frecuencia. */
internal object Voz {
    const val HZ = 16000
    const val BANDAS = 80

    init { System.loadLibrary("tinta") }

    /** Cuántas columnas tiene el espectro de [muestras] muestras. */
    external fun cuadros(muestras: Int): Int

    /** Deja en [sale] (búfer directo de 80 × cuadros números) el espectro de un pedazo de sonido a 16 kHz. */
    external fun mel(pcm: FloatArray, desde: Int, n: Int, sale: ByteBuffer): Int

    /** Volumen de cada tramo de [paso] muestras. */
    external fun volumen(pcm: FloatArray, n: Int, paso: Int, sale: FloatArray): Int

    /** Muestras que hay que dejar a cada lado al cambiar de frecuencia. */
    external fun orilla(paso: Double): Int

    /** La salida k es lo que hay en la posición p0 + k · paso de la entrada. */
    external fun remuestrear(x: FloatArray, n: Int, p0: Double, paso: Double, y: FloatArray, desde: Int, m: Int)
}

/** Lleva a 16 kHz un sonido que llega por pedazos. */
internal class Remuestreador(hz: Int) {
    private val paso = hz.toDouble() / Voz.HZ
    private val orilla = Voz.orilla(paso)
    private var x = FloatArray(orilla + 65536)
    private var n = orilla                          // empieza con silencio, para que la primera muestra tenga vecinas
    private var p = orilla.toDouble()

    /** Agrega [m] muestras y devuelve lo que ya se puede calcular. */
    fun agregar(b: FloatArray, m: Int): FloatArray {
        if (n + m > x.size) x = x.copyOf(maxOf(x.size * 2, n + m))
        b.copyInto(x, n, 0, m); n += m
        return sacar(n - orilla - 1)
    }

    /** Lo que queda al terminar. */
    fun terminar(): FloatArray { val fin = n; val b = FloatArray(orilla + 2); if (n + b.size > x.size) x = x.copyOf(n + b.size); b.copyInto(x, n); n += b.size; return sacar(fin - 1) }

    private fun sacar(ultimo: Int): FloatArray {
        val k = if (ultimo < p) 0 else ((ultimo - p) / paso).toInt() + 1
        val y = FloatArray(k)
        if (k > 0) { Voz.remuestrear(x, n, p, paso, y, 0, k); p += k * paso }
        // se tira lo que ya no hace falta
        val sobra = (p.toInt() - orilla - 1).coerceIn(0, n)
        if (sobra > 0) { x.copyInto(x, 0, sobra, n); n -= sobra; p -= sobra }
        return y
    }
}
