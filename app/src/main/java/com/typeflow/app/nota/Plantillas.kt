package com.typeflow.app.nota

import com.typeflow.app.Nucleo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/** Una hoja preparada para empezar. */
internal class Plantilla(val id: String, val nombre: String, val modificada: Long, val imagenes: File?, private val hacer: () -> Hoja) {
    fun hoja(): Hoja = hacer()

    suspend fun aplicar(s: SesionNota, n: Nucleo) {
        val h = hoja()
        if (imagenes != null) withContext(Dispatchers.IO) { s.carpeta.imagenes.mkdirs(); (h.elementos.filterIsInstance<Foto>().map { it.archivo } + h.papel.imagen).filter { it.isNotEmpty() }.forEach { f -> val d = File(s.carpeta.imagenes, f); if (!d.isFile) File(imagenes, f).takeIf { it.isFile }?.copyTo(d) } }
        n.tintaLista()
        s.plantilla(h)
    }
}

/** Las plantillas de la persona, cada una en su carpeta, y las que trae la app. */
internal class Plantillas(raiz: File) {
    private val base = File(raiz, "plantillas")
    private val _todas = MutableStateFlow<List<Plantilla>>(emptyList())
    val todas: StateFlow<List<Plantilla>> = _todas

    suspend fun cargar() = withContext(Dispatchers.IO) {
        _todas.value = base.listFiles { f -> File(f, "hoja.tfh").isFile }.orEmpty().mapNotNull { c ->
            runCatching {
                val o = JSONObject(File(c, "datos.json").readText())
                Plantilla(c.name, o.getString("nombre"), o.getLong("modificada"), File(c, "imagenes")) { Archivo.leer(File(c, "hoja.tfh").readBytes()) }
            }.getOrNull()
        }.sortedByDescending { it.modificada }
    }

    /** Lo que ya tiene la hoja queda en su sitio; quien la use escribe encima, en su propia capa. */
    suspend fun guardar(nombre: String, h: Hoja, imagenes: File) {
        withContext(Dispatchers.IO) {
            val c = File(base, UUID.randomUUID().toString().take(12))
            val usadas = (h.elementos.filterIsInstance<Foto>().map { it.archivo } + h.papel.imagen).filter { it.isNotEmpty() }
            File(c, "imagenes").mkdirs()
            usadas.forEach { File(imagenes, it).copyTo(File(File(c, "imagenes"), it), overwrite = true) }
            // una grabación pertenece a su nota: no viaja con la plantilla
            File(c, "hoja.tfh").writeBytes(Archivo.escribir(h.copy(id = "plantilla", elementos = h.elementos.filter { it !is MarcaDeAudio })))
            datos(c, nombre)
        }
        cargar()
    }
    suspend fun renombrar(p: Plantilla, nombre: String) { withContext(Dispatchers.IO) { datos(File(base, p.id), nombre.ifEmpty { p.nombre }) }; cargar() }
    suspend fun eliminar(p: Plantilla) { withContext(Dispatchers.IO) { File(base, p.id).deleteRecursively() }; cargar() }
    private fun datos(c: File, nombre: String) = com.typeflow.app.datos.guardarTexto(File(c, "datos.json"), JSONObject().put("nombre", nombre.ifEmpty { "Plantilla" }).put("modificada", System.currentTimeMillis()).toString())

    companion object {
        val INCLUIDAS: List<Plantilla> = listOf(
            "semana" to "Planificador semanal", "calendario" to "Calendario del mes", "tareas" to "Lista de tareas", "escolar" to "Apuntes escolares", "universidad" to "Apuntes universitarios", "cornell" to "Método Cornell", "grabada" to "Clase grabada",
            "mate" to "Matemáticas", "flujo" to "Diagrama de flujo", "organizador" to "Organizador gráfico", "mapa" to "Mapa conceptual", "estudio" to "Hoja de estudio", "comparar" to "Cuadro comparativo", "tiempo" to "Línea del tiempo"
        ).map { (id, nombre) -> Plantilla(id, nombre, 1, null) { Incluidas.hacer(id) } }
    }
}

/** Las que trae la app, dibujadas con los mismos elementos que puede poner cualquiera. */
private object Incluidas {
    private const val TINTA = 0xFF3B424D.toInt()
    private const val SUAVE = 0xFF7C8591.toInt()
    private const val RAYA = 0xFFC5CDD8.toInt()
    private const val AZUL = 0xFF2F63AE.toInt()
    private const val AZULITO = 0xFFE7EFFA.toInt()
    private const val AMARILLITO = 0xFFFFF4D2.toInt()

    /** Dibuja en una capa bloqueada, para que escribir y borrar encima no la toque. */
    private class Taller(val papel: Papel, val suelta: Boolean = false) {
        val e = ArrayList<Elemento>()
        private var id = 1L
        val w = papel.ancho; val h = papel.alto
        fun linea(x0: Float, y0: Float, x1: Float, y1: Float, g: Float = 2.4f, c: Int = RAYA, l: Lineado = Lineado.Continua) { e += Linea(id++, 1, x0, y0, x1, y1, c, g, l) }
        fun caja(x: Float, y: Float, a: Float, b: Float, clase: Clase = Clase.Redondeado, c: Int = RAYA, g: Float = 2.6f, relleno: Int = 0): Long { e += Figura(id, 1, clase, x, y, a, b, 0f, c, g, relleno); return id++ }
        fun texto(t: String, x: Float, y: Float, a: Float, tam: Float = 34f, c: Int = TINTA, fuerte: Boolean = false, al: Alineado = Alineado.Izquierda): Long { e += Letrero(id, 1, t, x, y, a, tam * 1.24f * t.count { it == '\n' }.plus(1), tamano = tam, color = c, negrita = fuerte, alineado = al); return id++ }
        fun une(a: Long, b: Long, forma: Linea.Forma = Linea.Forma.Recta, flecha: Boolean = true, c: Int = SUAVE) {
            val p = e.first { it.id == a }; val q = e.first { it.id == b }
            e += Conexiones.acomodar(Linea(id++, 1, 0f, 0f, 0f, 0f, c, 4f, puntaFin = flecha, forma = forma, desde = a, hasta = b), p, q)
        }
        fun hoja() = if (suelta) Hoja("p", papel, listOf(Capa(1, "Escritura")), e) else Hoja("p", papel, listOf(Capa(1, "Plantilla", bloqueada = true), Capa(2, "Escritura")), e)
    }

    private val CARTA = Papel(patron = Patron.Blanco, margen = false, izquierdo = mm(15f), derecho = mm(15f), superior = mm(15f), inferior = mm(15f))
    private val DIAS = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")

    fun hacer(id: String): Hoja = when (id) {
        "semana" -> semana(); "calendario" -> calendario(); "tareas" -> tareas(); "escolar" -> escolar(); "universidad" -> universidad(); "cornell" -> cornell(); "grabada" -> grabada(); "mate" -> mate()
        "flujo" -> flujo(); "organizador" -> organizador(); "mapa" -> mapa(); "estudio" -> estudio(); "comparar" -> comparar(); else -> tiempo()
    }

    private fun semana() = Taller(CARTA).run {
        val m = 110f
        texto("Semana", m, 96f, 500f, 64f, fuerte = true)
        texto("del", 700f, 126f, 80f, 32f, SUAVE); linea(770f, 160f, 1080f, 160f); texto("al", 1110f, 126f, 60f, 32f, SUAVE); linea(1160f, 160f, w - m, 160f)
        val a = (w - 2 * m - 30f) / 2; val b = 470f
        DIAS.plus("Pendientes").forEachIndexed { i, d ->
            val x = m + (i % 2) * (a + 30f); val y = 220f + (i / 2) * (b + 24f)
            caja(x, y, a, b, relleno = if (i == 7) AMARILLITO else 0); texto(d, x + 26f, y + 18f, a - 40f, 32f, if (i in 5..6) SUAVE else AZUL, true)
            for (k in 0..5) linea(x + 26f, y + 122f + k * 60f, x + a - 26f, y + 122f + k * 60f, 1.6f)
        }
        hoja()
    }

    private fun calendario() = Taller(CARTA.girado()).run {
        val es = Locale("es", "MX")
        val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
        val mes = c.getDisplayName(Calendar.MONTH, Calendar.LONG_STANDALONE, es) ?: c.getDisplayName(Calendar.MONTH, Calendar.LONG, es).orEmpty()
        val m = 100f; val a = (w - 2 * m) / 7; val y0 = 270f; val b = (h - y0 - 90f) / 6
        texto("${mes.replaceFirstChar { it.uppercase() }} ${c.get(Calendar.YEAR)}", m, 80f, 1200f, 76f, fuerte = true)
        DIAS.forEachIndexed { i, d -> texto(d, m + i * a, 208f, a, 30f, if (i > 4) SUAVE else AZUL, true, Alineado.Centro) }
        caja(m, y0, w - 2 * m, b * 6, Clase.Rectangulo, RAYA, 3f)
        for (i in 1..6) linea(m + i * a, y0, m + i * a, y0 + b * 6)
        for (j in 1..5) linea(m, y0 + j * b, w - m, y0 + j * b)
        val primero = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7                // el lunes es el primero
        for (d in 1..c.getActualMaximum(Calendar.DAY_OF_MONTH)) { val k = primero + d - 1; texto("$d", m + (k % 7) * a + 16f, y0 + (k / 7) * b + 10f, 90f, 34f, if (k % 7 > 4) SUAVE else TINTA) }
        hoja()
    }

    private fun tareas() = Taller(CARTA).run {
        texto("Tareas", 130f, 110f, 700f, 66f, fuerte = true); texto("Fecha", 1050f, 140f, 160f, 32f, SUAVE); linea(1160f, 176f, w - 130f, 176f)
        texto("Lo más importante", 130f, 236f, 700f, 32f, AZUL, true)
        caja(130f, 288f, w - 260f, 290f, relleno = AMARILLITO)
        for (i in 0..2) { caja(166f, 318f + i * 82f, 44f, 44f, Clase.Redondeado, TINTA, 3f, -1); linea(236f, 366f + i * 82f, w - 166f, 366f + i * 82f, 1.8f, 0xFFD9C277.toInt()) }
        for (i in 0..18) { val y = 640f + i * 76f; caja(134f, y, 40f, 40f, Clase.Redondeado, SUAVE, 2.6f); linea(200f, y + 46f, w - 130f, y + 46f, 1.8f) }
        hoja()
    }

    private fun escolar() = Taller(CARTA.copy(patron = Patron.Rayas, margen = true, izquierdo = mm(25f), superior = 420f)).run {
        texto("Materia", 230f, 96f, 200f, 32f, AZUL, true); linea(370f, 134f, 1080f, 134f); texto("Fecha", 1120f, 96f, 140f, 32f, AZUL, true); linea(1230f, 134f, w - 90f, 134f)
        texto("Tema", 230f, 186f, 200f, 32f, AZUL, true); linea(370f, 224f, w - 90f, 224f)
        caja(230f, 268f, w - 320f, 92f, relleno = AZULITO, c = 0xFFB9CDE6.toInt()); texto("Hoy aprendo a", 256f, 292f, 260f, 28f, AZUL)
        hoja()
    }

    private fun universidad() = Taller(CARTA.copy(patron = Patron.Rayas, margen = false, superior = 400f, inferior = 470f, paso = mm(7f))).run {
        texto("Curso", 110f, 84f, 160f, 28f, SUAVE); linea(200f, 118f, 900f, 118f); texto("Profesor", 940f, 84f, 160f, 28f, SUAVE); linea(1064f, 118f, w - 110f, 118f)
        texto("Tema", 110f, 156f, 160f, 28f, SUAVE); linea(200f, 190f, 1240f, 190f); texto("Fecha", 1280f, 156f, 120f, 28f, SUAVE); linea(1370f, 190f, w - 110f, 190f)
        texto("Ideas principales", 110f, 262f, 700f, 40f, AZUL, true)
        caja(110f, h - 430f, w - 220f, 330f, relleno = AZULITO, c = 0xFFB9CDE6.toInt()); texto("Resumen y dudas para la próxima clase", 142f, h - 406f, 900f, 28f, AZUL, true)
        hoja()
    }

    private fun cornell() = Taller(CARTA.copy(patron = Patron.Rayas, margen = false, superior = 330f, inferior = 480f)).run {
        val x = 560f; val y = h - 460f
        texto("Tema", 110f, 96f, 160f, 30f, SUAVE); linea(200f, 134f, 1160f, 134f); texto("Fecha", 1200f, 96f, 140f, 30f, SUAVE); linea(1300f, 134f, w - 110f, 134f)
        texto("Preguntas y palabras clave", 110f, 214f, 440f, 30f, AZUL, true); texto("Apuntes", x + 36f, 214f, 500f, 30f, AZUL, true)
        linea(90f, 270f, w - 90f, 270f, 4f, AZUL); linea(x, 270f, x, y, 4f, AZUL); linea(90f, y, w - 90f, y, 4f, AZUL)
        texto("Resumen", 110f, y + 26f, 500f, 30f, AZUL, true)
        for (i in 0..4) linea(110f, y + 130f + i * 63f, w - 110f, y + 130f + i * 63f, 1.7f, 0xFFB9CDE6.toInt())
        hoja()
    }

    /** Para tomar apuntes mientras se graba: el momento a la izquierda y, abajo, lo que hay que volver a oír. En el recuadro cabe la marca de la grabación. */
    private fun grabada() = Taller(CARTA.copy(patron = Patron.Rayas, margen = false, superior = 480f, inferior = 480f)).run {
        val m = 110f; val x = 340f; val y = h - 460f; val c = w - m - 440f
        texto("Clase", m, 96f, 160f, 30f, SUAVE); linea(210f, 134f, c - 50f, 134f)
        texto("Tema", m, 178f, 160f, 30f, SUAVE); linea(210f, 216f, c - 50f, 216f)
        texto("Fecha", m, 260f, 160f, 30f, SUAVE); linea(210f, 298f, c - 50f, 298f)
        caja(c, 92f, 440f, 208f, relleno = AZULITO, c = 0xFFB9CDE6.toInt()); texto("Grabación", c + 30f, 112f, 380f, 30f, AZUL, true)
        texto("Minuto", m, 364f, 220f, 30f, AZUL, true); texto("Lo importante", x + 36f, 364f, 600f, 30f, AZUL, true)
        linea(90f, 420f, w - 90f, 420f, 4f, AZUL); linea(x, 420f, x, y, 4f, AZUL); linea(90f, y, w - 90f, y, 4f, AZUL)
        texto("Lo que quiero volver a oír o preguntar", m, y + 26f, 900f, 30f, AZUL, true)
        for (i in 0..4) linea(m, y + 130f + i * 63f, w - m, y + 130f + i * 63f, 1.7f, 0xFFB9CDE6.toInt())
        hoja()
    }

    private fun mate() = Taller(CARTA.copy(patron = Patron.Cuadros, paso = mm(5f), margen = false, izquierdo = mm(5f), superior = mm(5f))).run {
        caja(79f, 79f, w - 158f, 158f, Clase.Rectangulo, 0xFFB9CDE6.toInt(), 3f, -1)
        texto("Ejercicio", 110f, 104f, 200f, 30f, AZUL, true); linea(270f, 142f, 1100f, 142f); texto("Fecha", 1140f, 104f, 130f, 30f, AZUL, true); linea(1240f, 142f, w - 110f, 142f); texto("Tema", 110f, 172f, 200f, 30f, AZUL, true); linea(270f, 210f, w - 110f, 210f)
        val x = w - 79f - 433f
        caja(x, 276f, 433f, h - 276f - 79f, Clase.Rectangulo, 0xFFB9CDE6.toInt(), 3f); texto("Operaciones aparte", x + 24f, 294f, 380f, 28f, SUAVE)
        hoja()
    }

    private fun flujo() = Taller(CARTA.copy(patron = Patron.Puntos, paso = mm(5f)), suelta = true).run {
        texto("Diagrama de flujo", 130f, 100f, 900f, 52f, fuerte = true)
        fun nodo(t: String, clase: Clase, cx: Float, cy: Float, a: Float, b: Float, r: Int): Long { val i = caja(cx - a / 2, cy - b / 2, a, b, clase, TINTA, 4f, r); texto(t, cx - a / 2 + 10f, cy - 22f, a - 20f, 34f, al = Alineado.Centro); return i }
        val ini = nodo("Inicio", Clase.Elipse, 640f, 330f, 320f, 130f, 0xFFE5F3E6.toInt()); val p1 = nodo("Primer paso", Clase.Rectangulo, 640f, 580f, 420f, 150f, AZULITO)
        val d = nodo("¿Se cumple?", Clase.Rombo, 640f, 900f, 500f, 280f, AMARILLITO); val p2 = nodo("Si sí, seguir", Clase.Rectangulo, 640f, 1240f, 420f, 150f, AZULITO)
        val p3 = nodo("Si no, corregir", Clase.Rectangulo, 1270f, 900f, 420f, 150f, 0xFFFBE6E8.toInt()); val fin = nodo("Fin", Clase.Elipse, 640f, 1500f, 320f, 130f, 0xFFE5F3E6.toInt())
        une(ini, p1); une(p1, d); une(d, p2); une(d, p3); une(p2, fin); une(p3, p1, Linea.Forma.Codo)
        texto("Sí", 666f, 1064f, 80f, 32f, AZUL, true); texto("No", 930f, 846f, 80f, 32f, 0xFFC43D4B.toInt(), true)
        hoja()
    }

    private fun organizador() = Taller(CARTA.girado(), suelta = true).run {
        val a = 600f; val b = 420f
        val c = caja(w / 2 - 300f, h / 2 - 120f, 600f, 240f, Clase.Elipse, AZUL, 5f, AZULITO); texto("Tema central", w / 2 - 260f, h / 2 - 28f, 520f, 46f, AZUL, true, Alineado.Centro)
        listOf("¿Qué?" to (110f to 110f), "¿Quién?" to (w / 2 - a / 2 to 110f), "¿Cuándo?" to (w - 110f - a to 110f), "¿Dónde?" to (110f to h - 110f - b), "¿Por qué?" to (w / 2 - a / 2 to h - 110f - b), "¿Cómo?" to (w - 110f - a to h - 110f - b)).forEach { (t, p) ->
            val i = caja(p.first, p.second, a, b, c = SUAVE, g = 3.4f, relleno = -1); texto(t, p.first + 30f, p.second + 22f, a - 60f, 36f, fuerte = true); une(c, i, flecha = false)
        }
        hoja()
    }

    private fun mapa() = Taller(CARTA.girado(), suelta = true).run {
        val c = caja(w / 2 - 290f, h / 2 - 110f, 580f, 220f, Clase.Elipse, 0xFFB98A00.toInt(), 5f, AMARILLITO); texto("Concepto", w / 2 - 250f, h / 2 - 28f, 500f, 48f, fuerte = true, al = Alineado.Centro)
        val colores = listOf(0xFFE7EFFA, 0xFFE5F3E6, 0xFFFBE6E8, 0xFFEEE8F8, 0xFFE4F4F4, 0xFFFFEBD6).map { it.toInt() }
        listOf(330f to 330f, w - 330f to 330f, 280f to h / 2, w - 280f to h / 2, 330f to h - 330f, w - 330f to h - 330f).forEachIndexed { i, (x, y) ->
            val k = caja(x - 210f, y - 80f, 420f, 160f, Clase.Redondeado, SUAVE, 3.4f, colores[i]); texto("Idea ${i + 1}", x - 190f, y - 24f, 380f, 38f, al = Alineado.Centro); une(c, k, Linea.Forma.Curva)
        }
        hoja()
    }

    private fun estudio() = Taller(CARTA).run {
        val m = 110f; val a = w - 2 * m; val mitad = (a - 30f) / 2
        texto("Hoja de estudio", m, 90f, 900f, 60f, fuerte = true); texto("Examen", 1130f, 120f, 160f, 30f, SUAVE); linea(1260f, 154f, w - m, 154f)
        fun bloque(t: String, x: Float, y: Float, b: Float, c: Float, relleno: Int = 0) { caja(x, y, b, c, relleno = relleno); texto(t, x + 26f, y + 20f, b - 50f, 32f, AZUL, true); var l = y + 124f; while (l < y + c - 20f) { linea(x + 26f, l, x + b - 26f, l, 1.6f); l += 60f } }
        bloque("Lo que tengo que saber", m, 210f, a, 400f); bloque("Conceptos clave", m, 640f, mitad, 560f); bloque("Fórmulas y datos", m + mitad + 30f, 640f, mitad, 560f, AZULITO); bloque("Lo que todavía no entiendo", m, 1230f, a, 420f, AMARILLITO)
        texto("Repasos", m, 1690f, 400f, 32f, AZUL, true)
        listOf("Hoy", "Mañana", "En 3 días", "En 1 semana", "En 1 mes").forEachIndexed { i, t -> val x = m + i * a / 5; caja(x, 1750f, 46f, 46f, c = SUAVE, g = 3f); texto(t, x + 62f, 1754f, 230f, 28f) }
        for (i in 0..3) linea(m, 1880f + i * 62f, w - m, 1880f + i * 62f, 1.6f)
        hoja()
    }

    private fun comparar() = Taller(CARTA).run {
        val m = 110f; val x1 = 460f; val x2 = (w - m - x1) / 2 + x1
        texto("Cuadro comparativo", m, 90f, 1000f, 56f, fuerte = true)
        caja(m, 210f, w - 2 * m, 130f, Clase.Rectangulo, RAYA, 3f, AZULITO); caja(m, 210f, w - 2 * m, h - 330f, Clase.Rectangulo, RAYA, 3f)
        linea(x1, 210f, x1, h - 120f, 3f); linea(x2, 210f, x2, h - 120f, 3f)
        texto("Aspecto", m + 24f, 254f, 300f, 32f, AZUL, true); texto("A", x1 + 24f, 254f, 300f, 32f, AZUL, true); texto("B", x2 + 24f, 254f, 300f, 32f, AZUL, true)
        for (i in 0..6) linea(m, 340f + i * (h - 460f) / 7, w - m, 340f + i * (h - 460f) / 7, 2.4f)
        hoja()
    }

    private fun tiempo() = Taller(CARTA.girado(), suelta = true).run {
        texto("Línea del tiempo", 120f, 90f, 1000f, 56f, fuerte = true)
        val y = h / 2 + 40f
        e += Linea(9000, 1, 110f, y, w - 110f, y, TINTA, 7f, puntaFin = true)
        for (i in 0..4) {
            val x = 300f + i * (w - 640f) / 4; val arriba = i % 2 == 0
            val p = caja(x - 20f, y - 20f, 40f, 40f, Clase.Elipse, AZUL, 5f, -1)
            val b = caja(x - 190f, if (arriba) y - 470f else y + 150f, 380f, 320f, c = SUAVE, g = 3.2f, relleno = -1); texto("Fecha", x - 164f, (if (arriba) y - 470f else y + 150f) + 20f, 330f, 34f, AZUL, true); une(p, b, flecha = false)
        }
        hoja()
    }
}
