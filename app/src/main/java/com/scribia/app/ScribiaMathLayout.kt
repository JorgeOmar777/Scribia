package com.scribia.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

internal enum class MathKind { SYM, BAR, FRAC, SQRT }

/**
 * Elemento de una página de cálculo ya reconocido: un símbolo suelto, una raya de fracción o un grupo
 * (fracción con su numerador y denominador, o raíz con su radicando). Las cajas están en píxeles de la página.
 */
internal class MathEl(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val kind: MathKind,
    var cls: Char = '\u0000',
    val num: MutableList<MathEl> = mutableListOf(),
    val den: MutableList<MathEl> = mutableListOf(),
    val bar: MathEl? = null,
    val id: Int = -1,
) {
    val w: Float get() = x1 - x0
    val h: Float get() = y1 - y0
    val cx: Float get() = (x0 + x1) / 2f

    /** Centro vertical; en una fracción es el de su raya, para que quede en el renglón de su signo igual. */
    val cy: Float get() = if (kind == MathKind.FRAC && bar != null) (bar.y0 + bar.y1) / 2f else (y0 + y1) / 2f
    val isSym: Boolean get() = kind == MathKind.SYM
    val isOp: Boolean get() = kind == MathKind.SYM && cls in ScribiaMathLayout.OPS
}

/** Una línea de resultado con su posición vertical en la página. */
internal class MathLine(val top: Float, val bottom: Float, val text: String)

/**
 * Convierte los símbolos reconocidos (con su posición) en el código de la app: renglones, fracciones, raíces,
 * exponentes, subíndices y primas, con espacios alrededor de los operadores. Kotlin puro, sin imágenes.
 */
internal object ScribiaMathLayout {
    const val OPS = "+-=×÷≠<>"
    private const val STOP_RUN = "=<>≠"
    private const val PRIME_LIKE = "'#|1l,.:-/"
    private const val DESC_CLS = "gjpqy,;"
    private const val PAREN_CLS = "()[]{}|/∫"
    private const val JUNKY = "1l|-'.,#/"
    private const val TWINS = "ckopsuvwxz"

    private val FUNCTION_WORDS = Regex(
        "(?<![A-Za-z\\\\])(sin|cos|tan|cot|sec|csc|ln|log|lim)(?=\\(|\\^|_|\\{| ?[0-9\\\\(]| [A-Za-z](?![A-Za-z]))",
    )

    fun toText(items: List<MathEl>, bars: List<MathEl>, medH: Float): String {
        val lines = toLines(items, bars, medH)
        val sb = StringBuilder()
        var prev: MathLine? = null
        for (l in lines) {
            if (prev != null) {
                sb.append('\n')
                // un renglón en blanco entre bloques separados por un hueco claro
                if (l.top - prev.bottom >= 2.6f * medH) sb.append('\n')
            }
            sb.append(l.text)
            prev = l
        }
        return sb.toString()
    }

    fun toLines(input: List<MathEl>, bars: List<MathEl>, medH: Float): List<MathLine> {
        var items = dropJunk(input, medH)
        val frac = buildFractions(items, bars, medH)
        items = frac.first
        val sq = buildSqrts(items, frac.second, medH)
        items = sq.first
        val lines = ArrayList<MathLine>()
        for (row in clusterRows(items, medH)) {
            val r = row.sortedBy { it.x0 }
            if (r.size <= 4 && r.all { it.isSym && it.cls in JUNKY } && r.maxOf { it.h } <= 1.3f * medH && !(r.size == 2 && r[0].cls == '-' && r[1].cls == '1')) continue
            fixNumbering(r, medH)
            repairParensAll(r, medH)
            capitalize(r, medH)
            var s = emit(r, medH).replace(Regex(" {2,}"), " ").trim()
            s = s.replace(Regex("^(\\d+\\))(?=\\S)"), "$1 ")
            s = FUNCTION_WORDS.replace(s) { "\\" + it.value }
            if (s.isBlank()) continue
            lines.add(MathLine(r.minOf { it.y0 }, r.maxOf { it.y1 }, s))
        }
        return lines.sortedBy { it.top }
    }

    // ------------------------------------------------------------------ basura

    private fun dropJunk(items: List<MathEl>, medH: Float): List<MathEl> {
        val keep = ArrayList<MathEl>()
        for (e in items) {
            if (e.isSym && e.cls == '#' && looksLikePlus(e, items, medH)) {
                e.cls = '+'
                keep.add(e)
                continue
            }
            if (e.isSym && e.cls == '#') {
                val big = !(e.h <= 1.0f * medH && e.w <= 1.05f * medH)
                val near = items.any { l ->
                    l !== e && l.isSym && l.cls != '#' && (e.x0 - l.x1) >= 0f && (e.x0 - l.x1) <= 0.9f * medH && l.cy > e.cy - 0.1f * l.h
                }
                if (big || !near) continue
            }
            keep.add(e)
        }
        return keep
    }

    /**
     * Sentido común: un garabato del tamaño de un "+" entre dos operandos del mismo renglón, que la red no reconoce
     * como nada, es casi seguro el "+" de una suma.
     */
    private fun looksLikePlus(e: MathEl, items: List<MathEl>, medH: Float): Boolean {
        if (e.w < 0.7f * medH || e.h < 0.7f * medH || e.w > 1.8f * medH || e.h > 1.8f * medH) return false
        fun operand(x: MathEl) = x.kind != MathKind.BAR && !x.isOp && !(x.isSym && x.cls in "#'.,")
        val sameRow = items.filter { it !== e && it.kind != MathKind.BAR && abs(it.cy - e.cy) <= 0.7f * medH }
        val left = sameRow.filter { it.x1 <= e.x0 + 0.3f * medH }.maxByOrNull { it.x1 }
        val right = sameRow.filter { it.x0 >= e.x1 - 0.3f * medH }.minByOrNull { it.x0 }
        return left != null && right != null && operand(left) && operand(right) &&
            e.x0 - left.x1 <= 1.6f * medH && right.x0 - e.x1 <= 1.6f * medH
    }

    // ------------------------------------------------------------------ fracciones y raíces

    private fun union(es: List<MathEl>): FloatArray = floatArrayOf(
        es.minOf { it.x0 }, es.minOf { it.y0 }, es.maxOf { it.x1 }, es.maxOf { it.y1 },
    )

    /** Elementos del numerador (arriba) o denominador, creciendo en vertical y en horizontal desde la raya. */
    private fun sideGroup(items: List<MathEl>, bar: MathEl, medH: Float, up: Boolean): MutableList<MathEl> {
        val cx0 = bar.x0 - 0.35f * medH
        val cx1 = bar.x1 + 0.35f * medH
        fun sideOk(e: MathEl): Boolean = if (up) {
            e.y1 <= bar.y0 + 0.45f * medH && e.y0 >= bar.y0 - 3.4f * medH
        } else {
            e.y0 >= bar.y1 - 0.45f * medH && e.y1 <= bar.y1 + 3.4f * medH
        }
        val seed = items.filter { it.cx in cx0..cx1 && sideOk(it) }
            .let { if (up) it.sortedBy { e -> -e.y1 } else it.sortedBy { e -> e.y0 } }
        val grp = ArrayList<MathEl>()
        var cur = if (up) bar.y0 else bar.y1
        for (e in seed) {
            if (up) {
                if (e.y1 >= cur - 0.9f * medH) { grp.add(e); cur = min(cur, e.y0) }
            } else {
                if (e.y0 <= cur + 0.9f * medH) { grp.add(e); cur = max(cur, e.y1) }
            }
        }
        if (grp.isEmpty()) return grp
        var changed = true
        while (changed) {
            changed = false
            val gx0 = grp.minOf { it.x0 }
            val gx1 = grp.maxOf { it.x1 }
            val gy0 = grp.minOf { it.y0 }
            val gy1 = grp.maxOf { it.y1 }
            for (e in items) {
                if (grp.any { it === e } || !sideOk(e)) continue
                val gap = max(max(gx0 - e.x1, e.x0 - gx1), 0f)
                val ov = min(gy1, e.y1) - max(gy0, e.y0)
                if (gap <= 0.7f * medH && ov >= 0.4f * min(gy1 - gy0, e.h) &&
                    !(e.isSym && e.cls in STOP_RUN) && !belongsLeft(e, items, grp, medH)
                ) {
                    grp.add(e)
                    changed = true
                }
            }
        }
        return grp
    }

    /** [e] es exponente o subíndice de algo que queda a su izquierda fuera del grupo: no es parte de la fracción. */
    private fun belongsLeft(e: MathEl, items: List<MathEl>, grp: List<MathEl>, medH: Float): Boolean {
        if (!e.isSym || e.isOp) return false
        for (l in items) {
            if (l === e || grp.any { it === l } || l.kind == MathKind.BAR) continue
            if (l.x1 <= e.x0 + 2 && e.x0 - l.x1 <= 0.5f * medH && levelVsBase(e, l, medH) == 1 && l.cy > e.cy) return true
        }
        return false
    }

    private fun buildFractions(input: List<MathEl>, bars: List<MathEl>, medH: Float): Pair<MutableList<MathEl>, MutableList<MathEl>> {
        var items = input.toMutableList()
        val leftover = ArrayList<MathEl>()
        fun real(g: List<MathEl>) = g.any { it.kind == MathKind.FRAC || (it.isSym && it.cls !in "'.,#-") }
        for (bar in bars.sortedBy { it.x1 - it.x0 }) {
            val num = sideGroup(items, bar, medH, true)
            val den = sideGroup(items.filter { e -> num.none { it === e } }, bar, medH, false)
            if (num.isEmpty() || den.isEmpty() || !real(num) || !real(den)) {
                leftover.add(bar)
                continue
            }
            val u = union(num + den + bar)
            val f = MathEl(u[0], u[1], u[2], u[3], MathKind.FRAC, num = num, den = den, bar = bar)
            items = (items.filter { e -> num.none { it === e } && den.none { it === e } } + f).toMutableList()
        }
        return items to leftover
    }

    /** Une cada raíz con su radicando: lo que queda bajo su raya superior o, si no hay, los elementos pegados a ella. */
    private fun buildSqrts(input: List<MathEl>, leftIn: List<MathEl>, medH: Float): Pair<MutableList<MathEl>, MutableList<MathEl>> {
        var items = input.toMutableList()
        var left = leftIn.toMutableList()
        for (r in items.filter { it.isSym && it.cls == '√' }) {
            if (items.none { it === r }) continue
            val rest = items.filter { it !== r && it.x0 >= r.x1 - 0.3f * medH && abs(it.cy - r.cy) <= 0.9f * max(r.h, medH) }
                .sortedBy { it.x0 }
            val vin = left.filter { b ->
                b.x0 >= r.x1 - 0.4f * medH && b.x0 <= r.x1 + 0.8f * medH && b.cy <= r.y0 + 0.45f * r.h && b.cy >= r.y0 - 0.7f * medH
            }
            val grp = ArrayList<MathEl>()
            var consumed: List<MathEl> = emptyList()
            if (vin.isNotEmpty()) {
                val b = vin[0]
                left = left.filter { it !== b }.toMutableList()
                // restos planos de la raya superior (trazos finos sueltos al cortarla) no son parte del radicando
                consumed = rest.filter { e ->
                    e.isSym && e.cls in "-#'.,|/_" && e.w >= 1.8f * e.h && abs(e.cy - b.cy) <= 0.7f * medH &&
                        b.x0 - 0.3f * medH <= e.cx && e.cx <= b.x1 + 0.3f * medH
                }
                grp.addAll(rest.filter { e ->
                    b.x0 - 0.3f * medH <= e.cx && e.cx <= b.x1 + 0.3f * medH && e.cy >= b.cy && consumed.none { it === e }
                })
            } else {
                // la raya superior escrita a mano suele quedar en trozos planos pegados a la raíz
                val flat = rest.filter { it.isSym && it.cls in "-#'.,|/_" && it.w >= 1.8f * it.h && it.cy <= r.y0 + 0.45f * r.h && it.cy >= r.y0 - 0.7f * medH }
                val chain = ArrayList<MathEl>()
                var edge = r.x1
                for (f in flat) {
                    if (f.x0 - edge > 0.5f * medH) break
                    chain.add(f)
                    edge = max(edge, f.x1)
                }
                if (chain.isNotEmpty()) {
                    val vx0 = chain.minOf { it.x0 }
                    val vx1 = chain.maxOf { it.x1 }
                    val vy = chain.map { it.cy }.average().toFloat()
                    consumed = chain
                    grp.addAll(rest.filter { e -> chain.none { it === e } && vx0 - 0.3f * medH <= e.cx && e.cx <= vx1 + 0.3f * medH && e.cy >= vy })
                } else {
                    var last = r
                    for (e in rest) {
                        if (e.x0 - last.x1 > 0.6f * medH || e.isOp) break
                        grp.add(e)
                        last = e
                    }
                }
            }
            if (grp.isEmpty()) continue
            val u = union(grp + r)
            val f = MathEl(u[0], u[1], u[2], u[3], MathKind.SQRT, num = grp, bar = r, id = r.id)
            items = (items.filter { e -> e !== r && grp.none { it === e } && consumed.none { it === e } } + f).toMutableList()
        }
        // una raíz sin radicando no se puede escribir: se descarta
        items = items.filter { !(it.isSym && it.cls == '√') }.toMutableList()
        return items to left
    }

    private fun clusterRows(items: List<MathEl>, medH: Float, gap: Float = 1.0f): List<List<MathEl>> {
        val rows = ArrayList<MutableList<MathEl>>()
        for (e in items.sortedBy { it.cy }) {
            val last = rows.lastOrNull()
            if (last != null && e.cy - last.last().cy <= gap * medH) last.add(e) else rows.add(mutableListOf(e))
        }
        return rows
    }

    // ------------------------------------------------------------------ niveles respecto a la base

    /** Cuántas primas (') forma [e] pegada a [base]; 0 si no es una marca elevada y pequeña. */
    private fun primeLike(e: MathEl, base: MathEl, medH: Float, prev: MathEl?): Int {
        if (!e.isSym || e.cls !in PRIME_LIKE) return 0
        if (e.h > (if (e.cls == '\'') 1.3f else 1.0f) * medH || e.w > 1.05f * medH) return 0
        val ref = prev ?: base
        if (e.x0 - ref.x1 > 0.9f * medH) return 0
        if (e.w > 3f * e.h) return 0
        if (e.cy <= base.cy - 0.1f * base.h && e.cls != '-' && e.cls != '/') {
            return if (e.w > 0.5f * e.h) min(4, max(1, round(e.w / (0.5f * max(1f, e.h))).toInt())) else 1
        }
        return 0
    }

    private fun effY1(b: MathEl): Float = when {
        !b.isSym -> b.y1
        b.cls in DESC_CLS -> b.y1 - 0.27f * b.h
        b.cls in PAREN_CLS -> b.y1 - 0.10f * b.h
        else -> b.y1
    }

    /** +1 exponente, -1 subíndice, 0 normal, según la caja de la base (la letra o paréntesis anterior). */
    private fun levelVsBase(e: MathEl, base: MathEl?, medH: Float): Int {
        if (base == null) return 0
        if (e.isSym && e.cls in STOP_RUN) return 0
        val by1 = effY1(base)
        val bh = max(1f, by1 - base.y0)
        if (e.isOp) return 0
        if (e.h > 1.35f * max(bh, 0.9f * medH)) return 0
        val lim = if (base.isSym && base.cls in PAREN_CLS) 0.32f else 0.40f
        if (e.cy <= base.y0 + lim * bh && e.y1 <= by1 - 0.22f * bh && e.h <= 1.25f * max(bh, medH)) return 1
        if (e.cy >= by1 && e.y1 >= by1 + 0.15f * bh && e.h <= 0.85f * max(bh, 0.8f * medH)) return -1
        return 0
    }

    /** Un + o - justo después de la base abre un exponente solo si lo que sigue es un exponente. */
    private fun opStartsRun(items: List<MathEl>, i: Int, base: MathEl, medH: Float): Int {
        val e = items[i]
        if (!e.isOp || e.cls !in "+-" || i + 1 >= items.size) return 0
        val n2 = items[i + 1]
        if (n2.isOp || n2.x0 - e.x1 > 0.5f * medH || e.x0 - base.x1 > 0.6f * medH) return 0
        val by1 = effY1(base)
        return if (e.cy <= by1 - 0.35f * max(1f, by1 - base.y0)) levelVsBase(n2, base, medH) else 0
    }

    private fun continuesRun(items: List<MathEl>, j: Int, run: List<MathEl>, base: MathEl, lvl: Int, medH: Float): Boolean {
        val nx = items[j]
        val last = run.last()
        if (nx.isSym && nx.cls in STOP_RUN) return false
        if (nx.x0 - last.x1 > 0.65f * medH) return false
        val hrun = run.maxOf { it.h }
        if (nx.h > 1.5f * max(hrun, medH)) return false
        if (nx.isSym && nx.cls == '(' && nx.h > 1.2f * medH) return false
        if (nx.isOp) {
            if (j + 1 >= items.size) return false
            val n2 = items[j + 1]
            if (n2.isOp || n2.x0 - nx.x1 > 0.5f * medH) return false
            return levelVsBase(n2, base, medH) == lvl
        }
        val bh = max(1f, effY1(base) - base.y0)
        return if (lvl > 0) nx.cy <= base.y0 + 0.58f * bh else nx.cy >= effY1(base) - 0.3f * bh
    }

    private fun adjGap(e: MathEl, prev: MathEl?, medH: Float): Boolean = prev == null || e.x0 - prev.x1 <= 0.7f * medH

    // ------------------------------------------------------------------ escritura del código

    private fun emit(input: List<MathEl>, medH: Float): String {
        val items = input.sortedBy { it.x0 }
        val n = items.size
        val out = ArrayList<String>()
        var i = 0
        var base: MathEl? = null
        var prev: MathEl? = null
        var baseOut = -1
        var primePrev = false
        while (i < n) {
            val e = items[i]
            val b = base
            val k = if (b != null) primeLike(e, b, medH, if (primePrev) prev else null) else 0
            if (k > 0) {
                out.add("'".repeat(k))
                prev = e
                primePrev = true
                i++
                continue
            }
            primePrev = false
            if (b != null && adjGap(e, prev, medH)) {
                val lvl = if (e.isOp) opStartsRun(items, i, b, medH) else levelVsBase(e, b, medH)
                if (lvl != 0) {
                    val run = mutableListOf(e)
                    var j = i + 1
                    while (j < n && continuesRun(items, j, run, b, lvl, medH)) {
                        if (items[j].isOp) {
                            run.add(items[j])
                            run.add(items[j + 1])
                            j += 2
                        } else {
                            run.add(items[j])
                            j++
                        }
                    }
                    val inner = emit(run, medH).trim()
                    if (b.isSym && b.cls == 'c' && lvl > 0 && baseOut >= 0 && out[baseOut] == "c") out[baseOut] = "e"
                    val single = inner.length == 1 && (inner[0] in 'a'..'z' || inner[0] in 'A'..'Z' || inner[0] in '0'..'9')
                    out.add((if (lvl > 0) "^" else "_") + if (single) inner else "{$inner}")
                    prev = run.last()
                    i = j
                    continue
                }
            }
            if (e.isSym && e.cls == '\'' && base == null) {
                i++
                continue
            }
            val sp = prev != null && e.x0 - prev.x1 >= 0.9f * medH && !e.isOp && !(out.isNotEmpty() && out.last().endsWith(" "))
            out.add(token(e, out, sp, medH))
            if (e.isOp) {
                base = null
            } else {
                base = e
                baseOut = out.size - 1
            }
            prev = e
            i++
        }
        return out.joinToString("")
    }

    private fun operandEnd(s: String): Boolean {
        val t = s.trimEnd()
        return t.isNotEmpty() && (t.last().isLetterOrDigit() || t.last() in ")]}'")
    }

    private fun token(e: MathEl, out: List<String>, sp: Boolean, medH: Float): String {
        val pre = if (sp) " " else ""
        if (e.kind == MathKind.FRAC) return pre + "\\frac{" + emit(e.num, medH).trim() + "}{" + emit(e.den, medH).trim() + "}"
        if (e.kind == MathKind.SQRT) return pre + "\\sqrt{" + emit(e.num, medH).trim() + "}"
        val c = e.cls
        if (c in OPS) {
            val so = out.joinToString("")
            val binary = operandEnd(so) && !so.trimEnd().endsWith("=")
            return when (c) {
                '=' -> " = "
                '+', '-' -> if (binary) " $c " else c.toString()
                '≠' -> " \\neq "
                '×' -> " \\times "
                '÷' -> " \\div "
                '<' -> " < "
                else -> " > "
            }
        }
        if (c == '#') return ""
        return pre + when (c) {
            '∞' -> "\\infty "
            'π' -> "\\pi "
            '∫' -> "\\int "
            else -> c.toString()
        }
    }

    // ------------------------------------------------------------------ reparaciones de contexto

    /** Paréntesis sin pareja: un ")" suelto convierte la "c" o corchete cercano en "("; un "(" sin cierre era una "c". */
    private fun repairParens(row: List<MathEl>, medH: Float) {
        val r = row.sortedBy { it.x0 }
        var depth = 0
        val opens = ArrayList<MathEl>()
        for ((idx, e) in r.withIndex()) {
            if (!e.isSym) continue
            if (e.cls == '(') {
                depth++
                opens.add(e)
            } else if (e.cls == ')') {
                if (depth > 0) {
                    depth--
                    opens.removeAt(opens.size - 1)
                } else {
                    var k = idx - 1
                    while (k > max(-1, idx - 9)) {
                        val c = r[k]
                        if (c.isSym && c.cls in "c[{<" && c.h >= 1.0f * medH) {
                            c.cls = '('
                            break
                        }
                        k--
                    }
                }
            }
        }
        for (e in opens) e.cls = 'c'
    }

    private fun repairParensAll(r: List<MathEl>, medH: Float) {
        repairParens(r, medH)
        for (e in r) {
            if (e.kind == MathKind.FRAC) {
                repairParensAll(e.num, medH)
                repairParensAll(e.den, medH)
            } else if (e.kind == MathKind.SQRT) {
                repairParensAll(e.num, medH)
            }
        }
    }

    /** Al principio de un renglón, un trazo vertical seguido de ")" es el número 1 de la numeración "1)". */
    private fun fixNumbering(row: List<MathEl>, medH: Float) {
        val r = row.sortedBy { it.x0 }
        if (r.size < 2) return
        val a = r[0]
        val b = r[1]
        if (a.isSym && a.cls in "l|i1" && b.isSym && b.cls == ')' && b.x0 - a.x1 <= 0.7f * medH && a.h >= 0.8f * medH) a.cls = '1'
    }

    /** La primera letra de una palabra cuya mayúscula se parece a su minúscula (C, K, O, P…) se decide por tamaño. */
    private fun capitalize(row: List<MathEl>, medH: Float) {
        val r = row.sortedBy { it.x0 }
        for (i in 0 until r.size - 1) {
            val e = r[i]
            if (!e.isSym || e.cls !in TWINS) continue
            val start = i == 0 || e.x0 - r[i - 1].x1 >= 0.9f * medH
            val nx = r[i + 1]
            if (start && nx.isSym && nx.cls.isLetter() && nx.cls.isLowerCase() && nx.x0 - e.x1 <= 0.6f * medH && nx.h <= 0.72f * e.h &&
                nx.cy >= e.y0 + 0.4f * e.h && abs(nx.y1 - e.y1) <= 0.25f * e.h) {
                e.cls = e.cls.uppercaseChar()
            }
        }
    }
}
