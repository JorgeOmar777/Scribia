package com.typeflow.app

import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Salida
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.motor.Motor
import com.typeflow.app.nota.Archivo
import com.typeflow.app.nota.Capa
import com.typeflow.app.nota.CarpetaNota
import com.typeflow.app.nota.Clase
import com.typeflow.app.nota.Figura
import com.typeflow.app.nota.Foto
import com.typeflow.app.nota.Hoja
import com.typeflow.app.nota.Letrero
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.nota.Nota
import com.typeflow.app.nota.Papel
import com.typeflow.app.nota.Patron
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.mm
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Free Notes con dedos de verdad: escribir, borrar, elegir, mover, textos, formas, hojas, capas, exportar y leer lo escrito. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NotasTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() { esperarMotor(); nucleo.ajustes.soloLapiz = false }

    private fun ir(p: Pantalla, dato: String = "", extra: String = "") { regla.runOnIdle { regla.activity.navegador.ir(p, dato, extra) }; regla.pausa(500) }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty()
    private fun esta(etiqueta: String) = regla.onAllNodesWithTag(etiqueta).fetchSemanticsNodes().isNotEmpty()
    private fun icono(n: String) = regla.pulsar(hasContentDescription(n))
    private fun boton(n: String) = regla.pulsar(hasText(n))
    private val lienzo get() = regla.vista(LienzoNota::class.java)
    /** La hoja que está en la pantalla. */
    private fun hoja(): Hoja = regla.runOnIdle { lienzo.hoja!! }
    private fun abierta() = regla.esperar("nota abierta", 60) { regla.activity.navegador.actual.pantalla == Pantalla.Nota && esta("nota") && regla.runOnIdle { lienzo.hoja != null && lienzo.width > 0 } }
    private fun notas() = runBlocking { nucleo.trabajos.todos.first() }.filter { it.tipo == Tipo.NOTA }
    private fun guardada(t: Trabajo) = CarpetaNota(nucleo.trabajos.carpeta(t)).leer()

    /** Pasa el dedo por unos puntos de la hoja, dados en píxeles de la hoja. */
    private fun dedo(puntos: List<Pair<Float, Float>>, espera: Long = 0) {
        val l = regla.runOnIdle { val v = lienzo; puntos.map { (x, y) -> v.enPantalla(x, y) } }
        regla.onNodeWithTag("nota").performTouchInput { down(Offset(l[0].first, l[0].second)); if (espera > 0) advanceEventTime(espera); for ((x, y) in l.drop(1)) moveTo(Offset(x, y), 8); up(); advanceEventTime(60) }
        regla.pausa(120)
    }
    private fun raya(x0: Float, y0: Float, x1: Float, y1: Float) = (0..30).map { val t = it / 30f; x0 + (x1 - x0) * t to y0 + (y1 - y0) * t }
    private fun onda(x: Float, y: Float) = (0..60).map { x + it * 9f to y + 34f * sin(it / 4f) }

    private fun nueva() {
        ir(Pantalla.Notas)
        regla.pulsar(hasTestTag("nueva"))
        abierta()
        regla.pausa(700)
    }

    @Test
    fun a1_escribirBorrarDeshacerYGuardar() {
        nueva()
        val antes = notas().size
        for (k in 0..2) dedo(onda(400f, 420f + k * 190))
        assertEquals(3, hoja().elementos.size)
        // lápiz de verdad, y otro color
        boton("Real"); icono("4B")
        dedo(onda(400f, 1000f))
        assertEquals("grafito:4B", (hoja().elementos.last() as Rasgo).util)
        boton("Digital"); icono("Azul")
        dedo(onda(400f, 1190f))
        assertEquals("tinta:azul", (hoja().elementos.last() as Rasgo).util)
        regla.captura("n1_escrita", 700)
        // goma: el trazo completo
        icono("Borrar trazos"); boton("Trazo completo")
        dedo(raya(600f, 340f, 620f, 500f))
        assertEquals(4, hoja().elementos.size)
        icono("Deshacer"); assertEquals(5, hoja().elementos.size)
        icono("Rehacer"); assertEquals(4, hoja().elementos.size)
        icono("Deshacer")
        // goma: solo lo que toca, parte el trazo en dos
        boton("Solo lo que toca")
        dedo(raya(660f, 520f, 660f, 720f))
        assertEquals(6, hoja().elementos.size)
        icono("Deshacer"); assertEquals(5, hoja().elementos.size)
        // otra hoja y un nombre
        icono("Agregar hoja")
        regla.esperar("segunda hoja") { hay("2/2") }
        icono("Escribir")
        dedo(onda(300f, 700f))
        ir(Pantalla.Inicio)
        regla.esperar("nota en la biblioteca") { notas().size == antes + 1 }
        val t = notas().maxBy { it.modificado }
        regla.esperar("dos hojas guardadas") { runBlocking { nucleo.trabajos.uno(t.id)!!.paginas } == 2 }
        val n = guardada(t)
        assertEquals(listOf(5, 1), n.hojas.map { it.elementos.size })
        runBlocking { nucleo.trabajos.renombrar(t.id, "Nota de prueba") }
        // al volver está igual, trazo por trazo
        ir(Pantalla.Nota, t.id.toString()); abierta()
        regla.esperar("mismos trazos") { hoja().elementos.size == 5 }
        val a = n.hojas[0].elementos[0] as Rasgo; val b = hoja().elementos[0] as Rasgo
        assertArrayEquals(a.puntos, b.puntos, 0f)
        // quitar una hoja con todo lo que tiene también se deshace
        icono("Más opciones"); boton("Hojas")
        icono("Opciones de la hoja 1"); boton("Quitar")
        regla.esperar("pregunta antes") { hay("¿Quitar la hoja 1?") }
        boton("Quitar")
        regla.esperar("queda la otra hoja") { !hay("1/2") && !hay("2/2") && hoja().elementos.size == 1 }
        icono("Cerrar"); icono("Deshacer")
        regla.esperar("volvió con lo suyo") { hay("1/2") && hoja().elementos.size == 5 }
    }

    @Test
    fun a2_elegirMoverYFormas() {
        nueva()
        // con las formas activadas, un círculo a mano se ofrece como círculo
        icono("Más opciones"); boton("Guías y ajustes")
        boton("Figuras inteligentes")
        icono("Cerrar")
        dedo((0..90).map { 800f + 220 * cos(it / 14f) to 900f + 220 * sin(it / 14f) })
        regla.esperar("oferta") { hay("¿Cambiar por un círculo?") }
        regla.captura("n2_oferta", 300)
        assertTrue("mientras no se acepte es un trazo", hoja().elementos.single() is Rasgo)
        boton("Cambiar")
        val f = hoja().elementos.single() as Figura
        assertTrue(f.clase == Clase.Elipse && abs(f.ancho - f.alto) < 1f && abs(f.ancho - 440f) < 40f)
        // elegirlo y moverlo no activa otra herramienta
        icono("Elegir y mover")
        dedo(listOf(800f to 690f))
        regla.esperar("elegido") { lienzoElegidos() == 1 }
        regla.captura("n3_elegido", 500)
        dedo(raya(800f, 900f, 1000f, 1100f), espera = 60)
        val g = hoja().elementos.single() as Figura
        assertTrue("se movió ${g.x - f.x}, ${g.y - f.y}", abs(g.x - f.x - 200f) < 30f && abs(g.y - f.y - 200f) < 30f && g.ancho == f.ancho)
        icono("Duplicar"); assertEquals(2, hoja().elementos.size)
        icono("Girar 90 grados")
        icono("Eliminar"); assertEquals(1, hoja().elementos.size)
        icono("Deshacer"); assertEquals(2, hoja().elementos.size)
        // con los dos elegidos se decide cuánto aire queda entre ellos
        if (!hay("Elegir todo")) icono("Dejar de elegir")
        boton("Elegir todo"); regla.esperar("los dos elegidos") { lienzoElegidos() == 2 }
        icono("Alinear y repartir"); boton("A la izquierda")
        icono("Alinear y repartir")
        regla.deslizar("Separación", 0.5f)
        regla.captura("n3b_separacion", 500)
        val (arriba, abajo) = hoja().elementos.map { it.marco }.sortedBy { it.y0 }
        assertEquals("a la par", arriba.x0, abajo.x0, 1f)
        assertTrue("separados ${(abajo.y0 - arriba.y1) / mm(1f)} mm", (abajo.y0 - arriba.y1) / mm(1f) in 24f..36f)
    }
    private fun lienzoElegidos() = regla.runOnIdle { lienzo.seleccion.size }

    @Test
    fun a3_textoSobreLosRenglones() {
        nueva()
        val p = hoja().papel
        assertEquals(Patron.Rayas, p.patron)
        icono("Texto")
        dedo(listOf(p.izquierdo + 60f to 800f))
        regla.esperar("escribiendo") { esta("texto_nota") }
        regla.onNodeWithTag("texto_nota").performTextInput("La fotosíntesis convierte la luz del sol en energía que la planta puede guardar y usar después")
        regla.captura("n4_texto_escribiendo", 900)
        regla.pulsar(hasTestTag("texto_listo"))
        regla.esperar("texto puesto") { hoja().elementos.any { it is Letrero } }
        regla.captura("n5_texto_puesto", 700)
        val l = hoja().elementos.single() as Letrero
        val c = nucleo.pintor(File("")).composicion(l)
        assertTrue(c.lineCount >= 2)
        for (i in 0 until c.lineCount) { val r = (l.y + c.getLineBaseline(i) - p.superior) / p.paso; assertTrue("el renglón $i se asienta en una raya ($r)", abs(r - Math.round(r)) < 0.12f) }
        // al tocarlo otra vez se corrige
        icono("Texto")
        dedo(listOf(l.x + 60f to l.y + 20f))
        regla.esperar("corrigiendo") { esta("texto_nota") }
        regla.onNodeWithTag("texto_nota").performTextInput(". Fin")
        regla.pulsar(hasTestTag("texto_listo"))
        regla.esperar("corregido") { (hoja().elementos.single() as Letrero).texto.endsWith("después. Fin") }
    }

    @Test
    fun a4_papelPlantillasYCapas() {
        nueva()
        icono("Más opciones"); boton("Papel y tamaño")
        regla.esperar("papeles") { hay("Cuadriculada") }
        boton("Cuadriculada"); assertEquals(Patron.Cuadros, hoja().papel.patron)
        boton("Horizontal"); assertTrue(hoja().papel.apaisado)
        regla.captura("n6_papel", 900)
        icono("Cerrar")
        icono("Deshacer"); icono("Deshacer"); assertEquals(Patron.Rayas, hoja().papel.patron)
        icono("Más opciones"); boton("Plantillas")
        regla.captura("n7_plantillas", 2500)
        boton("Método Cornell")
        regla.esperar("plantilla puesta") { hoja().elementos.isNotEmpty() }
        regla.captura("n8_cornell", 900)
        val cuantos = hoja().elementos.size
        icono("Escribir")
        dedo(onda(700f, 900f))
        assertEquals("se escribe encima de la plantilla", cuantos + 1, hoja().elementos.size)
        icono("Más opciones"); boton("Capas")
        regla.captura("n9_capas", 900)
        val capas = hoja().capas.size
        assertTrue(capas >= 2)
        boton("Agregar capa"); boton("Agregar")
        regla.esperar("capa nueva") { hoja().capas.size == capas + 1 }
        icono("Cerrar"); icono("Deshacer")
        assertEquals("agregar una capa también se deshace", capas, hoja().capas.size)
    }

    /** Todo lo que cabe en una hoja, armado aquí mismo: sirve para ver cómo se pinta, se guarda y se exporta. */
    private fun notaCompleta(titulo: String): Trabajo = runBlocking {
        val t = nucleo.trabajos.crearNota(titulo = titulo)
        val c = CarpetaNota(nucleo.trabajos.carpeta(t))
        nucleo.tintaLista()
        c.imagenes.mkdirs()
        android.graphics.Bitmap.createBitmap(600, 400, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 90)); compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, File(c.imagenes, "foto.jpg").outputStream()) }
        val o = Motor.json("letrero_json", "{\"tipo\":\"incluida\",\"nombre\":\"Ian\"}", "Hola mundo", "tinta:negro", 900f, 2.2f, false)
        val r = o.getJSONArray("rasgos")
        val rasgos = List(r.length()) { i -> val x = r.getJSONObject(i); Rasgo(100L + i, 1, "tinta:negro", 2.0f, x.getInt("sem"), Archivo.puntos(x.getJSONArray("p"))).mover(com.typeflow.app.nota.Afin.mover(260f, 300f)) }
        val pintor = nucleo.pintor(c.imagenes)
        c.guardar(
            Nota(
                listOf(
                    Hoja("h1", Papel(), capas = listOf(Capa(1, "Escritura"), Capa(2, "Imágenes")), elementos = rasgos + listOf(
                        Foto(2, 2, "foto.jpg", 900f, 900f, 600f, 400f), Figura(3, 1, Clase.Elipse, 300f, 950f, 420f, 300f, 0f, Color.rgb(47, 99, 174), 8f, Color.argb(60, 47, 99, 174)),
                        pintor.medir(Letrero(4, 1, "Texto que se puede buscar", 300f, 1400f, 900f, 60f, tamano = 44f))
                    )),
                    Hoja("h2", Papel(patron = Patron.Cuadros).girado())
                )
            )
        )
        nucleo.trabajos.anotar(t.id, 2, "Texto que se puede buscar")
        nucleo.trabajos.uno(t.id)!!
    }

    @Test
    fun b1_exportarUnaNota() = runBlocking {
        val t = notaCompleta("Nota exportada")
        val o = nucleo.exportar.abrir(t)
        assertEquals(2, o.cuantas)
        assertEquals(setOf(Salida.Que.Escritura, Salida.Que.Figuras, Salida.Que.Imagenes, Salida.Que.Textos), o.tiene)
        val b = nucleo.exportar.pagina(o, 0, Salida(puntos = 300))
        assertEquals(2550 to 3300, b.width to b.height)
        assertTrue("la foto se ve: ${Integer.toHexString(b.getPixel(1800, 1650))}", parecidos(Color.rgb(40, 120, 90), b.getPixel(1800, 1650)))
        // sin imágenes y sin papel, donde estaba la foto queda transparente
        val s = Salida(formato = Salida.Formato.Png, fondo = Salida.Fondo.Transparente, sin = setOf(Salida.Que.Imagenes))
        assertEquals(0, nucleo.exportar.pagina(o, 0, s).let { it.getPixel(1200, 1100) })
        // en otra hoja, con orilla: la página gira y lo escrito queda centrado
        val a4 = nucleo.exportar.pagina(o, 0, Salida(tamano = "A4", orientacion = "h", margen = 15f))
        assertEquals(2339 to 1654, a4.width to a4.height); assertEquals(Color.WHITE, a4.getPixel(40, 800))
        val nombres = listOf(
            nucleo.exportar.guardar(o, Salida()), nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Svg, paginas = setOf(0))), nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Word)),
            nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Texto)), nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Jpg))
        )
        assertTrue("$nombres", nombres[0].startsWith("PDF") && nombres[4].startsWith("2 imágenes"))
        fun leer(ext: String): ByteArray {
            val u = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            contexto.contentResolver.query(u, arrayOf("_id"), "_display_name LIKE 'Nota exportada%.$ext'", null, "_id DESC")!!.use { c -> assertTrue(ext, c.moveToFirst()); return contexto.contentResolver.openInputStream(android.content.ContentUris.withAppendedId(u, c.getLong(0)))!!.use { it.readBytes() } }
        }
        val svg = leer("svg").decodeToString()
        assertNotNull(javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream()))
        assertTrue(svg.contains(">Texto que se puede buscar</tspan>") && svg.contains("data:image/jpeg;base64,") && svg.contains("width=\"215.9mm\""))
        assertTrue(leer("pdf").toString(Charsets.ISO_8859_1).let { it.contains("(Texto que se puede buscar ) Tj") && it.contains("/MediaBox [0 0 792.00 612.00]") })
        assertTrue(leer("txt").decodeToString().contains("Texto que se puede buscar")); assertTrue(leer("docx").size > 1200)
        Unit
    }

    @Test
    fun b2_pantallaDeExportar() {
        val t = notas().first { it.titulo == "Nota exportada" }
        ir(Pantalla.Nota, t.id.toString()); abierta()
        regla.captura("n10_nota_completa", 1500)
        icono("Más opciones"); boton("Exportar")
        regla.esperar("vista previa") { esta("vista_exportar") && hay("1 de 2") }
        regla.captura("n11_exportar_pdf", 1500)
        boton("PNG"); boton("Transparente"); boton("Más opciones")
        regla.captura("n12_exportar_png", 1200)
        regla.pulsar(hasContentDescription("Volver"))
        regla.pausa(500)
        assertTrue("sigue en la nota", regla.activity.navegador.actual.pantalla == Pantalla.Nota && !esta("vista_exportar"))
    }

    @Test
    fun c1_unDocumentoSeCopiaComoNota() {
        val t = runBlocking { nucleo.trabajos.generar(Tipo.TEXTO, "Un documento que pasa a nota", Estilo(fondo = "puntos", tipografia = RefTipografia(false, "Jorge"), tinta = "grafito:2B"), null).first }
        val x = runBlocking { nucleo.trabajos.aNota(t.id)!! }
        ir(Pantalla.Nota, x.id.toString()); abierta()
        regla.esperar("trazos del documento", 60) { hoja().elementos.size > 15 }
        assertTrue(hoja().elementos.all { it is Rasgo && it.util == "grafito:2B" } && hoja().papel.imagen.isNotEmpty())
        regla.captura("n13_documento_en_nota", 1500)
        // se ve igual que el documento
        val antes = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        val c = CarpetaNota(nucleo.trabajos.carpeta(x))
        val despues = android.graphics.Bitmap.createBitmap(antes.width, antes.height, android.graphics.Bitmap.Config.ARGB_8888).also { nucleo.pintor(c.imagenes).pintar(it, hoja(), 1f) }
        assertTrue("diferencia ${diferenciaMedia(antes, despues)}", diferenciaMedia(antes, despues) < 2.2f)
    }

    /** Con el lector de verdad, que baja su paquete una vez. Si aquí no hay red no se puede probar, y se dice. */
    @Test
    fun d1_leerLoEscritoAMano() {
        val t = notaCompleta("Nota manuscrita")
        ir(Pantalla.Nota, t.id.toString()); abierta()
        regla.pausa(800)
        icono("Elegir y mover")
        boton("Recuadro")
        val m = hoja().elementos.filterIsInstance<Rasgo>().map { it.marco }.reduce { a, b -> a.con(b) }.mas(30f)
        dedo(raya(m.x0, m.y0, m.x1, m.y1))
        regla.esperar("elegidos") { lienzoElegidos() > 5 }
        boton("Convertir a texto")
        regla.esperar("paquete o lectura", 60) { hay("Descargar y leer") || hay("Cambiar por texto") || hay("Intentar de nuevo") }
        if (hay("Descargar y leer")) { regla.captura("n14_paquete", 500); boton("Descargar y leer"); regla.esperar("lectura", 180) { hay("Cambiar por texto") || hay("Intentar de nuevo") } }
        assumeTrue("Aquí no se pudo bajar el paquete para leer", !hay("Intentar de nuevo"))
        regla.captura("n15_leido", 700)
        val leido = regla.onNodeWithTag("leido_0").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        android.util.Log.i("TypeflowPrueba", "Se leyó: «$leido»")
        assertEquals("hola mundo", leido.lowercase().replace(Regex("\\s+"), " ").trim(' ', '.'))
        val rasgos = hoja().elementos.count { it is Rasgo }
        assertTrue("lo escrito sigue ahí hasta confirmar", rasgos > 5)
        regla.pulsar(hasTestTag("confirmar_texto"))
        regla.esperar("convertido") { hoja().elementos.none { it is Rasgo } && hoja().elementos.any { it is Letrero && it.texto.lowercase().contains("mundo") } }
        regla.captura("n16_convertido", 700)
        icono("Deshacer")
        assertEquals("deshacer trae de vuelta lo escrito", rasgos, hoja().elementos.count { it is Rasgo })
        assertFalse(hoja().elementos.any { it is Letrero && it.texto.lowercase().contains("mundo") })
    }
}
