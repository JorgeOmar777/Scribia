package com.typeflow.app.lienzo

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Un trazo dibujado: puntos consecutivos de cuatro valores, x, y, presión y milisegundos.
 *
 * La presión vale -1 cuando la pantalla no la mide (dedo). Las coordenadas son las del lugar donde se
 * guarda: unidades de guía en las muestras de letra (la «a» mide 1, la línea base está en y = 0) y
 * píxeles de la hoja en las notas.
 */
internal class Trazo(val datos: FloatArray) {
    val n: Int get() = datos.size / 4
    fun x(i: Int) = datos[i * 4]
    fun y(i: Int) = datos[i * 4 + 1]
    fun presion(i: Int) = datos[i * 4 + 2]
    fun ms(i: Int) = datos[i * 4 + 3]

    val largo: Float
        get() {
            var s = 0f
            for (i in 1 until n) s += hypot(x(i) - x(i - 1), y(i) - y(i - 1))
            return s
        }

    fun transformar(f: (Float, Float) -> Pair<Float, Float>): Trazo {
        val d = datos.copyOf()
        for (i in 0 until n) {
            val (a, b) = f(x(i), y(i))
            d[i * 4] = a
            d[i * 4 + 1] = b
        }
        return Trazo(d)
    }

    /** Arreglo plano con tres decimales: lo que se escribe en los archivos y lo que recibe el motor. */
    fun aJson(): JSONArray {
        val a = JSONArray()
        for (i in 0 until n) {
            a.put(redondeo(x(i))); a.put(redondeo(y(i))); a.put(redondeo(presion(i))); a.put(ms(i).roundToInt())
        }
        return a
    }

    companion object {
        fun deJson(a: JSONArray): Trazo = Trazo(FloatArray(a.length()) { a.getDouble(it).toFloat() })
        private fun redondeo(v: Float): Double = Math.round(v * 1000.0) / 1000.0
    }
}

internal data class Caja(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val ancho get() = x1 - x0
    val alto get() = y1 - y0
}

internal fun cajaDe(trazos: List<Trazo>): Caja? {
    var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
    for (t in trazos) for (i in 0 until t.n) {
        x0 = minOf(x0, t.x(i)); x1 = maxOf(x1, t.x(i)); y0 = minOf(y0, t.y(i)); y1 = maxOf(y1, t.y(i))
    }
    return if (x1 < x0) null else Caja(x0, y0, x1, y1)
}

/** Una muestra de letra, símbolo, unión, palabra o frase tal como la dibujó la persona. */
internal data class Muestra(
    val id: String,
    val trazos: List<Trazo>,
    val pos: String = "",
    val texto: String = "",
    val lapiz: Boolean = false,
    val hecha: Long = 0L,
    /** Salió de una fotografía: en lugar de la presión, sus puntos traen el grosor de la tinta (1 = el habitual de esa pluma). */
    val foto: Boolean = false
) {
    fun aJson(): JSONObject = JSONObject()
        .put("id", id).put("pos", pos).put("texto", texto).put("lapiz", lapiz).put("hecha", hecha).apply { if (foto) put("foto", true) }
        .put("trazos", JSONArray().also { a -> trazos.forEach { t -> a.put(t.aJson()) } })
        .put("medidas", Medidas.de(trazos).aJson())

    companion object {
        fun deJson(o: JSONObject): Muestra {
            val a = o.optJSONArray("trazos") ?: JSONArray()
            return Muestra(
                id = o.optString("id"), trazos = (0 until a.length()).map { Trazo.deJson(a.getJSONArray(it)) },
                pos = o.optString("pos"), texto = o.optString("texto"), lapiz = o.optBoolean("lapiz"), hecha = o.optLong("hecha"), foto = o.optBoolean("foto")
            )
        }
    }
}

/**
 * Lo que se registra de cada muestra además de los trazos: por dónde empieza y termina, con qué
 * dirección entra y sale (los puntos de conexión), altura, inclinación, proporción y recorrido.
 */
internal data class Medidas(
    val inicio: Pair<Float, Float>, val fin: Pair<Float, Float>,
    val anguloEntrada: Float, val anguloSalida: Float,
    val alto: Float, val ancho: Float, val sobreBase: Float, val bajoBase: Float,
    val inclinacion: Float, val direccion: String, val largo: Float, val trazos: Int
) {
    fun aJson(): JSONObject = JSONObject()
        .put("inicio", par(inicio)).put("fin", par(fin))
        .put("entrada", JSONObject().put("x", r(inicio.first)).put("y", r(inicio.second)).put("angulo", r(anguloEntrada)))
        .put("salida", JSONObject().put("x", r(fin.first)).put("y", r(fin.second)).put("angulo", r(anguloSalida)))
        .put("alto", r(alto)).put("ancho", r(ancho)).put("proporcion", r(if (alto > 0) ancho / alto else 0f))
        .put("sobre_base", r(sobreBase)).put("bajo_base", r(bajoBase))
        .put("inclinacion", r(inclinacion)).put("direccion", direccion).put("largo", r(largo)).put("trazos", trazos)

    companion object {
        private fun r(v: Float) = Math.round(v * 1000.0) / 1000.0
        private fun par(p: Pair<Float, Float>) = JSONArray().put(r(p.first)).put(r(p.second))
        private val VACIAS = Medidas(0f to 0f, 0f to 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, "", 0f, 0)

        fun de(trazos: List<Trazo>): Medidas {
            val con = trazos.filter { it.n > 0 }
            val caja = cajaDe(con) ?: return VACIAS
            // el trazo principal es el más largo: por él entra y sale la escritura
            val p = con.maxBy { it.largo }
            return Medidas(
                inicio = p.x(0) to p.y(0), fin = p.x(p.n - 1) to p.y(p.n - 1),
                anguloEntrada = angulo(p, 0, minOf(p.n - 1, 4)), anguloSalida = angulo(p, maxOf(0, p.n - 5), p.n - 1),
                alto = caja.alto, ancho = caja.ancho, sobreBase = maxOf(0f, -caja.y0), bajoBase = maxOf(0f, caja.y1),
                inclinacion = inclinacion(con), direccion = direccion(p), largo = con.map { it.largo }.sum(), trazos = con.size
            )
        }

        /** Grados con y hacia arriba: 0 = derecha, 90 = arriba. */
        private fun angulo(t: Trazo, a: Int, b: Int): Float =
            (atan2(-(t.y(b) - t.y(a)), t.x(b) - t.x(a)) * 180 / PI).toFloat()

        /** Inclinación media de los tramos que bajan: 0 = vertical, positiva = hacia la derecha. */
        private fun inclinacion(trazos: List<Trazo>): Float {
            var sx = 0f; var sy = 0f
            for (t in trazos) for (i in 1 until t.n) {
                val dx = t.x(i) - t.x(i - 1); val dy = t.y(i) - t.y(i - 1)
                if (dy > 0.8f * hypot(dx, dy)) { sx += dx; sy += dy }
            }
            return if (sy > 0) (atan2(-sx, sy) * 180 / PI).toFloat() else 0f
        }

        /** Secuencia de rumbos del trazo principal en ocho sectores, sin repetir: «S-SE-E-NE». */
        private fun direccion(t: Trazo): String {
            val nombres = arrayOf("E", "NE", "N", "NO", "O", "SO", "S", "SE")
            val paso = maxOf(t.largo / 16f, 0.02f)
            val res = mutableListOf<String>()
            var ax = t.x(0); var ay = t.y(0)
            for (i in 1 until t.n) {
                if (hypot(t.x(i) - ax, t.y(i) - ay) < paso) continue
                val a = atan2(-(t.y(i) - ay).toDouble(), (t.x(i) - ax).toDouble())
                val s = nombres[(Math.round(a / (PI / 4)).toInt() + 8) % 8]
                if (res.lastOrNull() != s) res += s
                ax = t.x(i); ay = t.y(i)
            }
            return res.joinToString("-")
        }
    }
}

/**
 * Reparte lo dibujado en una hoja de práctica entre unidades de guía y píxeles.
 * [base] es la y de la línea base y [xh] la altura de la «a», ambas en píxeles del lienzo.
 */
internal data class Pauta(val x0: Float, val base: Float, val xh: Float) {
    fun aGuia(t: Trazo) = t.transformar { x, y -> (x - x0) / xh to (y - base) / xh }
    fun aLienzo(t: Trazo) = t.transformar { x, y -> x * xh + x0 to y * xh + base }
}

/** ¿Hay algo que valga la pena guardar? Descarta un toque accidental. */
internal fun esMuestraValida(trazos: List<Trazo>, esPunto: Boolean): Boolean {
    if (trazos.isEmpty()) return false
    if (esPunto) return true
    val total = trazos.map { it.largo }.sum()
    return total > 0.25f
}

/** Diseño de línea o recuadro para la respuesta, dibujado alrededor de un ejemplo. */
internal object DisenoRespuesta {
    /** Pasa los trazos del lienzo a coordenadas donde el ejemplo ocupa el cuadrado 0..1. */
    fun normalizar(trazos: List<Trazo>, ejemplo: Caja): List<Trazo> = trazos.map { t ->
        t.transformar { x, y -> (x - ejemplo.x0) / ejemplo.ancho to (y - ejemplo.y0) / ejemplo.alto }
    }

    /** Diseño de arranque cuando la persona quiere ver una forma antes de dibujar la suya. */
    fun ovalo(): Trazo {
        val n = 72
        return Trazo(FloatArray(n * 4) { k ->
            val i = k / 4
            val a = 2 * PI * i / (n - 6) - PI / 2
            when (k % 4) {
                0 -> (0.5 + 0.68 * cos(a)).toFloat()
                1 -> (0.5 + 0.92 * sin(a)).toFloat()
                2 -> -1f
                else -> i * 14f
            }
        })
    }
}

internal fun casiIgual(a: Float, b: Float, e: Float = 1e-3f) = abs(a - b) < e
