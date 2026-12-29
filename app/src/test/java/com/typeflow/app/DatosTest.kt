package com.typeflow.app

import androidx.compose.ui.geometry.Offset
import com.typeflow.app.datos.DisenoMarca
import com.typeflow.app.datos.EscritorPdf
import com.typeflow.app.datos.PaginaPdf
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Margenes
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.legible
import com.typeflow.app.datos.nombreArchivo
import com.typeflow.app.datos.tituloDe
import com.typeflow.app.foto.Cuadro
import com.typeflow.app.foto.Marco
import com.typeflow.app.foto.convieneInsistir
import com.typeflow.app.foto.describirFalla
import com.typeflow.app.foto.estaSaturado
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.pantallas.EstadoHoja
import com.typeflow.app.pantallas.Nivel
import com.typeflow.app.pantallas.Seleccion
import com.typeflow.app.pantallas.cuando
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import javax.imageio.ImageIO

class DatosTest {
    @Test
    fun elEstiloVuelveIgual() {
        val e = Estilo(RefTipografia(true, "abc"), "tinta:azul", "espiral", 1.1f, 0.9f, 1.3f, Margenes(20f, 10f, 25f, 15f), "recuadro", "cada", false)
        assertEquals(e, Estilo.deJson(e.aJson().toString()))
        assertEquals("sin márgenes propios manda la hoja", Estilo(), Estilo.deJson(Estilo().aJson().toString()))
        assertEquals("un ajuste dañado no impide abrir la app", Estilo(), Estilo.deJson("{esto no es json"))
        assertEquals(Estilo(), Estilo.deJson(null))
    }

    @Test
    fun elDisenoDelRecuadroVuelveIgual() {
        val d = DisenoMarca(listOf(Trazo(floatArrayOf(-0.1f, -0.2f, -1f, 0f, 1.1f, 1.2f, -1f, 40f))), 3.2f to 1.9f, 1.4f, 0.8f, 0.2f, -0.1f)
        val v = DisenoMarca.deJson(d.aJson().toString())
        assertEquals(d.ref, v.ref); assertEquals(d.grosor, v.grosor); assertEquals(d.tamano, v.tamano); assertEquals(d.dx, v.dx); assertEquals(d.dy, v.dy)
        assertEquals(1, v.trazos.size); assertEquals(1.1f, v.trazos[0].x(1), 1e-4f)
    }

    @Test
    fun elTituloSaleDeLasPrimerasPalabras() {
        assertEquals("Tarea de historia", tituloDe("\n\n  Tarea de   historia \nlo demás", "Texto"))
        assertEquals("Texto", tituloDe("  \n ", "Texto"))
        val largo = tituloDe("Este es un título larguísimo que no cabe completo en la tarjeta del historial", "x")
        assertTrue(largo, largo.length <= 43 && largo.endsWith("…") && !largo.contains(" …"))
    }

    @Test
    fun elTituloDeUnCalculoSeLeeComoSeEscribe() {
        assertEquals("x = (-b ± √(b² - 4ac))/2a", legible("x = \\frac{-b \\pm \\sqrt{b^{2} - 4ac}}{2a}"))
        assertEquals("∫₀¹ x² dx = 1/3", legible("\\int_{0}^{1} x^2 dx = \\frac{1}{3}"))
        assertEquals("³√27 = 3", legible("\\resultado{\\sqrt[3]{27} = 3}"))
        assertEquals("lím(x → 0) sen(x)/x = 1", legible("\\lim_{x \\to 0} \\frac{sen(x)}{x} = 1"))
        assertEquals("A · B = { 1, 2 }", legible("A \\cdot B = \\left\\{ 1, 2 \\right\\}"))
        assertEquals("lo que no es código queda igual", "Total: 25 + 3 = 28", legible("Total: 25 + 3 = 28"))
    }

    @Test
    fun laSaturacionDeGeminiSeExplicaEnEspanol() {
        val lleno = IllegalStateException("This model is currently experiencing high demand. Spikes in demand are usually temporary. Please try again later.")
        assertTrue(estaSaturado(lleno) && describirFalla(lleno, "x").startsWith("Gemini está saturado"))
        val cuota = IllegalStateException("Gemini alcanzó su cuota gratuita o su límite temporal. Inténtalo más tarde.")
        assertFalse("sin cuota no sirve insistir", convieneInsistir(cuota))
        assertTrue(convieneInsistir(lleno) && convieneInsistir(java.net.SocketTimeoutException("timeout")))
        assertFalse("sin señal tampoco", convieneInsistir(java.net.SocketTimeoutException("failed to connect to /1.2.3.4 (port 443) after 20000ms")))
        assertEquals(cuota.message, describirFalla(cuota, "x"))
        assertTrue(describirFalla(java.net.UnknownHostException(), "x").startsWith("No hay conexión"))
    }

    @Test
    fun elNombreDeArchivoEsValido() {
        assertEquals("Tarea de fisica Leyes de Newton", nombreArchivo("Tarea de física: Leyes/de Newton?"))
        assertEquals("Typeflow", nombreArchivo("¿¡!?"))
        assertTrue(nombreArchivo("a".repeat(200)).length <= 48)
    }

    @Test
    fun laFechaSeLeeComoSeDice() {
        val c = Calendar.getInstance().apply { set(2026, 11, 28, 14, 5, 0) }
        val ahora = c.timeInMillis
        assertEquals("hoy, 14:05", cuando(ahora, ahora))
        assertEquals("ayer, 14:05", cuando(ahora - 24 * 3600_000L, ahora))
        assertTrue(cuando(ahora - 40 * 24 * 3600_000L, ahora).contains("nov 2026"))
    }

    @Test
    fun elPdfTieneUnaHojaPorPaginaYSuIndiceEsCorrecto() {
        val hojas = listOf(170 to 220, 220 to 170).mapIndexed { i, (w, h) ->
            File.createTempFile("hoja$i", ".jpg").apply { deleteOnExit(); ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpg", this) }
        }
        val o = ByteArrayOutputStream()
        EscritorPdf.escribir(o, 2, "Tarea (física) ñ \\ č") { i -> PaginaPdf(hojas[i].readBytes(), if (i == 0) 612f else 792f, if (i == 0) 792f else 612f) }
        val b = o.toByteArray()
        val s = String(b, Charsets.ISO_8859_1)
        assertTrue(s.startsWith("%PDF-1.") && s.trimEnd().endsWith("%%EOF"))
        assertTrue(s.contains("/Count 2")); assertEquals(2, Regex("/Type /Page ").findAll(s).count())
        assertTrue(s.contains("/Width 170 /Height 220") && s.contains("/Width 220 /Height 170"))
        assertTrue(s.contains("/MediaBox [0 0 612.00 792.00]"))
        // cada entrada de la tabla apunta de verdad al inicio de su objeto
        val xref = Regex("startxref\\n(\\d+)").find(s)!!.groupValues[1].toInt()
        assertTrue(s.startsWith("xref", xref))
        val entradas = Regex("(\\d{10}) 00000 n ").findAll(s.substring(xref)).map { it.groupValues[1].toInt() }.toList()
        assertEquals(10, entradas.size)
        entradas.forEachIndexed { i, p -> assertTrue("objeto ${i + 1}", s.startsWith("${i + 1} 0 obj", p)) }
        // el título se guarda en UTF-16
        assertTrue(s.contains("/Title <FEFF" + "Tarea (física) ñ \\ č".toByteArray(Charsets.UTF_16BE).joinToString("") { "%02X".format(it.toInt() and 0xFF) } + ">"))
        // la imagen va sin recomprimir
        assertTrue(s.contains(String(hojas[0].readBytes(), Charsets.ISO_8859_1)))
    }

    @Test
    fun elAreaDeLaFotoNoSePuedeCruzar() {
        assertTrue(Cuadro.de(Marco(0.1f, 0.1f, 0.9f, 0.9f)).valido())
        assertTrue("inclinada sí", Cuadro(listOf(Offset(.2f, .1f), Offset(.9f, .2f), Offset(.8f, .9f), Offset(.1f, .8f))).valido())
        assertFalse("cruzada no", Cuadro(listOf(Offset(.9f, .1f), Offset(.1f, .1f), Offset(.9f, .9f), Offset(.1f, .9f))).valido())
        assertFalse("aplastada no", Cuadro(listOf(Offset(.1f, .5f), Offset(.9f, .5f), Offset(.9f, .501f), Offset(.1f, .501f))).valido())
    }

    @Test
    fun elEditorEncuentraLoQueHayBajoElDedo() {
        fun q(x0: Int, y0: Int, x1: Int, y1: Int) = "[$x0,$y0,$x1,$y0,$x1,$y1,$x0,$y1]"
        fun pal(i: Int, t: String, x: Int, y: Int) = """{"i":$i,"t":"$t","q":${q(x, y, x + 100, y + 40)},"l":[{"i":0,"c":"${t[0]}","q":${q(x, y, x + 45, y + 40)},"t":""},{"i":2,"c":"${t[1]}","q":${q(x + 50, y, x + 100, y + 40)},"t":"tinta:rojo"}]}"""
        fun ren(i: Int, y: Int) = """{"i":$i,"t":"ab cd","q":${q(100, y, 320, y + 40)},"k":"texto","p":[${pal(0, "ab", 100, y)},${pal(1, "cd", 220, y)}],"e":false,"x":100,"y":${y + 40},"m":false}"""
        val e = EstadoHoja.de(JSONObject("""{"pagina":0,"paginas":1,"ancho":1700,"alto":2200,"tinta":"grafito:HB","modo":"texto","renglones":[${ren(0, 200)},${ren(1, 262)}],"deshacer":false,"rehacer":false,"movidos":false,"cambios":false}"""))
        assertEquals(Seleccion(Nivel.RENGLON, 1), e.en(150f, 280f, Nivel.RENGLON, 20f))
        assertEquals(Seleccion(Nivel.PALABRA, 0, 1), e.en(250f, 220f, Nivel.PALABRA, 20f))
        assertEquals(Seleccion(Nivel.LETRA, 0, 1, 2), e.en(300f, 220f, Nivel.LETRA, 20f))
        assertEquals("un poco afuera también vale", Seleccion(Nivel.PALABRA, 0, 0), e.en(100f, 190f, Nivel.PALABRA, 20f))
        assertNull(e.en(900f, 900f, Nivel.PALABRA, 20f))
        assertEquals("cd", e.texto(Seleccion(Nivel.PALABRA, 1, 1)))
        assertEquals("entre las dos palabras", 0 to 1, e.hueco(210f, 220f))
        assertEquals("después de la última", 1 to 2, e.hueco(350f, 280f))
        assertNull("en lo vacío se escribe libre", e.hueco(300f, 1200f))
    }

    @Test
    fun unaTipografiaIncluidaNoEsUnaPropia() {
        assertEquals(RefTipografia(false, "Jorge"), RefTipografia.de("incluida:Jorge"))
        assertEquals(RefTipografia(true, "a1"), RefTipografia.de("propia:a1"))
        assertEquals(RefTipografia.INICIAL, RefTipografia.de(null))
        assertEquals("simbolos", Tipografias.SIMBOLOS)
        assertTrue(Perfil("a", "b", Perfil.CURSIVA, 0, 0).esCursiva)
    }
}
