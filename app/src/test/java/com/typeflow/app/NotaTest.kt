package com.typeflow.app

import com.typeflow.app.audio.Adts
import com.typeflow.app.audio.TextoConTiempos
import com.typeflow.app.audio.reloj
import com.typeflow.app.datos.EscritorPdf
import com.typeflow.app.datos.EscritorWord
import com.typeflow.app.datos.PaginaPdf
import com.typeflow.app.datos.PalabraEnPagina
import com.typeflow.app.datos.fragmento
import com.typeflow.app.datos.plano
import com.typeflow.app.nota.Alinear
import com.typeflow.app.nota.Ayudas
import com.typeflow.app.nota.Capa
import com.typeflow.app.nota.Clase
import com.typeflow.app.nota.Elemento
import com.typeflow.app.nota.Figura
import com.typeflow.app.nota.Formas
import com.typeflow.app.nota.Goma
import com.typeflow.app.nota.Guia
import com.typeflow.app.nota.Hoja
import com.typeflow.app.nota.Iman
import com.typeflow.app.nota.Lazo
import com.typeflow.app.nota.Linea
import com.typeflow.app.nota.Marco
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.Renglones
import com.typeflow.app.nota.Separacion
import com.typeflow.app.nota.cambio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Lo que Free Notes y el audio deciden sin necesidad de un teléfono. */
class NotaTest {
    private val azar = Random(4)
    /** Un trazo como lo hace una mano: puntos seguidos con un poco de temblor. */
    private fun mano(n: Int, temblor: Float = 1.5f, f: (Float) -> Pair<Float, Float>) = FloatArray(n * 4) { 0f }.also { d ->
        for (i in 0 until n) { val (x, y) = f(i / (n - 1f)); d[i * 4] = x + (azar.nextFloat() - 0.5f) * temblor * 2; d[i * 4 + 1] = y + (azar.nextFloat() - 0.5f) * temblor * 2; d[i * 4 + 2] = 0.6f; d[i * 4 + 3] = 1f }
    }
    private fun raya(id: Long, x0: Float, y0: Float, x1: Float, y1: Float, capa: Int = 1) = Rasgo(id, capa, "tinta:negro", 1f, 1, mano(60, 0f) { t -> x0 + (x1 - x0) * t to y0 + (y1 - y0) * t })
    private fun cuadro(id: Long, x: Float, y: Float, w: Float = 100f, h: Float = 80f) = Figura(id, 1, Clase.Rectangulo, x, y, w, h, 0f, -1, 4f)

    @Test
    fun lasFormasSeOfrecenSoloCuandoLoParecen() {
        val circulo = Formas.reconocer(mano(120) { t -> 500 + 150 * cos(t * 6.4f) to 500 + 150 * sin(t * 6.4f) })
        assertTrue("$circulo", circulo is Formas.Cerrada && circulo.clase == Clase.Elipse && abs(circulo.ancho - circulo.alto) < 1f && abs(circulo.ancho - 300) < 25)
        val recta = Formas.reconocer(mano(80) { t -> 100 + 600 * t to 300 + 12 * t })
        assertTrue("$recta", recta is Formas.Recta && !recta.flecha && recta.y0 == recta.y1)
        val esquinas = listOf(200f to 200f, 600f to 205f, 598f to 480f, 203f to 476f, 200f to 200f)
        val rectangulo = Formas.reconocer(mano(160) { t -> val k = (t * 4).toInt().coerceAtMost(3); val u = t * 4 - k; val (ax, ay) = esquinas[k]; val (bx, by) = esquinas[k + 1]; ax + (bx - ax) * u to ay + (by - ay) * u })
        assertTrue("$rectangulo", rectangulo is Formas.Cerrada && rectangulo.clase == Clase.Rectangulo && abs(rectangulo.ancho - 398) < 25 && abs(rectangulo.alto - 276) < 25)
        // una firma o una letra no se ofrece cambiar por nada
        assertNull(Formas.reconocer(mano(160) { t -> 200 + 400 * t to 400 + 90 * sin(t * 25) }))
    }

    @Test
    fun laGomaParteElTrazoSinTocarLoDemas() {
        val r = raya(1, 100f, 100f, 700f, 100f); var n = 10L
        val l = Goma.partir(r, 400f, 60f, 400f, 140f, 20f) { n++ }!!
        assertEquals(2, l.size)
        assertTrue(l[0].puntos[(l[0].n - 1) * 4] in 370f..382f && l[1].puntos[0] in 418f..430f)
        assertEquals(listOf(r.util, r.semilla), listOf(l[1].util, l[1].semilla))
        assertNull("si no lo toca no cambia", Goma.partir(r, 400f, 300f, 420f, 300f, 20f) { n++ })
    }

    @Test
    fun elLazoEligeLoQueRodea() {
        // lo que está en una capa bloqueada no se elige
        val h = Hoja("a", capas = listOf(Capa(1, "Escritura"), Capa(2, "Fondo", bloqueada = true)), elementos = listOf(raya(1, 200f, 200f, 300f, 220f), cuadro(2, 220f, 300f), cuadro(3, 900f, 900f), raya(4, 210f, 210f, 220f, 230f, capa = 2)))
        val lazo = floatArrayOf(150f, 150f, 420f, 150f, 420f, 420f, 150f, 420f)
        assertEquals(setOf(1L, 2L), Lazo.dentro(h, lazo))
        assertEquals(2L, Lazo.enPunto(h, 220f, 340f, 12f)?.id)
        assertNull(Lazo.enPunto(h, 600f, 600f, 12f))
    }

    @Test
    fun lasGuiasAtraenYSeApagan() {
        val h = Hoja("a", elementos = listOf(cuadro(1, 100f, 100f), cuadro(2, 900f, 300f)), guias = listOf(Guia(true, 500f)))
        val a = Ayudas()
        // su orilla derecha queda a 6 píxeles de la guía: se pega
        val r = Iman.mover(Marco(100f, 100f, 200f, 180f), 294f, 700f, h, setOf(1L), a, 14f)
        assertEquals(300f, r.dx, 0.01f); assertTrue(r.senales.any { it.vertical && it.en == 500f })
        val libre = Iman.mover(Marco(100f, 100f, 200f, 180f), 294f, 700f, h, setOf(1L), a.copy(ajustarGuias = false, alinear = false), 14f)
        assertEquals(294f, libre.dx, 0.01f); assertTrue(libre.senales.isEmpty())
    }

    @Test
    fun alinearYRepartir() {
        val l = listOf(cuadro(1, 100f, 100f), cuadro(2, 260f, 400f), cuadro(3, 700f, 220f))
        val m = Alinear.Arriba.mover(l)
        assertTrue(l.all { e -> val t = m[e.id]; abs(e.y + (t?.f ?: 0f) - 100f) < 0.01f })
    }

    @Test
    fun separarLoElegido() {
        fun con(l: List<Elemento>, aire: Float, columna: Boolean) = Separacion.mover(l, aire, columna).let { m -> l.map { e -> m[e.id]?.let { e.mover(it) } ?: e } }
        // en columna y desordenados: el de arriba se queda, los demás quedan a la misma distancia
        val l = listOf(cuadro(1, 100f, 700f), cuadro(2, 160f, 100f), cuadro(3, 120f, 420f))
        assertTrue(Separacion.enColumna(l))
        val r = con(l, 40f, true).associateBy { it.id }
        assertEquals(100f, (r.getValue(2) as Figura).y, 0.01f)
        assertEquals(40f, r.getValue(3).marco.y0 - r.getValue(2).marco.y1, 0.01f); assertEquals(40f, r.getValue(1).marco.y0 - r.getValue(3).marco.y1, 0.01f)
        assertEquals("a lo ancho no cambia nada", l.map { (it as Figura).x }, listOf(1L, 2L, 3L).map { (r.getValue(it) as Figura).x })
        assertEquals(40f, Separacion.de(r.values.toList(), true)!!, 0.01f)
        // en fila; lo agrupado se mueve junto y el conector no cuenta como pieza
        val c = Linea(9, 1, 200f, 140f, 500f, 140f, -1, 4f, desde = 1, hasta = 2)
        val f = listOf(cuadro(1, 100f, 100f), cuadro(2, 500f, 110f), cuadro(3, 640f, 100f).copia(grupo = 7), cuadro(4, 700f, 130f).copia(grupo = 7), c)
        assertFalse(Separacion.enColumna(f))
        val q = con(f, 0f, false).associateBy { it.id }
        assertEquals(0f, q.getValue(2).marco.x0 - q.getValue(1).marco.x1, 0.01f)
        assertEquals("el grupo conserva su forma", 60f, (q.getValue(4) as Figura).x - (q.getValue(3) as Figura).x, 0.01f)
        assertNull(Separacion.de(listOf(cuadro(1, 0f, 0f)), true)); assertTrue(Separacion.mover(listOf(cuadro(1, 0f, 0f)), 5f, true).isEmpty())
    }

    @Test
    fun soloSeRepintaLoQueCambio() {
        val a = Hoja("a", elementos = listOf(raya(1, 200f, 200f, 300f, 220f), cuadro(2, 800f, 1500f)))
        val b = a.copy(elementos = a.elementos + raya(3, 500f, 500f, 520f, 510f))
        val z = cambio(a, b)!!
        assertTrue(z.contiene(Marco(500f, 500f, 520f, 510f)) && !z.toca(Marco(200f, 200f, 300f, 220f)) && z.alto < 120)
        assertNull("sin cambios no hay nada que pintar", cambio(a, a))
    }

    @Test
    fun unConectorSigueALoQueUne() {
        val c = Linea(5, 1, 200f, 140f, 400f, 340f, -1, 4f, puntaFin = true, desde = 1, hasta = 2)
        val h = Hoja("a", elementos = listOf(cuadro(1, 100f, 100f), cuadro(2, 400f, 300f), c))
        val n = h.cambiar(mapOf(2L to cuadro(2, 900f, 100f)))
        val l = n.elementos.filterIsInstance<Linea>().single()
        assertTrue("${l.x1}", abs(l.x1 - 900f) < 12f && l.x0 in 190f..215f)
        assertEquals("al quitar lo que unía se queda como línea suelta", 0L, h.cambiar(mapOf(2L to null)).elementos.filterIsInstance<Linea>().single().hasta)
    }

    @Test
    fun losTrazosSeRepartenEnRenglones() {
        val l = ArrayList<FloatArray>()
        for (r in 0..2) for (i in 0..11) {
            val x = 100f + i * 46; val y = 200f + r * 70 + i * 0.9f
            val alto = if (i % 4 == 1) 44f else 22f
            l += mano(24, 0.6f) { t -> x + 16 * sin(t * 6) to y - alto * (1 - t) }
            if (i % 5 == 2) l += mano(5, 0.2f) { t -> x + 6 + 4 * t to y - 36 - 5 * t }      // un acento
        }
        val r = Renglones.repartir(l.mapIndexed { i, p -> Renglones.pieza(i, p) })
        assertEquals(listOf(14, 14, 14), r.map { it.size })
        assertEquals((0 until 14).toList(), r[0])
    }

    // ------------------------------------------------------------ audio
    @Test
    fun lasGrabacionesCortadasSePuedenLeer() {
        val f = File.createTempFile("prueba", ".aac")
        f.outputStream().use { s -> repeat(50) { i -> val b = ByteArray(200 + i) { 7 }; s.write(Adts.encabezado(b.size, 44100)); s.write(b) }; s.write(Adts.encabezado(500, 44100)); s.write(ByteArray(120)) }
        val largos = ArrayList<Int>()
        val r = Adts.leer(f) { _, n -> largos += n }!!
        assertEquals("el cuadro que quedó a medias no cuenta", 50, r.cuadros); assertEquals(44100, r.hz); assertEquals((200..249).toList(), largos)
        assertEquals(50 * 1024 * 1000L / 44100, r.ms)
        f.writeBytes(ByteArray(0)); assertNull(Adts.leer(f)); f.delete()
    }

    private fun palabras(texto: String, desde: Long = 0, cada: Long = 500) = texto.split(' ').mapIndexed { i, p -> TextoConTiempos.Palabra(p, desde + i * cada, desde + i * cada + 300, 0.9f) }

    @Test
    fun elTextoCorregidoSigueLlevandoASuMomento() {
        var t = TextoConTiempos.VACIO.mas(palabras("Hoy vemos la drivada de una función."), 4000)
        assertEquals("Hoy vemos la drivada de una función.", t.texto)
        assertEquals(1500L, t.momento(t.texto.indexOf("drivada")))
        // corregir una palabra no mueve las demás
        t = t.editar(t.texto.replace("drivada", "derivada"))
        assertEquals(1500L, t.momento(t.texto.indexOf("derivada"))); assertEquals(2500L, t.momento(t.texto.indexOf("una")))
        // agregar una frase al principio recorre todo
        t = t.editar("Clase 4.\n" + t.texto)
        assertEquals(3000L, t.momento(t.texto.indexOf("función"))); assertEquals(-1L, t.parrafos[0].ms); assertEquals(0L, t.parrafos[1].ms)
        // borrar un pedazo quita solo sus marcas
        t = t.editar(t.texto.replace("la derivada de ", ""))
        assertEquals("Clase 4.\nHoy vemos una función.", t.texto); assertEquals(2500L, t.momento(t.texto.indexOf("una")))
        val r = t.sonando(600)!!; assertEquals("vemos", t.texto.substring(r.first, r.last + 1))
        assertNull(TextoConTiempos.VACIO.sonando(100))
    }

    @Test
    fun losParrafosSiguenLasPausasYLasFrases() {
        var t = TextoConTiempos.VACIO.mas(palabras("Primera idea completa."), 2000)
        t = t.mas(palabras("Después de un silencio largo.", desde = 9000), 12000)
        assertEquals(listOf(0L, 9000L), t.parrafos.map { it.ms })
        // sin silencios, un párrafo termina en un punto cuando ya lleva medio minuto
        val largo = TextoConTiempos.VACIO.mas(palabras((1..30).joinToString(" ") { "va la frase $it." }), 60_000)
        assertTrue(largo.parrafos.size == 2 && largo.texto[largo.parrafos[0].fin - 1] == '.' && largo.parrafos[1].ms in 28_000..32_000)
        val s = largo.srt(60_000)
        assertTrue(s, s.startsWith("1\n00:00:00,000 --> "))
        assertEquals("los subtítulos dicen lo mismo que el texto", largo.texto.replace('\n', ' '), s.trim().split("\n\n").joinToString(" ") { it.lines()[2] })
        assertEquals("[0:00] ", largo.conMomentos().take(7))
    }

    @Test
    fun losSignosVanPegadosASuPalabra() {
        fun une(s: String) = TextoConTiempos.asentar(palabras(s)).joinToString(" ") { it.texto }
        assertEquals("¿Qué es, entonces, una (derivada)?", une("¿ Qué es , entonces, una ( derivada ) ?"))
        assertEquals("un signo suelto al final no se escribe", "bien.", une(". bien. ¿"))
        val l = TextoConTiempos.asentar(palabras("¿ cierto ?"))
        assertEquals(listOf(0L, 1300L), listOf(l.single().ms, l.single().fin))
    }

    @Test
    fun lasPalabrasDudosasDejanDeSerloAlCorregirlas() {
        val t = TextoConTiempos.VACIO.mas(listOf(TextoConTiempos.Palabra("la", 0, 100, 0.9f), TextoConTiempos.Palabra("intejral", 200, 700, 0.3f), TextoConTiempos.Palabra("doble", 800, 1100, 0.4f)), 1200)
        assertEquals(listOf("intejral", "doble"), t.dudosas.map { t.texto.substring(it.first, it.last + 1) })
        val c = t.editar(t.texto.replace("intejral", "integral"))
        assertEquals(listOf("doble"), c.dudosas.map { c.texto.substring(it.first, it.last + 1) })
        assertEquals("1:02:05", reloj(3_725_000)); assertEquals("0:07", reloj(7_400))
    }

    // ------------------------------------------------------------ buscar y exportar
    @Test
    fun buscarNoDistingueAcentos() {
        assertEquals("fisica cuantica", "Física Cuántica".plano())
        val t = "Al principio hablamos de otras cosas y después vimos la segunda ley de Newton, que relaciona fuerza y masa."
        assertTrue(fragmento(t, "LEY de newton")!!.contains("segunda ley de Newton")); assertNull(fragmento(t, "química")); assertNull(fragmento(t, "  "))
    }

    @Test
    fun elPdfLlevaSuTextoYSusMedidas() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0, 17, 8, 0x08, 0x98.toByte(), 0x06, 0xA4.toByte(), 3, 0, 0, 0, 0, 0, 0, 0, 0)
        val s = ByteArrayOutputStream()
        EscritorPdf.escribir(s, 2, "Física") { i -> PaginaPdf(jpg, if (i == 0) 612f else 792f, if (i == 0) 792f else 612f, listOf(PalabraEnPagina("ecuación (1)", 0.1f, 0.2f, 0.4f, 0.24f))) }
        val t = s.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue(t.contains("/MediaBox [0 0 612.00 792.00]") && t.contains("/MediaBox [0 0 792.00 612.00]") && t.contains("/Width 1700 /Height 2200"))
        assertTrue("texto invisible, con acentos y paréntesis", t.contains("3 Tr") && t.contains("(ecuaci\u00f3n \\(1\\) ) Tj"))
        // cada objeto empieza justo donde dice la tabla
        val tabla = t.substring(t.indexOf("xref\n") + 5).lines().drop(2).takeWhile { it.endsWith("n ") }
        assertEquals(10, tabla.size)
        tabla.forEachIndexed { i, r -> assertTrue(t.startsWith("${i + 1} 0 obj", r.take(10).toInt())) }
    }

    @Test
    fun elWordSeAbreYConservaLosSaltos() {
        val s = ByteArrayOutputStream()
        EscritorWord.escribir(s, listOf("Uno < dos & tres\n\nOtro párrafo", "Segunda página"), "Tarea", 215.9f, 279.4f, 20f)
        val partes = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(s.toByteArray())).use { z -> while (true) { val e = z.nextEntry ?: break; partes[e.name] = z.readBytes().decodeToString() } }
        val d = partes.getValue("word/document.xml")
        assertTrue(d.contains("Uno &lt; dos &amp; tres") && Regex("<w:p>").findAll(d).count() == 4 && d.contains("pageBreakBefore") && d.contains("w:w=\"12240\" w:h=\"15840\""))
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        partes.values.forEach { assertNotNull(f.newDocumentBuilder().parse(it.byteInputStream())) }
        assertFalse(EscritorWord.xml("a\u0000b\u0008c").any { it < ' ' })
    }
}
