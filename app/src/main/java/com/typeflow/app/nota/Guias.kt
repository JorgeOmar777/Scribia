package com.typeflow.app.nota

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Qué ayudas para acomodar están encendidas. Cada una se puede apagar por separado. */
internal data class Ayudas(
    val cuadricula: Boolean = false, val paso: Float = mm(5f), val ajustarCuadricula: Boolean = false,
    /** Orillas graduadas en centímetros. */
    val medidas: Boolean = false,
    /** Regla que se mueve y se gira, para trazar rectas apoyándose en ella. */
    val regla: Boolean = false,
    val verGuias: Boolean = true, val ajustarGuias: Boolean = true,
    /** Alinear con las orillas y los centros de lo demás. */
    val alinear: Boolean = true,
    /** Proponer figuras regulares al dibujarlas a mano. */
    val formas: Boolean = false
)

/** Raya que se enseña un momento cuando algo quedó alineado. */
internal data class Senal(val vertical: Boolean, val en: Float, val desde: Float, val hasta: Float)

/** Lo que atrae a un objeto mientras se mueve: guías, márgenes, centros, orillas de otros objetos y cuadrícula. */
internal object Iman {
    data class Resultado(val dx: Float, val dy: Float, val senales: List<Senal>)

    /** Ajusta el movimiento (dx, dy) de una caja si queda a menos de [cerca] de algo con lo que se puede alinear. */
    fun mover(caja: Marco, dx: Float, dy: Float, h: Hoja, propios: Set<Long>, a: Ayudas, cerca: Float): Resultado {
        val x = eje(floatArrayOf(caja.x0 + dx, caja.cx + dx, caja.x1 + dx), candidatos(h, propios, a, true), cerca)
        val y = eje(floatArrayOf(caja.y0 + dy, caja.cy + dy, caja.y1 + dy), candidatos(h, propios, a, false), cerca)
        var mx = x?.second ?: 0f; var my = y?.second ?: 0f
        if (a.ajustarCuadricula) {
            // la cuadrícula solo manda si nada más lo atrae
            if (x == null) mx = redondo(caja.x0 + dx, a.paso) - (caja.x0 + dx)
            if (y == null) my = redondo(caja.y0 + dy, a.paso) - (caja.y0 + dy)
        }
        val fx = dx + mx; val fy = dy + my
        val s = ArrayList<Senal>()
        x?.first?.let { s += Senal(true, it.en, min(it.desde, caja.y0 + fy), max(it.hasta, caja.y1 + fy)) }
        y?.first?.let { s += Senal(false, it.en, min(it.desde, caja.x0 + fx), max(it.hasta, caja.x1 + fx)) }
        return Resultado(fx, fy, s)
    }

    /** Lo mismo para un solo punto: una esquina que se jala o la punta de una línea. */
    fun punto(x: Float, y: Float, h: Hoja, propios: Set<Long>, a: Ayudas, cerca: Float): Resultado = mover(Marco(x, y, x, y), 0f, 0f, h, propios, a, cerca)

    private class Raya(val en: Float, val desde: Float, val hasta: Float)

    private fun candidatos(h: Hoja, propios: Set<Long>, a: Ayudas, vertical: Boolean): List<Raya> = buildList {
        val p = h.papel
        val largo = if (vertical) p.alto else p.ancho
        if (a.ajustarGuias) h.guias.filter { it.vertical == vertical }.forEach { add(Raya(it.en, 0f, largo)) }
        if (a.alinear) {
            add(Raya((if (vertical) p.ancho else p.alto) / 2, 0f, largo))
            if (vertical) { add(Raya(p.izquierdo, 0f, largo)); add(Raya(p.ancho - p.derecho, 0f, largo)) } else { add(Raya(p.superior, 0f, largo)); add(Raya(p.alto - p.inferior, 0f, largo)) }
            for (e in h.elementos) {
                // los trazos sueltos no cuentan: en una hoja escrita habría una línea para cada letra
                if (e.id in propios || e is Rasgo || (e is Linea && e.esConector) || !h.visible(e)) continue
                val m = e.marco
                if (vertical) { add(Raya(m.x0, m.y0, m.y1)); add(Raya(m.cx, m.y0, m.y1)); add(Raya(m.x1, m.y0, m.y1)) } else { add(Raya(m.y0, m.x0, m.x1)); add(Raya(m.cy, m.x0, m.x1)); add(Raya(m.y1, m.x0, m.x1)) }
            }
        }
    }

    private fun eje(lados: FloatArray, r: List<Raya>, cerca: Float): Pair<Raya, Float>? {
        var mejor: Pair<Raya, Float>? = null
        for (c in r) for (l in lados) { val d = c.en - l; if (abs(d) <= cerca && (mejor == null || abs(d) < abs(mejor!!.second))) mejor = c to d }
        return mejor
    }

    fun redondo(v: Float, paso: Float) = (v / paso).roundToInt() * paso
}

/** Las piezas que se acomodan entre sí. Lo agrupado cuenta como una; un conector no cuenta, porque sigue a lo que une. */
private fun piezas(elementos: List<Elemento>) =
    elementos.filterNot { it is Linea && it.esConector }.groupBy { if (it.grupo != 0L) -it.grupo else it.id }.values.map { l -> l to Marco.de(l.map { it.marco })!! }

/** Acomodar varios objetos entre sí. */
internal enum class Alinear(val nombre: String) {
    Izquierda("A la izquierda"), CentroH("Centrar a lo ancho"), Derecha("A la derecha"), Arriba("Arriba"), CentroV("Centrar a lo alto"), Abajo("Abajo"), RepartirH("Repartir a lo ancho"), RepartirV("Repartir a lo alto");

    /** Cuánto hay que mover cada elemento. Lo que está agrupado se mueve junto. */
    fun mover(elementos: List<Elemento>): Map<Long, Afin> {
        val piezas = piezas(elementos)
        if (piezas.size < 2) return emptyMap()
        val t = Marco.de(piezas.map { it.second })!!
        val r = HashMap<Long, Afin>()
        fun poner(l: List<Elemento>, dx: Float, dy: Float) { if (dx != 0f || dy != 0f) l.forEach { r[it.id] = Afin.mover(dx, dy) } }
        when (this) {
            Izquierda -> piezas.forEach { (l, m) -> poner(l, t.x0 - m.x0, 0f) }
            CentroH -> piezas.forEach { (l, m) -> poner(l, t.cx - m.cx, 0f) }
            Derecha -> piezas.forEach { (l, m) -> poner(l, t.x1 - m.x1, 0f) }
            Arriba -> piezas.forEach { (l, m) -> poner(l, 0f, t.y0 - m.y0) }
            CentroV -> piezas.forEach { (l, m) -> poner(l, 0f, t.cy - m.cy) }
            Abajo -> piezas.forEach { (l, m) -> poner(l, 0f, t.y1 - m.y1) }
            RepartirH -> {
                val o = piezas.sortedBy { it.second.cx }
                val aire = (t.ancho - o.map { it.second.ancho }.sum()) / (o.size - 1)
                var x = t.x0
                o.forEach { (l, m) -> poner(l, x - m.x0, 0f); x += m.ancho + aire }
            }
            RepartirV -> {
                val o = piezas.sortedBy { it.second.cy }
                val aire = (t.alto - o.map { it.second.alto }.sum()) / (o.size - 1)
                var y = t.y0
                o.forEach { (l, m) -> poner(l, 0f, y - m.y0); y += m.alto + aire }
            }
        }
        return r
    }
}

/** El aire que hay entre un objeto y el que sigue, en fila o en columna. */
internal object Separacion {
    /** Si lo elegido está acomodado de arriba abajo; si no, de izquierda a derecha. */
    fun enColumna(l: List<Elemento>): Boolean {
        val p = piezas(l).map { it.second }
        return p.isNotEmpty() && p.maxOf { it.cy } - p.minOf { it.cy } >= p.maxOf { it.cx } - p.minOf { it.cx }
    }

    private fun enOrden(l: List<Elemento>, columna: Boolean) = piezas(l).sortedBy { if (columna) it.second.cy else it.second.cx }

    /** Cuánto hay ahora, en promedio: menos de cero si se enciman. Null si no hay al menos dos cosas. */
    fun de(l: List<Elemento>, columna: Boolean): Float? = enOrden(l, columna).takeIf { it.size > 1 }
        ?.zipWithNext { (_, a), (_, b) -> if (columna) b.y0 - a.y1 else b.x0 - a.x1 }?.average()?.toFloat()

    /** Cuánto hay que mover cada elemento para que quede ese aire. El primero no se mueve de su lugar. */
    fun mover(l: List<Elemento>, aire: Float, columna: Boolean): Map<Long, Afin> {
        val p = enOrden(l, columna)
        if (p.size < 2) return emptyMap()
        val r = HashMap<Long, Afin>()
        var en = p[0].second.let { if (columna) it.y0 else it.x0 }
        p.forEach { (pieza, m) ->
            val d = en - if (columna) m.y0 else m.x0
            if (d != 0f) pieza.forEach { r[it.id] = if (columna) Afin.mover(0f, d) else Afin.mover(d, 0f) }
            en += (if (columna) m.alto else m.ancho) + aire
        }
        return r
    }
}

/** Una regla de dibujo sobre la hoja. Quien empieza un trazo junto a su orilla lo hace derecho. */
internal data class Regla(val x: Float, val y: Float, val giro: Float = 0f) {
    /** Dirección de la regla y su perpendicular. */
    private val cx get() = cos(Math.toRadians(giro.toDouble())).toFloat()
    private val sx get() = sin(Math.toRadians(giro.toDouble())).toFloat()

    /** Distancia del punto al eje de la regla: positiva del lado de abajo. */
    fun lado(px: Float, py: Float) = -(px - x) * sx + (py - y) * cx
    fun alo(px: Float, py: Float) = (px - x) * cx + (py - y) * sx
    fun encima(px: Float, py: Float) = abs(lado(px, py)) < MEDIO && abs(alo(px, py)) < LARGO / 2

    /** A qué orilla se apoya un trazo que empieza aquí: -1, 1, o 0 si no está cerca de ninguna. */
    fun apoyo(px: Float, py: Float, cerca: Float): Int { val l = lado(px, py); return if (abs(alo(px, py)) > LARGO / 2 + cerca) 0 else if (abs(l - MEDIO) < cerca) 1 else if (abs(l + MEDIO) < cerca) -1 else 0 }

    /** El punto llevado a esa orilla. */
    fun derecho(px: Float, py: Float, orilla: Int, medio: Float): Pair<Float, Float> { val a = alo(px, py); val l = orilla * (MEDIO + medio); return x + a * cx - l * sx to y + a * sx + l * cx }

    companion object { const val MEDIO = 62f; const val LARGO = 1500f }
}

/** Decide qué se eligió con un lazo o un recuadro. */
internal object Lazo {
    /** [lazo]: x, y, x, y... Un trazo entra si tiene dentro la mayor parte de sus puntos; un objeto, si su centro. */
    fun dentro(h: Hoja, lazo: FloatArray): Set<Long> {
        val n = lazo.size / 2
        if (n < 3) return emptySet()
        var x0 = lazo[0]; var x1 = x0; var y0 = lazo[1]; var y1 = y0
        for (i in 0 until n) { x0 = min(x0, lazo[i * 2]); x1 = max(x1, lazo[i * 2]); y0 = min(y0, lazo[i * 2 + 1]); y1 = max(y1, lazo[i * 2 + 1]) }
        val caja = Marco(x0, y0, x1, y1)
        fun esta(x: Float, y: Float): Boolean {
            var si = false; var j = n - 1
            for (i in 0 until n) { val yi = lazo[i * 2 + 1]; val yj = lazo[j * 2 + 1]; if ((yi > y) != (yj > y) && x < (lazo[j * 2] - lazo[i * 2]) * (y - yi) / (yj - yi) + lazo[i * 2]) si = !si; j = i }
            return si
        }
        return conGrupos(h, h.elementos.filter { e ->
            h.editable(e) && e.marco.toca(caja) && when (e) {
                is Rasgo -> { val paso = max(1, e.n / 24); var a = 0; var t = 0; var i = 0; while (i < e.n) { t++; if (esta(e.puntos[i * 4], e.puntos[i * 4 + 1])) a++; i += paso }; a * 2 > t }
                is Linea -> esta(e.x0, e.y0) && esta(e.x1, e.y1)
                is Objeto -> esta(e.cx, e.cy)
            }
        }.map { it.id }.toSet())
    }

    /** Lo de hasta arriba que hay bajo el dedo. Las letras cercanas ganan a una figura grande que las rodea. */
    fun enPunto(h: Hoja, x: Float, y: Float, r: Float): Elemento? {
        val o = h.enOrden().filter { h.editable(it) }
        return o.lastOrNull { it !is Objeto && it.toca(x, y, r) } ?: o.lastOrNull { it is Objeto && it.toca(x, y, r * 0.5f) }
    }

    /** Si se elige algo de un grupo, se elige el grupo entero. */
    fun conGrupos(h: Hoja, ids: Set<Long>): Set<Long> {
        val g = h.elementos.filter { it.id in ids && it.grupo != 0L }.map { it.grupo }.toSet()
        return if (g.isEmpty()) ids else ids + h.elementos.filter { it.grupo in g }.map { it.id }
    }
}

/** La goma que borra solo por donde pasa. */
internal object Goma {
    /** Lo que queda del trazo al pasar la goma de (ax, ay) a (bx, by), o null si no lo tocó. */
    fun partir(r: Rasgo, ax: Float, ay: Float, bx: Float, by: Float, radio: Float, id: () -> Long): List<Rasgo>? {
        val zona = Marco(min(ax, bx), min(ay, by), max(ax, bx), max(ay, by)).mas(radio)
        if (!r.marco.toca(zona)) return null
        // se reparte en pasos cortos: un tramo largo no debe desaparecer entero porque la goma tocó una punta
        val p = denso(r.puntos, max(2f, radio * 0.35f))
        val n = p.size / 4
        val m = radio + Rasgo.radioDe(r.util) * r.grosor * 0.35f
        val fuera = BooleanArray(n) { distancia(p[it * 4], p[it * 4 + 1], ax, ay, bx, by) > m }
        if (fuera.all { it }) return null
        val queda = ArrayList<Rasgo>()
        var recorrido = r.desde; var i = 0
        var inicio = -1; var desde = 0f
        while (i <= n) {
            if (i > 0 && i < n) recorrido += kotlin.math.hypot(p[i * 4] - p[i * 4 - 4], p[i * 4 + 1] - p[i * 4 - 3])
            if (i < n && fuera[i]) { if (inicio < 0) { inicio = i; desde = recorrido } }
            else if (inicio >= 0) { if (i - inicio >= 2) queda += r.copy(id = id(), puntos = p.copyOfRange(inicio * 4, i * 4), desde = desde); inicio = -1 }
            i++
        }
        return queda
    }

    private fun denso(p: FloatArray, paso: Float): FloatArray {
        val n = p.size / 4
        val o = ArrayList<Float>(p.size * 2)
        for (i in 0 until n) {
            if (i > 0) {
                val d = kotlin.math.hypot(p[i * 4] - p[i * 4 - 4], p[i * 4 + 1] - p[i * 4 - 3]); val m = (d / paso).toInt()
                for (j in 1..m) { val t = j / (m + 1f); for (k in 0 until 4) { val v = p[i * 4 - 4 + k] + t * (p[i * 4 + k] - p[i * 4 - 4 + k]); o += when (k) { 0, 1 -> Puntos.lugar(v); 2 -> Puntos.presion(v); else -> Puntos.grosor(v) } } }
            }
            for (k in 0 until 4) o += p[i * 4 + k]
        }
        return o.toFloatArray()
    }
}
