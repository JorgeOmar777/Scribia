package com.typeflow.app.nota

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Lo que hay en una nota. Todo es inmutable: cambiar algo produce una hoja nueva que comparte con la anterior
 * lo que no cambió. Por eso deshacer es volver a la de antes, y guardar puede leer la nota mientras se sigue
 * escribiendo en ella.
 *
 * Las medidas van en píxeles de hoja: 200 por pulgada, los mismos de los documentos (una carta mide 1700 x 2200).
 */

internal const val PX_MM = 1700f / 215.9f
internal fun mm(v: Float) = v * PX_MM

/** Rectángulo derecho, en medidas de hoja. */
internal data class Marco(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val ancho get() = x1 - x0
    val alto get() = y1 - y0
    val cx get() = (x0 + x1) / 2
    val cy get() = (y0 + y1) / 2
    fun toca(o: Marco) = x0 < o.x1 && x1 > o.x0 && y0 < o.y1 && y1 > o.y0
    fun contiene(x: Float, y: Float) = x in x0..x1 && y in y0..y1
    fun contiene(o: Marco) = o.x0 >= x0 && o.x1 <= x1 && o.y0 >= y0 && o.y1 <= y1
    fun mas(m: Float) = Marco(x0 - m, y0 - m, x1 + m, y1 + m)
    fun con(o: Marco) = Marco(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))

    companion object {
        fun de(xs: Iterable<Marco?>): Marco? = xs.filterNotNull().reduceOrNull { a, b -> a.con(b) }
    }
}

/** Movimiento del plano: x' = a·x + c·y + e, y' = b·x + d·y + f. */
internal data class Afin(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
    fun x(px: Float, py: Float) = a * px + c * py + e
    fun y(px: Float, py: Float) = b * px + d * py + f
    /** Primero este y después [o]. */
    fun luego(o: Afin) = Afin(o.a * a + o.c * b, o.b * a + o.d * b, o.a * c + o.c * d, o.b * c + o.d * d, o.a * e + o.c * f + o.e, o.b * e + o.d * f + o.f)
    val escala get() = sqrt(abs(a * d - b * c))
    val esIgual get() = this == Afin()

    companion object {
        fun mover(dx: Float, dy: Float) = Afin(e = dx, f = dy)
        fun escalar(sx: Float, sy: Float, px: Float, py: Float) = Afin(a = sx, d = sy, e = px - sx * px, f = py - sy * py)
        fun girar(grados: Float, px: Float, py: Float): Afin {
            val r = Math.toRadians(grados.toDouble()); val s = sin(r).toFloat(); val c = cos(r).toFloat()
            return Afin(c, s, -s, c, px - c * px + s * py, py - s * px - c * py)
        }
    }
}

/** Una cosa puesta en la hoja. */
internal sealed interface Elemento {
    val id: Long
    /** Capa a la que pertenece. */
    val capa: Int
    /** Los que comparten un número distinto de cero se eligen y se mueven juntos. */
    val grupo: Long
    val marco: Marco
    fun mover(t: Afin): Elemento
    fun toca(x: Float, y: Float, r: Float): Boolean
    fun copia(id: Long = this.id, capa: Int = this.capa, grupo: Long = this.grupo): Elemento
}

/** Lo que gira alrededor de su centro: figuras, fotos, textos. */
internal sealed interface Objeto : Elemento {
    val x: Float
    val y: Float
    val ancho: Float
    val alto: Float
    /** Grados, en el sentido del reloj. */
    val giro: Float
    fun con(x: Float = this.x, y: Float = this.y, ancho: Float = this.ancho, alto: Float = this.alto, giro: Float = this.giro): Objeto

    val cx get() = x + ancho / 2
    val cy get() = y + alto / 2
    /** Esquinas ya giradas: arriba izquierda, arriba derecha, abajo derecha, abajo izquierda. */
    val esquinas: FloatArray get() {
        val g = Afin.girar(giro, cx, cy)
        val p = floatArrayOf(x, y, x + ancho, y, x + ancho, y + alto, x, y + alto)
        return FloatArray(8) { i -> if (i % 2 == 0) g.x(p[i], p[i + 1]) else g.y(p[i - 1], p[i]) }
    }
    override val marco: Marco get() = if (giro == 0f) Marco(x, y, x + ancho, y + alto) else esquinas.let { e -> Marco(min(min(e[0], e[2]), min(e[4], e[6])), min(min(e[1], e[3]), min(e[5], e[7])), max(max(e[0], e[2]), max(e[4], e[6])), max(max(e[1], e[3]), max(e[5], e[7]))) }

    /** El punto visto desde el objeto sin girar. */
    fun dentro(px: Float, py: Float): Pair<Float, Float> = if (giro == 0f) px to py else Afin.girar(-giro, cx, cy).let { it.x(px, py) to it.y(px, py) }
    override fun toca(x: Float, y: Float, r: Float): Boolean { val (a, b) = dentro(x, y); return a > this.x - r && a < this.x + ancho + r && b > this.y - r && b < this.y + alto + r }

    /** Mueve, agranda y gira. El giro que trae [t] se suma al propio; una deformación distinta a lo ancho y a lo alto se aplica sobre los lados del objeto. */
    override fun mover(t: Afin): Objeto {
        val nx = t.x(cx, cy); val ny = t.y(cx, cy)
        val r = Math.toRadians(giro.toDouble()); val s = sin(r).toFloat(); val c = cos(r).toFloat()
        val ux = t.a * c + t.c * s; val uy = t.b * c + t.d * s          // hacia dónde queda su lado de arriba
        val vx = -t.a * s + t.c * c; val vy = -t.b * s + t.d * c
        val w = ancho * hypot(ux, uy); val h = alto * hypot(vx, vy)
        val g = Math.toDegrees(kotlin.math.atan2(uy.toDouble(), ux.toDouble())).toFloat()
        return con(nx - w / 2, ny - h / 2, w, h, if (abs(g - giro) < 0.01f) giro else ((g % 360) + 360) % 360)
    }
}

/**
 * Un trazo hecho a mano. Cada punto son cuatro números: x, y, presión y grosor. Se guardan redondeados desde que
 * se escriben (ver [Puntos]), así que volver a abrir la nota da exactamente los mismos píxeles.
 */
internal data class Rasgo(
    override val id: Long, override val capa: Int, val util: String, val grosor: Float, val semilla: Int, val puntos: FloatArray,
    /** Recorrido que ya llevaba el trazo original cuando este es lo que quedó después de borrar una parte. */
    val desde: Float = 0f, override val grupo: Long = 0
) : Elemento {
    val n get() = puntos.size / 4
    /** Lo que mide de grueso, en píxeles de hoja, con la punta de radio [r]. */
    override val marco: Marco by lazy {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var g = 0f
        for (i in 0 until n) { val x = puntos[i * 4]; val y = puntos[i * 4 + 1]; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y); g = max(g, puntos[i * 4 + 3]) }
        val r = radioDe(util) * grosor * g + 1f
        Marco(x0 - r, y0 - r, x1 + r, y1 + r)
    }

    override fun mover(t: Afin): Rasgo {
        val p = FloatArray(puntos.size)
        for (i in 0 until n) { val x = puntos[i * 4]; val y = puntos[i * 4 + 1]; p[i * 4] = Puntos.lugar(t.x(x, y)); p[i * 4 + 1] = Puntos.lugar(t.y(x, y)); p[i * 4 + 2] = puntos[i * 4 + 2]; p[i * 4 + 3] = puntos[i * 4 + 3] }
        return copy(puntos = p, grosor = if (abs(t.escala - 1f) < 1e-4f) grosor else grosor * t.escala)
    }

    override fun toca(x: Float, y: Float, r: Float): Boolean {
        if (!marco.mas(r).contiene(x, y)) return false
        val m = r + radioDe(util) * grosor
        if (n == 1) return hypot(puntos[0] - x, puntos[1] - y) < m
        for (i in 1 until n) if (distancia(x, y, puntos[i * 4 - 4], puntos[i * 4 - 3], puntos[i * 4], puntos[i * 4 + 1]) < m) return true
        return false
    }

    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)
    override fun equals(other: Any?) = this === other
    override fun hashCode() = id.hashCode()

    companion object {
        /** Medio ancho de cada punta; lo pone la app cuando el motor entrega el catálogo. */
        @Volatile var radioDe: (String) -> Float = { 2.7f }
    }
}

/** Redondeo con el que se guardan los puntos: lugar en dieciseisavos de píxel, presión en 1/200 y grosor en 1/100. */
internal object Puntos {
    fun lugar(v: Float) = (v * 16f).roundToInt() / 16f
    fun presion(v: Float) = (v * 200f).roundToInt().coerceIn(0, 280) / 200f
    fun grosor(v: Float) = (v * 100f).roundToInt().coerceIn(1, 1200) / 100f
}

internal enum class Clase { Rectangulo, Redondeado, Elipse, Triangulo, Rombo, Pentagono, Hexagono, Estrella, Nube, Globo }
internal enum class Lineado { Continua, Rayas, Puntos }

/** Figura geométrica con orilla y, si se quiere, relleno. */
internal data class Figura(
    override val id: Long, override val capa: Int, val clase: Clase, override val x: Float, override val y: Float, override val ancho: Float, override val alto: Float,
    override val giro: Float = 0f, val color: Int, val grosor: Float = 5f, val relleno: Int = 0, val lineado: Lineado = Lineado.Continua, override val grupo: Long = 0
) : Objeto {
    override fun con(x: Float, y: Float, ancho: Float, alto: Float, giro: Float) = copy(x = x, y = y, ancho = ancho, alto = alto, giro = giro)
    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)
    override val marco: Marco get() = super.marco.mas(grosor / 2 + 1)
}

/** Línea, flecha o conector. Un conector guarda a qué objetos está unido y los sigue cuando se mueven. */
internal data class Linea(
    override val id: Long, override val capa: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val color: Int, val grosor: Float = 5f,
    val lineado: Lineado = Lineado.Continua, val puntaInicio: Boolean = false, val puntaFin: Boolean = false, val forma: Forma = Forma.Recta,
    val desde: Long = 0, val hasta: Long = 0, override val grupo: Long = 0
) : Elemento {
    enum class Forma { Recta, Codo, Curva }

    val esConector get() = desde != 0L || hasta != 0L
    val largo get() = hypot(x1 - x0, y1 - y0)

    /** Puntos por los que pasa, para dibujarla y para saber si se tocó. */
    fun camino(): FloatArray = when (forma) {
        Forma.Recta -> floatArrayOf(x0, y0, x1, y1)
        Forma.Codo -> if (abs(x1 - x0) >= abs(y1 - y0)) { val m = (x0 + x1) / 2; floatArrayOf(x0, y0, m, y0, m, y1, x1, y1) } else { val m = (y0 + y1) / 2; floatArrayOf(x0, y0, x0, m, x1, m, x1, y1) }
        Forma.Curva -> {
            val ancha = abs(x1 - x0) >= abs(y1 - y0)
            val ax = if (ancha) (x0 + x1) / 2 else x0; val ay = if (ancha) y0 else (y0 + y1) / 2
            val bx = if (ancha) (x0 + x1) / 2 else x1; val by = if (ancha) y1 else (y0 + y1) / 2
            FloatArray(25 * 2) { i -> val t = (i / 2) / 24f; val u = 1 - t; if (i % 2 == 0) u * u * u * x0 + 3 * u * u * t * ax + 3 * u * t * t * bx + t * t * t * x1 else u * u * u * y0 + 3 * u * u * t * ay + 3 * u * t * t * by + t * t * t * y1 }
        }
    }

    override val marco: Marco get() = camino().let { p ->
        var a = p[0]; var b = p[1]; var c = p[0]; var d = p[1]
        for (i in p.indices step 2) { a = min(a, p[i]); c = max(c, p[i]); b = min(b, p[i + 1]); d = max(d, p[i + 1]) }
        Marco(a, b, c, d).mas(grosor / 2 + (if (puntaInicio || puntaFin) grosor * 3.4f + 6f else 1f))
    }
    override fun mover(t: Afin) = copy(x0 = t.x(x0, y0), y0 = t.y(x0, y0), x1 = t.x(x1, y1), y1 = t.y(x1, y1), grosor = if (abs(t.escala - 1f) < 1e-4f) grosor else grosor * t.escala)
    override fun toca(x: Float, y: Float, r: Float): Boolean = camino().let { p -> (2 until p.size step 2).any { distancia(x, y, p[it - 2], p[it - 1], p[it], p[it + 1]) < r + grosor / 2 } }
    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)
}

/** Fotografía o imagen. El archivo se guarda con toda su resolución. */
internal data class Foto(
    override val id: Long, override val capa: Int, val archivo: String, override val x: Float, override val y: Float, override val ancho: Float, override val alto: Float,
    override val giro: Float = 0f, override val grupo: Long = 0
) : Objeto {
    override fun con(x: Float, y: Float, ancho: Float, alto: Float, giro: Float) = copy(x = x, y = y, ancho = ancho, alto = alto, giro = giro)
    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)
}

internal enum class Alineado { Izquierda, Centro, Derecha }

/** Texto que se puede volver a editar, con letra de imprenta o con una letra manuscrita. */
internal data class Letrero(
    override val id: Long, override val capa: Int, val texto: String, override val x: Float, override val y: Float, override val ancho: Float, override val alto: Float,
    override val giro: Float = 0f, val tamano: Float = 42f, val color: Int = 0xFF24272D.toInt(),
    /** «sans», «serif», «mono», o la referencia de una tipografía manuscrita («propia:ID», «incluida:Ian»). */
    val fuente: String = "sans",
    val negrita: Boolean = false, val cursiva: Boolean = false, val alineado: Alineado = Alineado.Izquierda, val fondo: Int = 0,
    /** Con letra manuscrita: con qué se escribe, y si el texto son matemáticas. */
    val util: String = "", val calculo: Boolean = false,
    /** Con letra manuscrita: los trazos que hizo el motor, medidos desde la esquina del letrero. */
    val rasgos: List<Rasgo> = emptyList(),
    /** Separación fija entre renglones, para que el texto se apoye en los de la hoja; cero es la natural de la letra. */
    val renglon: Float = 0f, override val grupo: Long = 0
) : Objeto {
    val manuscrito get() = fuente.startsWith("propia:") || fuente.startsWith("incluida:")
    override fun con(x: Float, y: Float, ancho: Float, alto: Float, giro: Float) = copy(x = x, y = y, ancho = ancho, alto = alto, giro = giro)
    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)

    /** Un texto no se estira: al agrandarlo parejo crece la letra, y al jalar un lado cambia el ancho del renglón. */
    override fun mover(t: Afin): Letrero {
        val o = super.mover(t) as Letrero
        val kx = o.ancho / ancho.coerceAtLeast(1f); val ky = o.alto / alto.coerceAtLeast(1f)
        if (abs(kx - 1) < 1e-4f && abs(ky - 1) < 1e-4f) return o
        return if (abs(kx - ky) < 0.02f) o.copy(tamano = tamano * kx, renglon = renglon * kx, rasgos = rasgos.map { it.mover(Afin.escalar(kx, kx, 0f, 0f)) }) else o.copy(alto = alto)
    }
}

/** Marca de una grabación puesta en la hoja: al tocarla suena. */
internal data class MarcaDeAudio(override val id: Long, override val capa: Int, val audio: Long, val nombre: String, override val x: Float, override val y: Float, override val grupo: Long = 0) : Objeto {
    override val ancho get() = 380f
    override val alto get() = 78f
    override val giro get() = 0f
    override fun con(x: Float, y: Float, ancho: Float, alto: Float, giro: Float) = copy(x = x, y = y)
    override fun copia(id: Long, capa: Int, grupo: Long) = copy(id = id, capa = capa, grupo = grupo)
}

internal fun distancia(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax; val dy = by - ay; val l = dx * dx + dy * dy
    val t = if (l < 1e-6f) 0f else (((x - ax) * dx + (y - ay) * dy) / l).coerceIn(0f, 1f)
    return hypot(x - ax - t * dx, y - ay - t * dy)
}

// ---------------------------------------------------------------- la hoja
internal enum class Patron(val nombre: String) { Blanco("Blanca"), Rayas("Rayada"), Cuadros("Cuadriculada"), Puntos("Punteada"), Caligrafia("Doble raya"), Pentagrama("Pentagrama") }

/** De qué papel es la hoja. */
internal data class Papel(
    val ancho: Float = 1700f, val alto: Float = 2200f, val color: Int = BLANCO, val patron: Patron = Patron.Rayas,
    /** Separación entre líneas, cuadros o puntos. */
    val paso: Float = mm(8f), val tinta: Int = RENGLON,
    val izquierdo: Float = mm(25f), val derecho: Float = mm(8f), val superior: Float = mm(24f), val inferior: Float = mm(12f),
    /** Se ve la raya del margen. */
    val margen: Boolean = true,
    /** Imagen que ocupa la hoja entera, si viene de «Mis fondos» o de una nota anterior. */
    val imagen: String = ""
) {
    val apaisado get() = ancho > alto
    fun girado() = copy(ancho = alto, alto = ancho)

    companion object {
        const val BLANCO = 0xFFFDFDFB.toInt()
        const val RENGLON = 0xFFB9CDE6.toInt()

        /** Nombre, ancho y alto en milímetros, en vertical. */
        val TAMANOS = listOf(
            Triple("Carta", 215.9f, 279.4f), Triple("A4", 210f, 297f), Triple("A5", 148f, 210f), Triple("Oficio", 215.9f, 340f), Triple("Media carta", 139.7f, 215.9f), Triple("A3", 297f, 420f), Triple("Cuadrada", 210f, 210f),
            Triple("Pantalla", 200f, 320f)
        )
        /** Cómo se llama una hoja que mide eso, en píxeles: «Carta», «A4 acostada»... Null si no es de un tamaño conocido. */
        fun nombreDe(ancho: Float, alto: Float): String? = TAMANOS.firstOrNull { (_, w, a) -> abs(w - minOf(ancho, alto) / PX_MM) < 1f && abs(a - maxOf(ancho, alto) / PX_MM) < 1f }
            ?.let { if (ancho > alto) "${it.first} acostada" else it.first }

        /** Colores de papel, con la tinta de sus rayas. */
        val COLORES = listOf(
            Triple("Blanco", BLANCO, RENGLON), Triple("Crema", 0xFFFBF5E3.toInt(), 0xFFD9C9A3.toInt()), Triple("Amarillo", 0xFFFFF3B8.toInt(), 0xFFD8C36A.toInt()), Triple("Rosa", 0xFFFCE6EA.toInt(), 0xFFE3B3BF.toInt()),
            Triple("Azul", 0xFFE4EFFA.toInt(), 0xFF9DBBDB.toInt()), Triple("Verde", 0xFFE5F3E6.toInt(), 0xFFA3C8A8.toInt()), Triple("Lila", 0xFFEEE8F8.toInt(), 0xFFBFB0DC.toInt()), Triple("Gris", 0xFFE9EBEE.toInt(), 0xFFB9BFC9.toInt()),
            Triple("Pizarra", 0xFF2B3138.toInt(), 0xFF4A525C.toInt()), Triple("Pizarrón", 0xFF23423A.toInt(), 0xFF3F6257.toInt())
        )
    }
}

internal data class Capa(val id: Int, val nombre: String, val visible: Boolean = true, val bloqueada: Boolean = false)

/** Línea de guía que puso la persona: solo se ve al escribir, nunca en lo exportado. */
internal data class Guia(val vertical: Boolean, val en: Float)

internal data class Hoja(
    val id: String, val papel: Papel = Papel(), val capas: List<Capa> = listOf(Capa(1, "Escritura")), val elementos: List<Elemento> = emptyList(), val guias: List<Guia> = emptyList(),
    /** Semilla del grano del papel: cada hoja tiene el suyo. */
    val grano: Int = 1
) {
    val vacia get() = elementos.isEmpty()
    fun capa(id: Int) = capas.firstOrNull { it.id == id }
    fun visible(e: Elemento) = capa(e.capa)?.visible ?: true
    fun editable(e: Elemento) = capa(e.capa)?.let { it.visible && !it.bloqueada } ?: true

    /** De abajo hacia arriba, como se pintan. */
    fun enOrden(): List<Elemento> = if (capas.size == 1) (if (capas[0].visible) elementos else emptyList()) else capas.filter { it.visible }.flatMap { c -> elementos.filter { it.capa == c.id } }

    /** Cambia unos elementos por otros sin mover el orden. Un nulo lo quita. */
    fun cambiar(cambios: Map<Long, Elemento?>): Hoja = copy(elementos = elementos.mapNotNull { if (it.id in cambios) cambios[it.id] else it }).conConectores(cambios.keys)

    /** Los conectores siguen a los objetos a los que están unidos. */
    private fun conConectores(movidos: Set<Long>): Hoja {
        if (elementos.none { it is Linea && it.esConector && (it.desde in movidos || it.hasta in movidos) }) return this
        val por = elementos.associateBy { it.id }
        return copy(elementos = elementos.map { e -> if (e is Linea && e.esConector && (e.desde in movidos || e.hasta in movidos)) Conexiones.acomodar(e, por[e.desde], por[e.hasta]) else e })
    }

    val texto: String get() = elementos.filterIsInstance<Letrero>().joinToString("\n") { it.texto }
}

/** Dónde se agarra un conector a los objetos que une. */
internal object Conexiones {
    /** Recorta la línea en la orilla de cada objeto. Si alguno ya no existe, esa punta se queda donde estaba, suelta. */
    fun acomodar(l: Linea, a: Elemento?, b: Elemento?): Linea {
        val ca = a?.marco?.let { it.cx to it.cy }; val cb = b?.marco?.let { it.cx to it.cy }
        val (px, py) = ca ?: (l.x0 to l.y0); val (qx, qy) = cb ?: (l.x1 to l.y1)
        val p = if (a != null) orilla(a, qx, qy) else px to py
        val q = if (b != null) orilla(b, px, py) else qx to qy
        return l.copy(x0 = p.first, y0 = p.second, x1 = q.first, y1 = q.second, desde = if (a == null) 0 else l.desde, hasta = if (b == null) 0 else l.hasta)
    }

    /** El punto de la orilla del objeto que mira hacia (x, y), con un poco de aire. */
    fun orilla(e: Elemento, x: Float, y: Float): Pair<Float, Float> {
        val m = e.marco
        val dx = x - m.cx; val dy = y - m.cy
        if (abs(dx) < 1e-3f && abs(dy) < 1e-3f) return m.cx to m.y0
        val w = m.ancho / 2 + 6f; val h = m.alto / 2 + 6f
        val t = if (e is Figura && (e.clase == Clase.Elipse)) 1f / sqrt((dx / w) * (dx / w) + (dy / h) * (dy / h))
        else if (e is Figura && e.clase == Clase.Rombo) 1f / (abs(dx) / w + abs(dy) / h)
        else min(if (abs(dx) < 1e-3f) Float.MAX_VALUE else w / abs(dx), if (abs(dy) < 1e-3f) Float.MAX_VALUE else h / abs(dy))
        return m.cx + dx * min(t, 1f) to m.cy + dy * min(t, 1f)
    }
}

/** La nota completa. */
internal data class Nota(val hojas: List<Hoja>) {
    fun hoja(id: String) = hojas.firstOrNull { it.id == id }
    fun con(h: Hoja) = Nota(hojas.map { if (it.id == h.id) h else it })
    val vacia get() = hojas.all { it.vacia }
    val texto get() = hojas.joinToString("\n") { it.texto }.trim()
}

/** Qué zona hay que volver a pintar al pasar de una hoja a otra; null si no cambió nada que se vea. */
internal fun cambio(a: Hoja, b: Hoja): Marco? {
    if (a === b) return null
    val todo = Marco(0f, 0f, max(a.papel.ancho, b.papel.ancho), max(a.papel.alto, b.papel.alto))
    if (a.papel != b.papel || a.grano != b.grano) return todo
    val visA = a.capas.filter { it.visible }.map { it.id }; val visB = b.capas.filter { it.visible }.map { it.id }
    if (visA != visB) return Marco.de((a.elementos + b.elementos).map { it.marco })
    if (a.elementos === b.elementos) return null
    // lo común al principio y al final no cambió: en una nota larga casi todo
    var i = 0; val n = min(a.elementos.size, b.elementos.size)
    while (i < n && a.elementos[i] === b.elementos[i]) i++
    var j = 0
    while (j < n - i && a.elementos[a.elementos.size - 1 - j] === b.elementos[b.elementos.size - 1 - j]) j++
    val x = a.elementos.subList(i, a.elementos.size - j); val y = b.elementos.subList(i, b.elementos.size - j)
    val iguales = x.toHashSet().apply { retainAll(y.toHashSet()) }
    val movidos = if (x.filter { it in iguales } != y.filter { it in iguales }) iguales else emptySet()      // cambió quién tapa a quién
    return Marco.de((x + y).filter { it !in iguales || it in movidos }.map { it.marco })
}
