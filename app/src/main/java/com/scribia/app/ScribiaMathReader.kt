package com.scribia.app

import android.content.Context
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lector de apuntes de cálculo: de una foto (hoja con letra manuscrita, cuadriculada, rayada o blanca) saca el
 * código que entiende la app (\frac{}{}, \sqrt{}, exponentes con ^, primas, etc.).
 *
 * 1. [ScribiaMathPageBuilder] limpia la hoja y separa la tinta en símbolos sueltos y rayas de fracción.
 * 2. [ScribiaGlyphNet] reconoce cada símbolo; el lector reparte los trazos pegados, ayuda con la frecuencia de
 *    cada letra en matemáticas y deja que los trazos parecidos de la misma hoja se pongan de acuerdo.
 * 3. [ScribiaMathLayout] decide qué es fracción, exponente, prima o renglón nuevo y escribe el código.
 *
 * Todo corre en el teléfono y es Kotlin puro: no descarga nada ni usa OpenCV.
 */
class ScribiaMathReader(private val net: ScribiaGlyphNet) {
    private val classes: List<String> = net.classes
    private val junkIndex: Int = classes.indexOf("#")
    private val prior: FloatArray = priorFor(classes)

    /** Solo para pruebas: recibe una línea por símbolo leído (clase, caja y las dos clases más probables). */
    internal var trace: ((String) -> Unit)? = null

    /** Un símbolo suelto con su máscara; puede salir de partir un trazo ancho. */
    private class Item(val x0: Int, val y0: Int, val x1: Int, val y1: Int, val mask: BooleanArray) {
        val w: Int get() = x1 - x0
        val h: Int get() = y1 - y0
    }

    /** Lee la foto. Devuelve el código del cálculo ("" si no hay nada que leer). */
    fun read(argb: IntArray, width: Int, height: Int): String = read(IntArrayPixels(argb, width, height))

    /** Igual que [read] pero leyendo la imagen fila por fila (por ejemplo, directo de un Bitmap). */
    internal fun read(pixels: MathPixels): String {
        val page = ScribiaMathPageBuilder.build(pixels) ?: return ""
        val medH = page.medianHeight
        var items = page.symbols.map { Item(it.x0, it.y0, it.x1, it.y1, page.maskOf(it)) }
        val refined = ArrayList<Item>(items.size)
        for (it in items) refined.addAll(refine(it, medH, 0))
        items = refined
        if (items.isEmpty()) return ""

        val canvases = items.map { ScribiaGlyphNet.fitCanvas(it.mask, it.w, it.h) }
        var probs = canvases.map { applyPrior(net.predictCanvas(it)) }
        if (items.size <= MAX_POOL) probs = pool(probs, canvases, items)

        val els = ArrayList<MathEl>(items.size)
        for ((i, it) in items.withIndex()) {
            val p = probs[i]
            var best = 0
            for (k in p.indices) if (p[k] > p[best]) best = k
            els.add(MathEl(it.x0.toFloat(), it.y0.toFloat(), it.x1.toFloat(), it.y1.toFloat(), MathKind.SYM, cls = classes[best].first(), id = i))
        }
        trace?.let { t ->
            for ((i, e) in els.withIndex()) {
                val top = probs[i].indices.sortedByDescending { probs[i][it] }.take(3)
                t("S$i ${e.cls} x=${e.x0.toInt()}-${e.x1.toInt()} y=${e.y0.toInt()}-${e.y1.toInt()} " + top.joinToString(" ") { "${classes[it]}:${"%.2f".format(probs[i][it])}" })
            }
        }
        val bars = page.bars.map { MathEl(it.x0.toFloat(), it.y0.toFloat(), it.x1.toFloat(), it.y1.toFloat(), MathKind.BAR) }
        return ScribiaMathLayout.toText(els, bars, medH)
    }

    // ------------------------------------------------------------------ probabilidades

    private fun applyPrior(p: FloatArray): FloatArray {
        var sum = 0f
        for (k in p.indices) {
            p[k] *= prior[k]
            sum += p[k]
        }
        if (sum > 0f) for (k in p.indices) p[k] /= sum
        return p
    }

    private fun scoreOf(p: FloatArray): Float {
        var best = 0f
        for (k in p.indices) if (k != junkIndex && p[k] > best) best = p[k]
        val pj = if (junkIndex >= 0) p[junkIndex] else 0f
        return best * (1f - pj)
    }

    private fun predict(mask: BooleanArray, w: Int, h: Int): FloatArray =
        applyPrior(net.predictCanvas(ScribiaGlyphNet.fitCanvas(mask, w, h)))

    /**
     * Los trazos parecidos de una misma hoja se ponen de acuerdo: la probabilidad de cada símbolo se mezcla con la de
     * los símbolos de forma y proporción casi iguales (la misma "x" escrita varias veces se lee igual).
     */
    private fun pool(p: List<FloatArray>, canvases: List<FloatArray>, items: List<Item>): List<FloatArray> {
        val n = p.size
        val dim = canvases[0].size
        val feats = Array(n) { i ->
            val c = canvases[i]
            var s = 0.0
            for (v in c) s += v * v
            val inv = (1.0 / (sqrt(s) + 1e-6)).toFloat()
            FloatArray(dim) { c[it] * inv }
        }
        val asp = FloatArray(n) { (items[it].w.toFloat()) / max(1, items[it].h) }
        val out = ArrayList<FloatArray>(n)
        val tau = 0.45f
        for (i in 0 until n) {
            val acc = p[i].copyOf()
            for (j in 0 until n) {
                if (j == i) continue
                if (abs(ln(asp[j] / asp[i])) > 0.35f) continue
                var d = 0f
                val fi = feats[i]
                val fj = feats[j]
                for (k in 0 until dim) {
                    val t = fi[k] - fj[k]
                    d += t * t
                }
                val w = 1f - sqrt(d) / tau
                if (w <= 0f) continue
                val pj = p[j]
                for (k in acc.indices) acc[k] += w * pj[k]
            }
            var sum = 0f
            for (v in acc) sum += v
            if (sum > 0f) for (k in acc.indices) acc[k] /= sum
            out.add(acc)
        }
        return out
    }

    // ------------------------------------------------------------------ trazos pegados

    /** Recorte ajustado a la tinta de una submáscara de columnas [c0, c1) o null si queda casi vacía. */
    private fun tightColumns(m: BooleanArray, w: Int, h: Int, c0: Int, c1: Int, ox: Int, oy: Int): Item? {
        var x0 = Int.MAX_VALUE
        var x1 = -1
        var y0 = Int.MAX_VALUE
        var y1 = -1
        for (y in 0 until h) for (x in c0 until c1) if (m[y * w + x]) {
            if (x < x0) x0 = x
            if (x > x1) x1 = x
            if (y < y0) y0 = y
            if (y > y1) y1 = y
        }
        if (x1 < 0) return null
        val tw = x1 - x0 + 1
        val th = y1 - y0 + 1
        val sub = BooleanArray(tw * th)
        for (y in 0 until th) for (x in 0 until tw) sub[y * tw + x] = m[(y0 + y) * w + (x0 + x)]
        return Item(ox + x0, oy + y0, ox + x0 + tw, oy + y0 + th, sub)
    }

    private fun inkOf(it: Item): Int {
        var s = 0
        for (v in it.mask) if (v) s++
        return s
    }

    /**
     * Si un símbolo es muy ancho o la red duda, prueba cortes verticales (los de menos tinta) y se queda con el que
     * deja dos símbolos que la red lee mucho mejor. Sirve para letras pegadas en la letra manuscrita.
     */
    private fun refine(it: Item, medH: Float, depth: Int): List<Item> {
        val p0 = predict(it.mask, it.w, it.h)
        val s0 = scoreOf(p0)
        var top = 0
        for (k in p0.indices) if (p0[k] > p0[top]) top = k
        val wide = it.w >= 1.25f * medH || (top == junkIndex && it.w >= 0.9f * medH)
        if (!wide || depth >= 2) return listOf(it)
        val w = it.w
        val h = it.h
        val cols = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (it.mask[y * w + x]) cols[x]++
        val lo = max(3, (0.18 * w).toInt())
        val hi = min(w - 3, (0.82 * w).toInt())
        if (hi < lo) return listOf(it)
        val maxCol = max(1, cols.maxOrNull() ?: 1)
        // solo los cortes de menos tinta: acota el tiempo en el teléfono
        val cand = (lo..hi).sortedBy { cols[it] }.take(MAX_CUTS)
        var best: Triple<Float, Item, Item>? = null
        var bestSa = 0f
        var bestSb = 0f
        for (c in cand) {
            val a = tightColumns(it.mask, w, h, 0, c, it.x0, it.y0) ?: continue
            val b = tightColumns(it.mask, w, h, c, w, it.x0 + c, it.y0) ?: continue
            if (a.w < 0.2f * medH || b.w < 0.2f * medH || inkOf(a) < 14 || inkOf(b) < 14) continue
            val sa = scoreOf(predict(a.mask, a.w, a.h))
            val sb = scoreOf(predict(b.mask, b.w, b.h))
            val sc = min(sa, sb) * 0.5f + 0.5f * (sa + sb) / 2f - 0.01f * cols[c] / maxCol
            if (best == null || sc > best.first) {
                best = Triple(sc, a, b)
                bestSa = sa
                bestSb = sb
            }
        }
        val chosen = best ?: return listOf(it)
        if (bestSa >= 0.45f && bestSb >= 0.45f && chosen.first >= s0 + 0.12f) {
            return refine(chosen.second, medH, depth + 1) + refine(chosen.third, medH, depth + 1)
        }
        return listOf(it)
    }

    companion object {
        private const val ASSET = "math/glyphnet.bin"
        private const val MAX_POOL = 900
        private const val MAX_CUTS = 28

        @Volatile
        private var cached: ScribiaMathReader? = null

        /** Carga la red de símbolos de los assets (una sola vez) y crea el lector. */
        fun fromAssets(context: Context): ScribiaMathReader {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val net = context.applicationContext.assets.open(ASSET).use { ScribiaGlyphNet.load(it) }
                return ScribiaMathReader(net).also { cached = it }
            }
        }

        /**
         * Frecuencia relativa de cada símbolo en apuntes de cálculo: pesa más x, y, d, +, -, = y menos las
         * letras raras (k, q, w), las mayúsculas y los signos poco usados. Desempata formas parecidas.
         */
        internal fun priorFor(classes: List<String>): FloatArray {
            val mult = mapOf(
                'x' to 1.6f, 'y' to 1.6f, 'c' to 1.2f, 'd' to 1.4f, 'n' to 1.0f, 'a' to 1.0f, 'e' to 1.0f,
                't' to 0.8f, 's' to 0.7f, 'l' to 0.9f, 'i' to 0.8f, 'f' to 0.8f, 'u' to 0.8f, 'o' to 0.6f,
                'r' to 0.7f, 'm' to 0.7f, 'p' to 0.8f, 'b' to 0.5f, 'g' to 0.4f, 'h' to 0.5f, 'k' to 0.25f,
                'q' to 0.2f, 'v' to 0.3f, 'w' to 0.25f, 'z' to 0.45f, 'j' to 0.4f,
                '+' to 1.3f, '-' to 1.3f, '=' to 1.3f, '(' to 1.2f, ')' to 1.2f, '[' to 0.4f, ']' to 0.4f,
                '{' to 0.4f, '}' to 0.4f, '<' to 0.35f, '>' to 0.35f, '|' to 0.5f, '/' to 0.6f, '×' to 0.15f,
                '÷' to 0.1f, '≠' to 0.2f, '.' to 0.8f, ',' to 0.6f, ':' to 0.4f, '\'' to 1.0f, '√' to 0.5f,
                '∫' to 0.7f, '∞' to 0.4f, 'π' to 0.5f,
            )
            return FloatArray(classes.size) { i ->
                val c = classes[i].firstOrNull() ?: ' '
                mult[c] ?: if (classes[i].length == 1 && c.isUpperCase()) 0.2f else 1.0f
            }
        }
    }
}
