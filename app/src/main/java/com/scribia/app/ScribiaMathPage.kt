package com.scribia.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Fuente de píxeles ARGB leída fila por fila (una foto grande no se copia entera a memoria). */
internal interface MathPixels {
    val width: Int
    val height: Int

    /** Copia la fila [y] (ARGB) en [out], que tiene al menos [width] casillas. */
    fun row(y: Int, out: IntArray)
}

internal class IntArrayPixels(private val argb: IntArray, override val width: Int, override val height: Int) : MathPixels {
    override fun row(y: Int, out: IntArray) {
        System.arraycopy(argb, y * width, out, 0, width)
    }
}

/** Un trozo de tinta (símbolo o raya de fracción) con su caja en píxeles de la imagen preparada. */
internal class MathBlob(
    var x0: Int,
    var y0: Int,
    var x1: Int,
    var y1: Int,
    var area: Int,
    val labels: MutableList<Int> = mutableListOf(),
) {
    val width: Int get() = x1 - x0
    val height: Int get() = y1 - y0
}

/** Resultado de preparar una foto de apuntes de cálculo: símbolos sueltos, rayas de fracción y tamaño típico. */
internal class MathPage(
    val width: Int,
    val height: Int,
    private val labels: IntArray,
    val symbols: List<MathBlob>,
    val bars: List<MathBlob>,
    val medianHeight: Float,
    val skewDegrees: Double,
) {
    /** Máscara (true = tinta) del recorte rectangular de [b]: solo los píxeles de sus propios componentes. */
    fun maskOf(b: MathBlob): BooleanArray {
        val w = b.width
        val h = b.height
        val out = BooleanArray(w * h)
        val ls = b.labels
        for (y in 0 until h) {
            val row = (b.y0 + y) * width + b.x0
            for (x in 0 until w) {
                val l = labels[row + x]
                if (l != 0 && (ls.size == 1 && ls[0] == l || ls.size > 1 && ls.contains(l))) out[y * w + x] = true
            }
        }
        return out
    }
}

/**
 * Prepara la foto de apuntes de cálculo: pasa a grises, quita el fondo (hoja, cuadrícula, sombras), endereza la
 * hoja, separa las rayas de fracción y parte la tinta en símbolos sueltos. Kotlin puro (sin OpenCV).
 */
internal object ScribiaMathPageBuilder {
    const val LONG_SIDE = 1800

    fun build(argb: IntArray, srcW: Int, srcH: Int, longSide: Int = LONG_SIDE): MathPage? {
        if (srcW < 40 || srcH < 40 || argb.size < srcW * srcH) return null
        return build(IntArrayPixels(argb, srcW, srcH), longSide)
    }

    fun build(src: MathPixels, longSide: Int = LONG_SIDE): MathPage? {
        if (src.width < 40 || src.height < 40) return null
        val (gray, w, h) = toGray(src, longSide)
        val ink = inkMap(gray, w, h)
        val thr = threshold(ink)
        var inkF = FloatArray(w * h) { ink[it].toFloat() }
        var bin = binarize(inkF, thr)
        val skew = skewAngle(bin, w, h)
        if (skew != 0.0) {
            inkF = rotate(inkF, w, h, skew)
            bin = binarize(inkF, thr)
        }
        removeRulings(bin, w, h)
        val first = label(bin, w, h)
        val comps0 = first.filter(w, h)
        val medH = medianHeight(comps0)
        val bars = findBars(bin, w, h, medH, first)
        val cut = bin.copyOf()
        for (b in bars) {
            val ya = max(0, b.y0 - 2)
            val yb = min(h - 1, b.y1 + 2)
            for (y in ya..yb) for (x in b.x0 until b.x1) cut[y * w + x] = 0
        }
        val lab = label(cut, w, h)
        val symbols = mergePieces(lab.filter(w, h).toMutableList(), medH)
        return MathPage(w, h, lab.labels, symbols, bars, medH, skew)
    }

    // ------------------------------------------------------------------ gris y fondo

    /** Gris reducido a [longSide] por promedio de área, leyendo la imagen fila por fila. */
    private fun toGray(src: MathPixels, longSide: Int): Triple<IntArray, Int, Int> {
        val w = src.width
        val h = src.height
        val row = IntArray(w)
        val sc = min(1.0, longSide.toDouble() / max(w, h))
        if (sc >= 1.0) {
            val g = IntArray(w * h)
            for (y in 0 until h) {
                src.row(y, row)
                for (x in 0 until w) g[y * w + x] = luma(row[x])
            }
            return Triple(g, w, h)
        }
        val ow = max(1, (w * sc).roundToInt())
        val oh = max(1, (h * sc).roundToInt())
        val stepX = w.toDouble() / ow
        val stepY = h.toDouble() / oh
        // pesos horizontales de cada columna de salida (solapamiento con cada píxel de entrada)
        val colStart = IntArray(ow)
        val colWeights = arrayOfNulls<FloatArray>(ow)
        for (ox in 0 until ow) {
            val a = ox * stepX
            val b = (ox + 1) * stepX
            val j0 = a.toInt()
            val j1 = min(w, ceil(b).toInt())
            val ws = FloatArray(max(1, j1 - j0))
            var total = 0f
            for (j in j0 until j1) {
                val ov = (min(b, j + 1.0) - max(a, j.toDouble())).toFloat()
                ws[j - j0] = ov
                total += ov
            }
            for (k in ws.indices) ws[k] /= total
            colStart[ox] = j0
            colWeights[ox] = ws
        }
        val acc = FloatArray(ow * oh)
        val wsum = FloatArray(oh)
        val gray = FloatArray(w)
        val hrow = FloatArray(ow)
        for (y in 0 until h) {
            src.row(y, row)
            for (x in 0 until w) gray[x] = luma(row[x]).toFloat()
            for (ox in 0 until ow) {
                val ws = colWeights[ox]!!
                val j0 = colStart[ox]
                var sum = 0f
                for (k in ws.indices) sum += ws[k] * gray[j0 + k]
                hrow[ox] = sum
            }
            val o0 = min(oh - 1, (y / stepY).toInt())
            val o1 = min(oh - 1, (((y + 1) / stepY) - 1e-9).toInt())
            for (oy in o0..o1) {
                val ov = (min((oy + 1) * stepY, y + 1.0) - max(oy * stepY, y.toDouble())).toFloat()
                if (ov <= 0f) continue
                val base = oy * ow
                for (ox in 0 until ow) acc[base + ox] += ov * hrow[ox]
                wsum[oy] += ov
            }
        }
        val out = IntArray(ow * oh)
        for (oy in 0 until oh) {
            val inv = if (wsum[oy] > 0f) 1f / wsum[oy] else 0f
            for (ox in 0 until ow) out[oy * ow + ox] = (acc[oy * ow + ox] * inv).roundToInt().coerceIn(0, 255)
        }
        return Triple(out, ow, oh)
    }

    private fun luma(p: Int): Int {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return (299 * r + 587 * g + 114 * b + 500) / 1000
    }

    /** tinta = fondo estimado (cierre de grises con ventana cuadrada) menos gris; 0 donde no hay tinta. */
    private fun inkMap(gray: IntArray, w: Int, h: Int): IntArray {
        val win = max(15, (0.014 * max(w, h)).toInt()) or 1
        val r = win / 2
        val dil = IntArray(w * h)
        val tmp = IntArray(w * h)
        val dq = IntArray(max(w, h) + 1)
        for (y in 0 until h) slide(gray, tmp, y * w, 1, w, r, true, dq)
        for (x in 0 until w) slide(tmp, dil, x, w, h, r, true, dq)
        for (y in 0 until h) slide(dil, tmp, y * w, 1, w, r, false, dq)
        val bg = IntArray(w * h)
        for (x in 0 until w) slide(tmp, bg, x, w, h, r, false, dq)
        return IntArray(w * h) { max(0, bg[it] - gray[it]) }
    }

    /** Máximo (o mínimo) deslizante de ventana 2r+1 sobre una línea con paso [stride]; los bordes ignoran lo de fuera. */
    private fun slide(src: IntArray, dst: IntArray, off: Int, stride: Int, n: Int, r: Int, isMax: Boolean, dq: IntArray) {
        var head = 0
        var tail = 0
        var next = 0
        for (i in 0 until n) {
            val hi = min(n - 1, i + r)
            while (next <= hi) {
                val v = src[off + next * stride]
                if (isMax) {
                    while (tail > head && src[off + dq[tail - 1] * stride] <= v) tail--
                } else {
                    while (tail > head && src[off + dq[tail - 1] * stride] >= v) tail--
                }
                dq[tail++] = next
                next++
            }
            val lo = i - r
            while (dq[head] < lo) head++
            dst[off + i * stride] = src[off + dq[head] * stride]
        }
    }

    /**
     * Umbral de tinta por Otsu sobre los valores de tinta >= 10: separa el bolígrafo de la cuadrícula, las rayas y las
     * sombras de la hoja (que pasan de 10 pero quedan por debajo del trazo de la pluma).
     */
    private fun threshold(ink: IntArray): Float {
        val hist = DoubleArray(256)
        for (v in ink) hist[min(255, v)] += 1.0
        for (i in 0 until 10) hist[i] = 0.0
        var total = 0.0
        for (v in hist) total += v
        if (total < 500) return 22f
        var mt = 0.0
        for (i in 0 until 256) mt += i * hist[i] / total
        var w0 = 0.0
        var mu = 0.0
        val score = DoubleArray(256)
        var best = -1.0
        for (t in 0 until 256) {
            val pr = hist[t] / total
            w0 += pr
            mu += pr * t
            val d = mt * w0 - mu
            score[t] = d * d / (w0 * (1 - w0) + 1e-12)
            if (score[t] > best) best = score[t]
        }
        // con dos grupos de tinta muy separados todos los cortes intermedios valen igual: se toma el centro de la meseta
        var first = -1
        var last = 0
        for (t in 0 until 256) if (score[t] >= best * (1 - 1e-9)) {
            if (first < 0) first = t
            last = t
        }
        val cut = (first + last) / 2.0
        return min(120.0, max(22.0, 0.9 * (cut + 0.5))).toFloat()
    }

    private fun binarize(ink: FloatArray, thr: Float): ByteArray = ByteArray(ink.size) { if (ink[it] > thr) 1 else 0 }

    // ------------------------------------------------------------------ enderezar

    private fun skewAngle(bin: ByteArray, w: Int, h: Int, maxDeg: Double = 6.0, step: Double = 0.5): Double {
        var count = 0
        for (y in 0 until h step 2) for (x in 0 until w step 2) if (bin[y * w + x].toInt() != 0) count++
        if (count < 200) return 0.0
        val xs = IntArray(count)
        val ys = IntArray(count)
        var i = 0
        for (y in 0 until h step 2) for (x in 0 until w step 2) if (bin[y * w + x].toInt() != 0) {
            xs[i] = x / 2
            ys[i] = y / 2
            i++
        }
        var bestScore = 0.0
        var bestAngle = 0.0
        var zeroScore = 0.0
        val steps = Math.round(2 * maxDeg / step).toInt()
        for (s in 0..steps) {
            val a = -maxDeg + s * step
            val t = Math.toRadians(a)
            val c = cos(t)
            val sn = sin(t)
            var mn = Double.MAX_VALUE
            var mx = -Double.MAX_VALUE
            val yr = DoubleArray(count)
            for (k in 0 until count) {
                val v = ys[k] * c - xs[k] * sn
                yr[k] = v
                if (v < mn) mn = v
                if (v > mx) mx = v
            }
            val hist = IntArray(((mx - mn) / 2).toInt() + 2)
            for (k in 0 until count) hist[floor((yr[k] - mn) / 2).toInt()]++
            var score = 0.0
            for (v in hist) score += v.toDouble() * v
            if (abs(a) < 1e-9) zeroScore = score
            if (score > bestScore) {
                bestScore = score
                bestAngle = a
            }
        }
        return if (bestScore < 1.03 * zeroScore) 0.0 else bestAngle
    }

    private fun rotate(src: FloatArray, w: Int, h: Int, deg: Double): FloatArray {
        val t = Math.toRadians(deg)
        val al = cos(t)
        val be = sin(t)
        val cx = w / 2.0
        val cy = h / 2.0
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - cx
            val dy = y - cy
            val sx = al * dx - be * dy + cx
            val sy = be * dx + al * dy + cy
            val x0 = floor(sx).toInt()
            val y0 = floor(sy).toInt()
            if (x0 < -1 || y0 < -1 || x0 >= w || y0 >= h) continue
            val fx = (sx - x0).toFloat()
            val fy = (sy - y0).toFloat()
            fun at(xx: Int, yy: Int): Float = if (xx < 0 || yy < 0 || xx >= w || yy >= h) 0f else src[yy * w + xx]
            val top = at(x0, y0) * (1 - fx) + at(x0 + 1, y0) * fx
            val bot = at(x0, y0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1) * fx
            out[y * w + x] = top * (1 - fy) + bot * fy
        }
        return out
    }

    /** Quita rayas de cuaderno o cuadrícula que hayan pasado el umbral: tiras casi tan largas como la hoja. */
    private fun removeRulings(bin: ByteArray, w: Int, h: Int) {
        val minRunX = (0.30 * w).toInt()
        for (y in 0 until h) {
            var x = 0
            while (x < w) {
                if (bin[y * w + x].toInt() == 0) { x++; continue }
                var e = x
                while (e < w && bin[y * w + e].toInt() != 0) e++
                if (e - x >= minRunX) for (k in x until e) bin[y * w + k] = 0
                x = e
            }
        }
        val minRunY = (0.30 * h).toInt()
        for (x in 0 until w) {
            var y = 0
            while (y < h) {
                if (bin[y * w + x].toInt() == 0) { y++; continue }
                var e = y
                while (e < h && bin[e * w + x].toInt() != 0) e++
                if (e - y >= minRunY) for (k in y until e) bin[k * w + x] = 0
                y = e
            }
        }
    }

    // ------------------------------------------------------------------ componentes

    private class Labeling(val labels: IntArray, val count: Int, val x0: IntArray, val y0: IntArray, val x1: IntArray, val y1: IntArray, val area: IntArray) {
        /** Componentes que valen como símbolo (sin motas ni manchas gigantes), con etiqueta propia. */
        fun filter(w: Int, h: Int): List<MathBlob> {
            val res = ArrayList<MathBlob>()
            for (i in 1..count) {
                val bw = x1[i] - x0[i]
                val bh = y1[i] - y0[i]
                if (area[i] < 14 || bw > 0.5 * w || bh > 0.5 * h || area[i] > 0.02 * w * h) continue
                res.add(MathBlob(x0[i], y0[i], x1[i], y1[i], area[i], mutableListOf(i)))
            }
            return res
        }
    }

    private fun label(bin: ByteArray, w: Int, h: Int): Labeling {
        val lab = IntArray(w * h)
        var cap = 1024
        var x0 = IntArray(cap)
        var y0 = IntArray(cap)
        var x1 = IntArray(cap)
        var y1 = IntArray(cap)
        var area = IntArray(cap)
        var n = 0
        val stack = IntArray(w * h)
        for (start in 0 until w * h) {
            if (bin[start].toInt() == 0 || lab[start] != 0) continue
            n++
            if (n >= cap) {
                cap *= 2
                x0 = x0.copyOf(cap); y0 = y0.copyOf(cap); x1 = x1.copyOf(cap); y1 = y1.copyOf(cap); area = area.copyOf(cap)
            }
            var sp = 0
            stack[sp++] = start
            lab[start] = n
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            var a = 0
            while (sp > 0) {
                val p = stack[--sp]
                val px = p % w
                val py = p / w
                a++
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py
                for (dy in -1..1) {
                    val ny = py + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = px + dx
                        if (nx < 0 || nx >= w) continue
                        val q = ny * w + nx
                        if (bin[q].toInt() != 0 && lab[q] == 0) {
                            lab[q] = n
                            stack[sp++] = q
                        }
                    }
                }
            }
            x0[n] = minX; y0[n] = minY; x1[n] = maxX + 1; y1[n] = maxY + 1; area[n] = a
        }
        return Labeling(lab, n, x0, y0, x1, y1, area)
    }

    private fun medianHeight(comps: List<MathBlob>): Float {
        val hs = comps.filter { it.area >= 70 }.map { it.height }.sorted()
        if (hs.isEmpty()) return 20f
        val n = hs.size
        return if (n % 2 == 1) hs[n / 2].toFloat() else (hs[n / 2 - 1] + hs[n / 2]) / 2f
    }

    // ------------------------------------------------------------------ rayas de fracción

    private fun findBars(bin: ByteArray, w: Int, h: Int, medH: Float, first: Labeling): List<MathBlob> {
        val minLen = max(18, (1.5f * medH).roundToInt())
        val op = ByteArray(w * h)
        for (y in 0 until h) {
            var x = 0
            while (x < w) {
                if (bin[y * w + x].toInt() == 0) { x++; continue }
                var e = x
                while (e < w && bin[y * w + e].toInt() != 0) e++
                if (e - x >= minLen) for (k in x until e) op[y * w + k] = 1
                x = e
            }
        }
        // dilatación vertical de ±2 filas, y quedarse solo con tinta real
        val grown = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            if (bin[y * w + x].toInt() == 0) continue
            var hit = false
            for (dy in -2..2) {
                val yy = y + dy
                if (yy in 0 until h && op[yy * w + x].toInt() != 0) { hit = true; break }
            }
            if (hit) grown[y * w + x] = 1
        }
        val lab = label(grown, w, h)
        val bars = ArrayList<MathBlob>()
        for (i in 1..lab.count) {
            val bw = lab.x1[i] - lab.x0[i]
            val bh = lab.y1[i] - lab.y0[i]
            if (bw < minLen || bh > 0.45 * bw || bh < 3) continue
            // un "+" largo no es raya de fracción: su componente entera es casi cuadrada y la raya la cruza por el centro
            val cxm = lab.x0[i] + bw / 2
            val cym = lab.y0[i] + bh / 2
            val comp = first.labels[cym * w + cxm]
            if (comp > 0) {
                val cw = first.x1[comp] - first.x0[comp]
                val ch = first.y1[comp] - first.y0[comp]
                val ratio = cw.toDouble() / max(1, ch)
                val square = ratio in 0.85..1.18 && first.area[comp] <= 2.15 * lab.area[i]
                val centered = abs((lab.x0[i] + bw / 2.0) - (first.x0[comp] + cw / 2.0)) <= 0.2 * cw &&
                    abs((lab.y0[i] + bh / 2.0) - (first.y0[comp] + ch / 2.0)) <= 0.2 * ch && bw >= 0.75 * cw
                if (square && centered) continue
            }
            bars.add(MathBlob(lab.x0[i], lab.y0[i], lab.x1[i], lab.y1[i], lab.area[i]))
        }
        return bars
    }

    // ------------------------------------------------------------------ unir trozos de un mismo símbolo

    private fun mergePieces(comps: MutableList<MathBlob>, medH: Float): List<MathBlob> {
        fun tiny(c: MathBlob) = c.height <= 0.45f * medH && c.width <= 0.6f * medH
        fun flat(c: MathBlob) = c.width >= 0.35f * medH && c.height <= 0.5f * medH && c.width >= 1.6f * c.height
        fun touching(a: MathBlob, b: MathBlob, tol: Int = 2) =
            !(a.x1 + tol < b.x0 || b.x1 + tol < a.x0 || a.y1 + tol < b.y0 || b.y1 + tol < a.y0)
        var changed = true
        while (changed) {
            changed = false
            comps.sortBy { it.x0 }
            loop@ for (i in comps.indices) {
                for (j in i + 1 until comps.size) {
                    var a = comps[i]
                    var b = comps[j]
                    // ordenados por x0: los siguientes empiezan aún más a la derecha (se tolera 2 px de contacto)
                    if (b.x0 - a.x1 > 2) break
                    if (a.y0 > b.y0) { val t = a; a = b; b = t }
                    val ox = min(a.x1, b.x1) - max(a.x0, b.x0)
                    val gap = b.y0 - a.y1
                    val wmin = min(a.width, b.width)
                    val uw = max(a.x1, b.x1) - min(a.x0, b.x0)
                    val uh = max(a.y1, b.y1) - min(a.y0, b.y0)
                    val ok = when {
                        // "="
                        flat(a) && flat(b) && ox >= 0.5f * wmin && gap <= 0.6f * medH -> true
                        // punto de i / j
                        tiny(a) && ox >= 0.3f * max(1, wmin) && gap <= 0.6f * medH && b.height > 0.45f * medH && !tiny(b) -> true
                        // ":"
                        tiny(a) && tiny(b) && ox >= 0.4f * max(1, wmin) && gap <= 0.9f * medH -> true
                        // trozos de un mismo número o letra
                        ox >= 0.6f * wmin && gap <= 0.25f * medH && uw <= 1.15f * medH && uh <= 1.7f * medH && !(flat(a) && flat(b)) -> true
                        // base de un 2 separada de su curva
                        ox >= 0.6f * wmin && gap <= 0.35f * medH && uw <= 1.15f * medH && uh <= 1.4f * medH &&
                            (b.height <= 0.5f * medH && b.width >= 0.5f * a.width) && !flat(a) -> true
                        // cola diminuta pegada por debajo
                        !tiny(a) && tiny(b) && touching(a, b) && (b.y0 + b.y1) / 2f > (a.y0 + a.y1) / 2f &&
                            uw <= 1.3f * medH && uh <= 1.7f * medH -> true
                        else -> false
                    }
                    if (ok) {
                        val m = MathBlob(
                            min(a.x0, b.x0), min(a.y0, b.y0), max(a.x1, b.x1), max(a.y1, b.y1),
                            a.area + b.area, (a.labels + b.labels).toMutableList(),
                        )
                        comps.remove(a)
                        comps.remove(b)
                        comps.add(m)
                        changed = true
                        break@loop
                    }
                }
            }
        }
        return comps
    }
}
