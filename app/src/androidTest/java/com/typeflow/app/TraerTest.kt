package com.typeflow.app

import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Salida
import com.typeflow.app.datos.Tipo
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.Zona
import com.typeflow.app.nota.CarpetaNota
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.security.MessageDigest

/** La versión publicada llenó el teléfono con sus propias pruebas y guardó su copia; la nueva, instalada al lado, la trae: nada se debe perder ni verse distinto. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class TraerTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    private val antes by lazy { JSONObject(File(InstrumentationRegistry.getArguments().getString("antes")!!).readText()) }
    private fun filas(t: String) = antes.getJSONArray(t).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun todos() = runBlocking { nucleo.trabajos.todos.first() }
    private fun ir(p: Pantalla, dato: String = "", extra: String = "") { regla.runOnUiThread { regla.activity.navegador.ir(p, dato, extra) }; regla.waitForIdle() }
    private fun huella(f: File) = MessageDigest.getInstance("SHA-1").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Before
    fun listo() { esperarMotor(); runBlocking { nucleo.tipografias.cargar() } }

    @Test
    fun a0_seTraeLaCopia() {
        ir(Pantalla.Inicio)
        regla.esperar("Inicio explica cómo traerlo") { regla.onAllNodesWithTag("traer").fetchSemanticsNodes().isNotEmpty() }
        regla.captura("traer_1", 2500)
        assertTrue("está vacía", todos().isEmpty() && nucleo.tipografias.todas.value.isEmpty())
        val r = runBlocking { nucleo.respaldo.recuperar(android.net.Uri.fromFile(File(InstrumentationRegistry.getArguments().getString("copia")!!))) }
        android.util.Log.i("TypeflowPrueba", "se trajo: $r")
        assertEquals("trabajos", antes.getJSONArray("trabajos").length(), r.trabajos)
        assertEquals("escaneos", antes.getJSONArray("escaneos").length(), r.escaneos)
        regla.captura("traer_2", 2500)
        // traerla otra vez no duplica nada
        assertTrue(runBlocking { nucleo.respaldo.recuperar(android.net.Uri.fromFile(File(InstrumentationRegistry.getArguments().getString("copia")!!))) }.vacio)
    }

    /** Se corre aparte, en otros tamaños de pantalla. */
    @Test
    fun z_elAviso() {
        nucleo.ajustes.guardarDato("traer", "")
        ir(Pantalla.Ajustes); ir(Pantalla.Inicio)
        regla.captura("traer_3", 2500)
        nucleo.ajustes.guardarDato("traer", "listo")
        ir(Pantalla.Ajustes); ir(Pantalla.Inicio)
        regla.captura("traer_4", 2500)
        nucleo.ajustes.guardarDato("traer", "")
    }

    @Test
    fun a1_todoSigueRegistrado() {
        val ahora = todos().associateBy { it.carpeta }
        val viejos = filas("trabajos")
        android.util.Log.i("TypeflowPrueba", "antes había ${viejos.size} trabajos: ${viejos.joinToString { it.getString("tipo") + " «" + it.getString("titulo") + "»" }}")
        assertTrue("había ${viejos.size}", viejos.size >= 5)
        // un registro sin nada guardado detrás no se podía abrir ni en la versión anterior
        val sinNada = viejos.filter { it.getString("huella").isEmpty() }
        for (v in sinNada) assertTrue("«${v.getString("titulo")}» tenía texto y no archivo: ${v.getString("texto")}", v.getString("texto").isBlank())
        for (v in viejos - sinNada.toSet()) {
            val t = ahora[v.getString("carpeta")] ?: throw AssertionError("Se perdió «${v.getString("titulo")}» (${v.getString("tipo")}, ${v.getInt("paginas")} páginas, texto «${v.getString("texto")}»)")
            for ((k, x) in listOf("titulo" to t.titulo, "tipo" to t.tipo, "texto" to t.texto, "tipografia" to t.tipografia, "fondo" to t.fondo, "tinta" to t.tinta, "config" to t.config, "margenes" to t.margenes, "mate" to t.mate))
                assertEquals("${v.getString("titulo")}: $k", v.getString(k), x)
            assertEquals(v.getInt("paginas"), t.paginas); assertEquals(v.getLong("creado"), t.creado); assertEquals(v.getInt("ediciones"), t.ediciones); assertEquals(0L, t.lugar); assertEquals(0L, t.borrado)
            assertEquals("${t.titulo}: su archivo no se toca", v.getString("huella"), huella(nucleo.trabajos.escena(t)))
        }
        android.util.Log.i("TypeflowPrueba", "sin nada detrás: ${sinNada.size}; de esos siguen a la vista ${sinNada.count { it.getString("carpeta") in ahora }}")
        assertTrue("no aparece nada de más", ahora.keys.all { c -> viejos.any { it.getString("carpeta") == c } })
        val e = runBlocking { nucleo.escaneos.todos.first() }
        assertEquals(filas("escaneos").map { listOf(it.getString("titulo"), it.getString("original"), it.getString("tipo")) }.toSet(), e.map { listOf(it.titulo, it.original, it.tipo) }.toSet())
        val letras = antes.getJSONObject("tipografias")
        val mias = nucleo.tipografias.todas.value.associateBy { it.id }
        assertEquals("tipografías", letras.keys().asSequence().toSet(), mias.keys)
        for (id in letras.keys()) assertEquals("muestras de ${mias.getValue(id).nombre}", letras.getInt(id), mias.getValue(id).conteos.values.sum())
        assertTrue("fondos propios", nucleo.fondos.todos.value.filter { it.propio }.map { it.id }.containsAll(antes.getJSONArray("fondos").let { a -> List(a.length()) { a.getString(it) } }))
        for (f in nucleo.fondos.todos.value.filter { it.propio && it.esFoto }) assertTrue("la foto de ${f.nombre}", File(f.datos.getString("imagen")).length() > 20_000)
    }

    @Test
    fun a2_cadaDocumentoSeVeIgualYSeSigueEditando() = runBlocking {
        for (t in todos().filter { it.tipo != Tipo.NOTA }) {
            val paginas = nucleo.trabajos.paginas(t)
            assertEquals(t.titulo, t.paginas, paginas.count { it.isFile })
            Motor.json("editor_abrir", nucleo.trabajos.escena(t).absolutePath)
            for ((i, f) in paginas.withIndex()) {
                val a = BitmapFactory.decodeFile(f.path)
                val b = Motor.zona(i, Zona(0, 0, a.width, a.height))!!
                val d = diferenciaMedia(a, b)
                android.util.Log.i("TypeflowPrueba", "«${t.titulo}», página ${i + 1}: diferencia $d")
                assertTrue("${t.titulo}, página ${i + 1}: $d", d < 1.8f)
            }
            if (t.tipo == Tipo.TEXTO) {
                val p0 = BitmapFactory.decodeFile(paginas[0].path)
                Motor.json("teclado_abrir")
                Motor.json("teclado_hacer", JSONArray().put(JSONArray().put("escribir").put("\nagregado al actualizar")).toString())
                nucleo.trabajos.editado(t.id, Motor.json("editor_guardar"))
                val v = nucleo.trabajos.uno(t.id)!!
                assertTrue("${t.titulo}: ${v.texto}", v.texto.trim().endsWith("agregado al actualizar"))
                val p1 = BitmapFactory.decodeFile(nucleo.trabajos.paginas(v)[0].path)
                val alto = if (v.paginas > 1) p0.height else 260                  // lo primero que se escribió no se movió
                assertTrue("${t.titulo}: lo de antes sigue igual", diferenciaMedia(android.graphics.Bitmap.createBitmap(p0, 0, 0, p0.width, alto), android.graphics.Bitmap.createBitmap(p1, 0, 0, p1.width, alto)) < 0.6f)
            }
            Motor.usar { it.callAttr("editor_cerrar") }
        }
    }

    @Test
    fun a3_lasNotasSeAbrenConTodo() {
        val notas = todos().filter { it.tipo == Tipo.NOTA }
        assertTrue("había notas", notas.isNotEmpty())
        for (t in notas) {
            val vieja = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
            val huella = huella(nucleo.trabajos.escena(t))
            ir(Pantalla.Nota, t.id.toString())
            regla.esperar("se abre ${t.titulo}", 90) { CarpetaNota(nucleo.trabajos.carpeta(t)).existe && regla.onAllNodesWithTag("nota").fetchSemanticsNodes().isNotEmpty() }
            regla.captura("nota_${t.id}", 1800)
            val x = CarpetaNota(nucleo.trabajos.carpeta(t)).leer()
            assertEquals("${t.titulo}: hojas", t.paginas, x.hojas.size)
            val b = runBlocking { nucleo.exportar.abrir(t).pintar(0, vieja.width / x.hojas[0].papel.ancho, Salida(Salida.Formato.Png)) }
            tomar(vieja, "nota_${t.id}_antes"); tomar(b, "nota_${t.id}_ahora")
            val d = diferenciaMedia(vieja, b)
            android.util.Log.i("TypeflowPrueba", "nota «${t.titulo}»: ${x.hojas.map { it.elementos.size }} elementos, diferencia $d")
            assertTrue("${t.titulo}: $d", d < 2.5f)
            assertEquals("el archivo de antes se conserva", huella, huella(nucleo.trabajos.escena(t)))
            ir(Pantalla.Inicio); regla.pausa(900)
        }
    }

    private fun tomar(b: android.graphics.Bitmap, nombre: String) = File(File(contexto.filesDir, "capturas").apply { mkdirs() }, "act_$nombre.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }

    @Test
    fun a4_lasTipografiasSiguenEscribiendo() {
        for (p in nucleo.tipografias.todas.value.filter { it.total > 0 }) {
            ir(Pantalla.Perfil, p.id); regla.captura("perfil_${p.nombre}", 2500)
            val (t, _) = generar(Tipo.TEXTO, "Con mi letra de siempre", Estilo(tipografia = RefTipografia(true, p.id), fondo = "rayas", tinta = "tinta:negro"))
            assertEquals(p.nombre, t.tipografia)
            assertTrue(File(nucleo.trabajos.paginas(t)[0].path).length() > 20_000)
        }
        ir(Pantalla.Trabajos); regla.captura("biblioteca", 2500)
        ir(Pantalla.Fondos); regla.captura("fondos", 2500)
        assertTrue(regla.onAllNodesWithText("No se pudo abrir").fetchSemanticsNodes().isEmpty())
    }
}
