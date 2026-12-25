package com.scribia.app

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Red convolucional pequeña que reconoce UN símbolo suelto (dígito, letra, operador…) a partir de su máscara
 * binaria. Se entrenó con las plantillas de letra de la propia app (Ian y Jorge) con muchas deformaciones, y su
 * archivo de pesos vive en assets/math/glyphnet.bin. Todo el cálculo es Kotlin puro: no necesita descargas.
 */
class ScribiaGlyphNet private constructor(
    val classes: List<String>,
    private val c1: Int,
    private val c2: Int,
    private val hidden: Int,
    private val w1: FloatArray,
    private val b1: FloatArray,
    private val w2: FloatArray,
    private val b2: FloatArray,
    private val w3: FloatArray,
    private val b3: FloatArray,
    private val w4: FloatArray,
    private val b4: FloatArray,
) {
    val classCount: Int get() = classes.size

    /** Probabilidades por clase para una máscara (true = tinta) de [w] x [h] píxeles. */
    fun predict(mask: BooleanArray, w: Int, h: Int): FloatArray = softmax(logits(fitCanvas(mask, w, h)))

    /** Probabilidades por clase para un lienzo ya preparado de 28 x 28 (ver [fitCanvas]). */
    internal fun predictCanvas(canvas: FloatArray): FloatArray = softmax(logits(canvas))

    internal fun logits(canvas: FloatArray): FloatArray {
        // conv1 3x3 (1 -> c1) + ReLU + maxpool 2
        val a1 = FloatArray(SIDE * SIDE * c1)
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val base = (y * SIDE + x) * c1
            for (o in 0 until c1) a1[base + o] = b1[o]
            for (ky in 0 until 3) {
                val yy = y + ky - 1
                if (yy < 0 || yy >= SIDE) continue
                for (kx in 0 until 3) {
                    val xx = x + kx - 1
                    if (xx < 0 || xx >= SIDE) continue
                    val v = canvas[yy * SIDE + xx]
                    if (v == 0f) continue
                    val wb = (ky * 3 + kx) * c1
                    for (o in 0 until c1) a1[base + o] += v * w1[wb + o]
                }
            }
            for (o in 0 until c1) if (a1[base + o] < 0f) a1[base + o] = 0f
        }
        val h1 = SIDE / 2
        val p1 = FloatArray(h1 * h1 * c1)
        for (y in 0 until h1) for (x in 0 until h1) for (o in 0 until c1) {
            val i00 = ((2 * y) * SIDE + 2 * x) * c1 + o
            p1[(y * h1 + x) * c1 + o] = max(max(a1[i00], a1[i00 + c1]), max(a1[i00 + SIDE * c1], a1[i00 + SIDE * c1 + c1]))
        }
        // conv2 3x3 (c1 -> c2) + ReLU + maxpool 2
        val a2 = FloatArray(h1 * h1 * c2)
        for (y in 0 until h1) for (x in 0 until h1) {
            val base = (y * h1 + x) * c2
            for (o in 0 until c2) a2[base + o] = b2[o]
            for (ky in 0 until 3) {
                val yy = y + ky - 1
                if (yy < 0 || yy >= h1) continue
                for (kx in 0 until 3) {
                    val xx = x + kx - 1
                    if (xx < 0 || xx >= h1) continue
                    val ib = (yy * h1 + xx) * c1
                    val wb = (ky * 3 + kx) * c1 * c2
                    for (i in 0 until c1) {
                        val v = p1[ib + i]
                        if (v == 0f) continue
                        val wi = wb + i * c2
                        for (o in 0 until c2) a2[base + o] += v * w2[wi + o]
                    }
                }
            }
            for (o in 0 until c2) if (a2[base + o] < 0f) a2[base + o] = 0f
        }
        val h2 = h1 / 2
        val p2 = FloatArray(h2 * h2 * c2)
        for (y in 0 until h2) for (x in 0 until h2) for (o in 0 until c2) {
            val i00 = ((2 * y) * h1 + 2 * x) * c2 + o
            p2[(y * h2 + x) * c2 + o] = max(max(a2[i00], a2[i00 + c2]), max(a2[i00 + h1 * c2], a2[i00 + h1 * c2 + c2]))
        }
        // densa oculta + ReLU
        val hid = FloatArray(hidden)
        for (j in 0 until hidden) hid[j] = b3[j]
        for (i in p2.indices) {
            val v = p2[i]
            if (v == 0f) continue
            val wb = i * hidden
            for (j in 0 until hidden) hid[j] += v * w3[wb + j]
        }
        for (j in 0 until hidden) if (hid[j] < 0f) hid[j] = 0f
        // salida
        val n = classes.size
        val out = FloatArray(n)
        for (k in 0 until n) out[k] = b4[k]
        for (j in 0 until hidden) {
            val v = hid[j]
            if (v == 0f) continue
            val wb = j * n
            for (k in 0 until n) out[k] += v * w4[wb + k]
        }
        return out
    }

    companion object {
        const val SIDE = 28
        const val FIT = 22
        private const val MAGIC = 0x474C5950

        fun load(stream: InputStream): ScribiaGlyphNet {
            DataInputStream(BufferedInputStream(stream, 1 shl 16)).use { d ->
                require(d.readInt() == MAGIC) { "Archivo de pesos no válido" }
                require(d.readInt() == 1) { "Versión de pesos no admitida" }
                val side = d.readInt()
                require(side == SIDE) { "Tamaño de entrada inesperado: $side" }
                val c1 = d.readInt()
                val c2 = d.readInt()
                val hidden = d.readInt()
                val count = d.readInt()
                val names = List(count) { d.readUTF() }
                fun floats(n: Int) = FloatArray(n).also { for (i in 0 until n) it[i] = d.readFloat() }
                val w1 = floats(9 * c1)
                val b1 = floats(c1)
                val w2 = floats(9 * c1 * c2)
                val b2 = floats(c2)
                val w3 = floats(7 * 7 * c2 * hidden)
                val b3 = floats(hidden)
                val w4 = floats(hidden * count)
                val b4 = floats(count)
                return ScribiaGlyphNet(names, c1, c2, hidden, w1, b1, w2, b2, w3, b3, w4, b4)
            }
        }

        fun softmax(logits: FloatArray): FloatArray {
            var m = Float.NEGATIVE_INFINITY
            for (v in logits) if (v > m) m = v
            var sum = 0.0
            val out = FloatArray(logits.size)
            for (i in logits.indices) {
                val e = exp((logits[i] - m).toDouble())
                out[i] = e.toFloat()
                sum += e
            }
            for (i in out.indices) out[i] = (out[i] / sum).toFloat()
            return out
        }

        /** Recorta al símbolo, lo escala a 22 px (lado mayor) conservando la proporción y lo centra en 28 x 28. */
        internal fun fitCanvas(mask: BooleanArray, w: Int, h: Int): FloatArray {
            var x0 = w
            var y0 = h
            var x1 = -1
            var y1 = -1
            for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
            val out = FloatArray(SIDE * SIDE)
            if (x1 < 0) return out
            val cw = x1 - x0 + 1
            val ch = y1 - y0 + 1
            val scale = FIT.toDouble() / max(cw, ch)
            val ow = max(1, (cw * scale).roundToInt())
            val oh = max(1, (ch * scale).roundToInt())
            val wy = axisWeights(ch, oh)
            val wx = axisWeights(cw, ow)
            // primero en vertical: tmp[oh][cw]
            val tmp = FloatArray(oh * cw)
            for (i in 0 until oh) {
                val (j0, ws) = wy[i]
                for (k in ws.indices) {
                    val wgt = ws[k]
                    val row = (y0 + j0 + k) * w + x0
                    for (x in 0 until cw) if (mask[row + x]) tmp[i * cw + x] += wgt
                }
            }
            val oy = (SIDE - oh) / 2
            val ox = (SIDE - ow) / 2
            for (i in 0 until oh) for (j in 0 until ow) {
                val (k0, ws) = wx[j]
                var s = 0f
                for (k in ws.indices) s += ws[k] * tmp[i * cw + k0 + k]
                out[(oy + i) * SIDE + ox + j] = s
            }
            return out
        }

        /** Pesos de promedio por área (igual que el entrenamiento): para cada salida, primer índice y pesos normalizados. */
        private fun axisWeights(nIn: Int, nOut: Int): Array<Pair<Int, FloatArray>> {
            val sc = nIn.toDouble() / nOut
            return Array(nOut) { i ->
                val a = i * sc
                val b = (i + 1) * sc
                val j0 = a.toInt()
                val j1 = min(nIn, Math.ceil(b).toInt())
                val ws = FloatArray(max(1, j1 - j0))
                var total = 0f
                for (j in j0 until j1) {
                    val ov = (min(b, (j + 1).toDouble()) - max(a, j.toDouble())).toFloat()
                    if (ov > 0f) {
                        ws[j - j0] = ov
                        total += ov
                    }
                }
                if (total > 0f) for (k in ws.indices) ws[k] /= total
                j0 to ws
            }
        }
    }
}
