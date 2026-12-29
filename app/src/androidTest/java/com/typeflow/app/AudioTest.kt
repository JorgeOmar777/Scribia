package com.typeflow.app

import android.Manifest
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.typeflow.app.audio.Adts
import com.typeflow.app.audio.Decodificador
import com.typeflow.app.audio.Fuente
import com.typeflow.app.audio.Grabadora
import com.typeflow.app.audio.Onda
import com.typeflow.app.audio.TextoConTiempos
import com.typeflow.app.audio.Transcrita
import com.typeflow.app.datos.Audio
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.nota.Letrero
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.pantallas.HojaDeTranscripcion
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** El apartado Audio de verdad: grabar, pausar, rescatar, oír, organizar, pasar a texto y corregir. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AudioTest {
    @get:Rule(order = 0)
    val permisos: GrantPermissionRule = if (android.os.Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    @get:Rule(order = 1)
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() = esperarMotor()

    private fun ir(p: Pantalla, dato: String = "", extra: String = "") { regla.runOnIdle { regla.activity.navegador.ir(p, dato, extra) }; regla.pausa(500) }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun esta(etiqueta: String) = regla.onAllNodesWithTag(etiqueta).fetchSemanticsNodes().isNotEmpty()
    private fun audios(): List<Audio> = runBlocking { nucleo.audios.todos.first() }

    /** Un sonido conocido en lugar del micrófono: así se sabe si lo que se guardó es lo que se oyó. */
    private class Conocida(private val muestras: ShortArray, override val hz: Int = 44100, private val prisa: Boolean = false) : Fuente {
        private var i = 0
        override fun empezar() = Unit
        override fun leer(b: ShortArray): Int {
            if (i >= muestras.size) { Thread.sleep(20); b.fill(0); return b.size }
            val n = minOf(b.size, muestras.size - i)
            muestras.copyInto(b, 0, i, i + n); i += n
            if (!prisa) Thread.sleep(n * 1000L / hz)
            return n
        }
        override fun parar() = Unit
        override fun cerrar() = Unit
    }
    private fun tono(hz: Double, segundos: Double, volumen: Double = 0.4) = ShortArray((44100 * segundos).toInt()) { (sin(2 * PI * hz * it / 44100) * 32767 * volumen).toInt().toShort() }
    private fun pcm(a: Audio): FloatArray { var y = FloatArray(0); Decodificador(nucleo.audios.archivo(a)).use { d -> while (true) y += d.leer() ?: break }; return y }
    /** Cuánto de una frecuencia hay en un pedazo de sonido (Goertzel). */
    private fun hayTono(y: FloatArray, hz: Double, a: Int, n: Int): Double {
        var c = 0.0; var s = 0.0
        for (i in 0 until n) { val w = 2 * PI * hz * i / 16000; c += y[a + i] * kotlin.math.cos(w); s += y[a + i] * sin(w) }
        return 2 * sqrt(c * c + s * s) / n
    }
    private fun grabar(f: Fuente, nombre: String, trabajo: Long = 0, durante: () -> Unit): Audio {
        val antes = audios().map { it.id }.toSet()
        runBlocking { nucleo.grabadora.empezar(nombre, trabajo, "", f) }
        durante()
        nucleo.grabadora.terminar()
        regla.esperar("grabación guardada") { audios().any { it.id !in antes } && nucleo.grabadora.estado.value.fase == Grabadora.Fase.Nada }
        return audios().first { it.id !in antes }
    }

    @Test
    fun a1_grabarDesdeLaPantalla() {
        ir(Pantalla.Notas)
        regla.pulsar(hasText("Audio"))
        regla.captura("s0_audio_vacio", 700)
        regla.pulsar(hasTestTag("nueva_grabacion"))
        regla.esperar("grabando") { esta("grabando") && nucleo.grabadora.estado.value.fase == Grabadora.Fase.Grabando }
        regla.pausa(2600)
        regla.captura("s1_grabando", 200)
        assertTrue("avanza el reloj", nucleo.grabadora.estado.value.ms > 1200)
        // en otra pantalla se sigue viendo que el micrófono está abierto
        ir(Pantalla.Inicio)
        regla.captura("s2_grabando_en_inicio", 700)
        regla.pulsar(hasContentDescription("Pausar la grabación"))
        regla.esperar("en pausa") { nucleo.grabadora.estado.value.fase == Grabadora.Fase.Pausada }
        val pausada = nucleo.grabadora.estado.value.ms
        regla.pausa(900)
        assertEquals("en pausa no corre", pausada, nucleo.grabadora.estado.value.ms)
        regla.pulsar(hasContentDescription("Continuar la grabación"))
        regla.pausa(1200)
        regla.pulsar(hasContentDescription("Detener la grabación"))
        regla.esperar("guardada") { audios().isNotEmpty() && nucleo.grabadora.estado.value.fase == Grabadora.Fase.Nada }
        val a = audios().first()
        assertTrue("dura ${a.duracion}", a.duracion in 2500..9000)
        assertTrue(nucleo.audios.archivo(a).length() > 1000)
    }

    @Test
    fun a2_loGrabadoEsLoQueSeOyo() {
        val a = grabar(Conocida(tono(440.0, 1.5) + tono(1000.0, 1.5)), "Dos tonos") { regla.pausa(3300) }
        assertTrue("dura ${a.duracion}", a.duracion in 2700..4300)
        val y = pcm(a)
        assertTrue("primero 440 Hz", hayTono(y, 440.0, 8000, 8000) > 0.3 && hayTono(y, 1000.0, 8000, 8000) < 0.02)
        assertTrue("después 1000 Hz", hayTono(y, 1000.0, 32000, 8000) > 0.3 && hayTono(y, 440.0, 32000, 8000) < 0.02)
        val o = Onda.barras(nucleo.audios.onda(a.archivo), 40)!!
        assertTrue("la onda sube donde hay sonido", o.take(20).min() > 0.8f)
        // en pausa no se guarda nada: entre los dos pedazos no queda hueco
        val b = grabar(Conocida(tono(600.0, 4.0)), "Con pausa") {
            regla.pausa(1200); nucleo.grabadora.pausar(); regla.pausa(1500); nucleo.grabadora.seguir(); regla.pausa(1200)
        }
        assertTrue("dura ${b.duracion}", b.duracion in 2000..3400)
        val z = pcm(b); var callado = 0
        for (i in 4000 until z.size - 6000 step 1600) if (hayTono(z, 600.0, i, 1600) < 0.2) callado++
        assertTrue("huecos: $callado", callado <= 1)
    }

    @Test
    fun a3_unaGrabacionCortadaSeRecupera() {
        // como si el teléfono se hubiera apagado a la mitad: queda el archivo sin terminar y nada en la biblioteca
        val a = audios().first { it.nombre == "Dos tonos" }
        val x = android.media.MediaExtractor().apply { setDataSource(nucleo.audios.archivo(a).path); selectTrack(0) }
        val c = File(nucleo.audios.carpeta, "grabando").apply { mkdirs() }
        File(c, "cortada.aac").outputStream().use { s ->
            val b = ByteBuffer.allocate(8192); var n = 0
            while (n < 80) { val k = x.readSampleData(b, 0); if (k < 0) break; s.write(Adts.encabezado(k, 44100)); s.write(b.array(), 0, k); x.advance(); n++ }
            s.write(byteArrayOf(-1, -15, 80))                                  // y un pedazo de cuadro que no alcanzó a escribirse
        }
        x.release()
        File(c, "cortada.json").writeText("{\"nombre\":\"Clase de historia\",\"creado\":1000,\"trabajoId\":0}")
        val r = runBlocking { nucleo.grabadora.recuperar() }
        assertEquals(1, r.size)
        assertEquals("Clase de historia (recuperada)", r[0].nombre)
        assertEquals(80 * 1024 * 1000L / 44100, r[0].duracion)
        assertTrue(hayTono(pcm(r[0]), 440.0, 8000, 8000) > 0.3)
        assertTrue("no queda nada pendiente", c.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun b1_oirBuscarYCambiarDeVelocidad() {
        val a = audios().first { it.nombre == "Dos tonos" }
        val antes = nucleo.audios.archivo(a).readBytes()
        ir(Pantalla.Audio, a.id.toString())
        regla.captura("s3_grabacion", 900)
        regla.pulsar(hasContentDescription("Reproducir"))
        regla.esperar("suena") { nucleo.reproductor.estado.value.let { it.suena && it.ms > 300 } }
        regla.pulsar(hasContentDescription("Pausar"))
        val donde = nucleo.reproductor.estado.value.ms
        regla.pausa(500)
        assertEquals("en pausa se queda donde iba", donde, nucleo.reproductor.estado.value.ms)
        regla.runOnIdle { nucleo.reproductor.irA(2000) }
        regla.pulsar(hasContentDescription("Reproducir"))
        regla.esperar("sigue desde ahí") { nucleo.reproductor.estado.value.ms in 2100..3600 }
        // detener se calla y vuelve al principio
        regla.pulsar(hasContentDescription("Detener y volver al principio"))
        regla.esperar("detenida") { nucleo.reproductor.estado.value.let { !it.suena && it.ms == 0L } }
        regla.runOnIdle { nucleo.reproductor.irA(2000) }
        regla.pulsar(hasContentDescription("Reproducir"))
        regla.esperar("otra vez desde ahí") { nucleo.reproductor.estado.value.ms in 2100..3600 }
        regla.runOnIdle { nucleo.reproductor.velocidad(1.5f) }
        regla.esperar("termina y regresa al principio") { nucleo.reproductor.estado.value.let { !it.suena && it.ms == 0L } }
        regla.runOnIdle { nucleo.reproductor.velocidad(1f); nucleo.reproductor.soltar() }
        assertTrue("oír no cambia el archivo", antes.contentEquals(nucleo.audios.archivo(a).readBytes()))
    }

    @Test
    fun b2_organizarYPapelera() {
        val a = audios().first { it.nombre == "Dos tonos" }
        ir(Pantalla.Notas, "audio")
        regla.pulsar(hasContentDescription("Opciones de Dos tonos")); regla.pulsar(hasText("Renombrar"))
        regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Explicación de cálculo")
        regla.pulsar(hasText("Renombrar") and hasAnyAncestor(isDialog()))
        regla.esperar("renombrada") { audios().any { it.nombre == "Explicación de cálculo" } }
        val nota = runBlocking { nucleo.trabajos.crearNota(titulo = "Universidad") }
        runBlocking { nucleo.audios.asociar(a.id, nota.id) }
        assertTrue("una nota con grabaciones ya no está vacía", runBlocking { nucleo.trabajos.todos.first() }.any { it.id == nota.id })
        regla.captura("s4_lista", 900)
        assertTrue(hay("En «Universidad»"))
        // a la papelera y de regreso, con su archivo intacto
        val bytes = nucleo.audios.archivo(a).length()
        regla.pulsar(hasContentDescription("Opciones de Explicación de cálculo")); regla.pulsar(hasText("Eliminar"))
        regla.pulsar(hasText("Eliminar") and hasAnyAncestor(isDialog()))
        regla.esperar("en la papelera") { audios().none { it.id == a.id } }
        ir(Pantalla.Papelera)
        regla.captura("s5_papelera", 900)
        assertTrue(hay("Explicación de cálculo"))
        runBlocking { nucleo.biblioteca.restaurar(Biblioteca.Eliminado.DeAudio(nucleo.audios.uno(a.id)!!)) }
        assertEquals(nota.id, audios().first { it.id == a.id }.trabajoId); assertEquals(bytes, nucleo.audios.archivo(a).length())
    }

    @Test
    fun c1_elTextoSeCorrigeYSeUsaEnUnaNota() {
        val a = audios().first { it.nombre == "Explicación de cálculo" }
        val sonido = nucleo.audios.archivo(a).readBytes()
        // un texto con sus momentos, como lo deja el transcriptor
        val t = TextoConTiempos.VACIO.mas("Hoy vemos la intejral definida.".split(' ').mapIndexed { i, p -> TextoConTiempos.Palabra(p, i * 300L, i * 300L + 200, if (p == "intejral") 0.3f else 0.9f) }, 1600)
            .mas("Es el área bajo la curva.".split(' ').mapIndexed { i, p -> TextoConTiempos.Palabra(p, 4500 + i * 100L, 4580 + i * 100L, 0.9f) }, 5200)
        runBlocking { nucleo.audios.transcripcion(a.id, TextoConTiempos(t.texto, t.lugares, t.tiempos, t.dudas, 0), Transcrita.DUDOSA, "es") }
        ir(Pantalla.Audio, a.id.toString())
        regla.esperar("texto a la vista") { esta("transcripcion") }
        regla.captura("s6_transcripcion", 1200)
        val e = regla.vista(HojaDeTranscripcion::class.java).editor
        // corregir una palabra
        regla.runOnIdle { val i = e.text.indexOf("intejral"); e.text.replace(i, i + 8, "integral") }
        regla.esperar("corrección guardada") { runBlocking { nucleo.audios.uno(a.id)!!.texto }.contains("la integral definida") }
        val g = TextoConTiempos.deJson(runBlocking { nucleo.audios.uno(a.id)!!.transcripcion })
        assertEquals(4500L, g.momento(g.texto.indexOf("Es el área"))); assertTrue(g.dudosas.isEmpty())
        assertTrue("el sonido no cambia al corregir su texto", sonido.contentEquals(nucleo.audios.archivo(a).readBytes()))
        // se encuentra buscando lo que se dijo
        assertTrue(runBlocking { nucleo.audios.todos.first() }.any { "bajo la curva" in it.texto })
        // llevarlo a la nota a la que acompaña
        regla.pulsar(hasText("Usar en mis apuntes"))
        regla.captura("s7_usar", 700)
        regla.pulsar(hasText("Insertar en «Universidad»"))
        regla.esperar("texto en la nota", 60) { regla.activity.navegador.actual.pantalla == Pantalla.Nota && regla.runOnIdle { regla.vista(LienzoNota::class.java).hoja?.elementos?.any { it is Letrero && "integral definida" in it.texto } == true } }
        regla.captura("s8_texto_en_nota", 1200)
        regla.pulsar(hasContentDescription("Audio"))
        regla.captura("s9_audio_en_nota", 1200)
        assertTrue(hay("Explicación de cálculo"))
        assertNotNull("la grabación sigue en Audio", audios().firstOrNull { it.id == a.id })
        ir(Pantalla.Inicio)
    }

    /**
     * Transcribir de verdad: baja el paquete de español como lo hace la app, con un corte a la mitad, y le da una voz real
     * que deja preparada el servidor de pruebas (tools/probar_voz.py --preparar). Sin ella esta prueba no se puede hacer aquí, y se dice.
     */
    @Test
    fun d1_transcribirUnaVozReal() {
        val base = InstrumentationRegistry.getArguments().getString("voz").orEmpty()
        assumeTrue("Sin una voz real en este teléfono", base.isNotEmpty() && File(base, "voz.wav").canRead())
        val p = nucleo.paquetes
        var fin: String? = "nada"
        p.bajar("es") { fin = it }
        regla.esperar("empieza a bajar", 60) { (p.descarga.value?.hecho ?: 0) > 8_000_000 || fin != "nada" }
        assertEquals("nada", fin)
        p.cancelar(); regla.pausa(1500)
        val parte = File(p.modelo("es").parentFile, "es.parte"); val llevaba = parte.length()
        assertTrue("lo bajado se conserva: $llevaba", llevaba > 7_000_000 && "es" !in p.listos.value)
        p.bajar("es") { fin = it }
        regla.pausa(300)
        assertTrue("sigue desde donde iba", (p.descarga.value?.hecho ?: 0L).let { it == 0L || it >= llevaba })
        regla.esperar("paquete completo", 600) { fin != "nada" }
        assertEquals(null, fin); assertTrue("es" in p.listos.value)
        // ponerlo desde un archivo da el mismo resultado; un archivo cualquiera se rechaza
        val copia = p.modelo("es").copyTo(File(contexto.cacheDir, "paquete.onnx"), overwrite = true)
        p.quitar("es"); assertFalse("es" in p.listos.value)
        assertEquals("es", runBlocking { p.importar(android.net.Uri.fromFile(copia)) }.id); assertTrue("es" in p.listos.value); copia.delete()
        assertTrue(runBlocking { runCatching { p.importar(android.net.Uri.fromFile(File(base, "voz.txt"))) } }.exceptionOrNull() is IllegalStateException)
        // la voz pasa por el mismo camino que el micrófono: se comprime, se guarda y se vuelve a abrir
        val w = ByteBuffer.wrap(File(base, "voz.wav").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val hz = w.getInt(24); val muestras = ShortArray((w.capacity() - 44) / 2) { w.getShort(44 + it * 2) }
        val a = grabar(Conocida(muestras, hz, prisa = true), "Voz real") { regla.esperar("oída", 120) { nucleo.grabadora.estado.value.ms >= muestras.size * 1000L / hz } }
        ir(Pantalla.Audio, a.id.toString())
        regla.pulsar(hasTestTag("transcribir"))
        regla.captura("s10_idiomas", 700)
        regla.pulsar(hasTestTag("empezar_transcripcion"))
        regla.esperar("transcrita", 300) { runBlocking { nucleo.audios.uno(a.id)!!.estado }.let { it == Transcrita.LISTA || it == Transcrita.DUDOSA || it == Transcrita.NADA } }
        regla.captura("s11_voz_real", 1500)
        val r = runBlocking { nucleo.audios.uno(a.id)!! }
        fun palabras(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim().split(Regex("\\s+"))
        val dicho = palabras(File(base, "voz.txt").readText()); val leido = palabras(r.texto)
        val error = distancia(dicho, leido) / dicho.size.toFloat()
        android.util.Log.i("TypeflowPrueba", "Transcripción (${r.estado}, error ${"%.1f".format(error * 100)} %): ${r.texto}")
        assertTrue("error de $error en «${r.texto}»", error < 0.2f)
        val t = TextoConTiempos.deJson(r.transcripcion)
        assertEquals("cada palabra tiene su momento", leido.size.toFloat(), t.lugares.size.toFloat(), leido.size * 0.1f)
        assertTrue(t.tiempos.toList().zipWithNext().all { (x, y) -> y >= x } && t.tiempos.last() <= r.duracion)
        // en silencio no inventa nada
        val s = grabar(Conocida(ShortArray(44100 * 4), prisa = true), "Silencio") { regla.esperar("oído", 60) { nucleo.grabadora.estado.value.ms >= 4000 } }
        nucleo.transcriptor.empezar(s, "es")
        regla.esperar("silencio revisado", 120) { runBlocking { nucleo.audios.uno(s.id)!!.estado } == Transcrita.NADA }
        assertFalse(runBlocking { nucleo.audios.uno(s.id)!!.texto }.isNotEmpty())
    }

    private fun distancia(a: List<String>, b: List<String>): Int {
        var f = IntArray(b.size + 1) { it }
        for (i in a.indices) { val g = IntArray(b.size + 1); g[0] = i + 1; for (j in b.indices) g[j + 1] = minOf(f[j] + if (a[i] == b[j]) 0 else 1, f[j + 1] + 1, g[j] + 1); f = g }
        return f[b.size]
    }
}
