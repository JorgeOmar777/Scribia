package com.typeflow.app

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipo
import com.typeflow.app.lienzo.LienzoTeclado
import com.typeflow.app.motor.Motor
import com.typeflow.app.pantallas.AlAbrir
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import kotlin.math.abs

/** El teclado integrado, tecleado de verdad en la pantalla: lo que se escribe aparece en la hoja y se guarda solo. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class TecladoTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() = esperarMotor()

    private fun ir(p: Pantalla, dato: String = "", extra: String = "") { regla.runOnUiThread { regla.activity.navegador.ir(p, dato, extra) }; regla.waitForIdle() }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty()
    private fun pulsar(texto: String) = regla.pulsar(hasText(texto))
    private fun pulsarIcono(d: String) = regla.pulsar(hasContentDescription(d))
    private fun tecla(id: String) { regla.onNodeWithTag("tecla_$id").performTouchInput { click() } }

    private fun teclear(texto: String) = texto.forEach { ch ->
        when {
            ch == ' ' -> tecla("espacio")
            ch == '\n' -> tecla("salto")
            ch.isUpperCase() -> { tecla("mayusculas"); tecla(ch.lowercase()) }
            else -> tecla(ch.toString())
        }
    }

    private fun renglones(): List<JSONObject> = estadoDelMotor().getJSONArray("renglones").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun texto() = renglones().joinToString("\n") { it.getString("t") }
    private fun esperarTexto(t: String) = try { regla.esperar("texto $t") { texto() == t } } catch (e: AssertionError) { throw AssertionError("Se esperaba «$t» y la hoja dice «${texto()}»", e) }
    private fun palabra(t: String): FloatArray {
        for (r in renglones()) { val p = r.getJSONArray("p"); for (i in 0 until p.length()) if (p.getJSONObject(i).getString("t") == t) return p.getJSONObject(i).getJSONArray("q").let { q -> FloatArray(8) { k -> q.getDouble(k).toFloat() } } }
        throw AssertionError("No está «$t» en «${texto()}»")
    }
    private fun vista() = regla.vista(LienzoTeclado::class.java)
    private fun toque(x: Float, y: Float, veces: Int = 1) {
        val p = regla.runOnIdle { vista().enPantalla(x, y) }
        regla.onNodeWithTag("hoja").performTouchInput { repeat(veces) { down(Offset(p[0], p[1])); advanceEventTime(20); up(); advanceEventTime(60) } }
        regla.pausa(150)
    }
    private fun esperarTeclado() { regla.esperar("teclado abierto") { regla.onAllNodesWithTag("tecla_a").fetchSemanticsNodes().isNotEmpty() && regla.runOnIdle { vista().cursor != null } }; regla.pausa(500) }
    /** «Listo» guarda, cierra el editor y regresa a la pantalla desde la que se abrió. */
    private fun terminar() { pulsar("Listo"); regla.esperar("se cierra el editor") { regla.runOnIdle { regla.activity.navegador.actual.pantalla != Pantalla.Editor } }; regla.pausa(400) }
    private fun papelera() = runBlocking { nucleo.biblioteca.papelera.first() }.filterIsInstance<Biblioteca.Eliminado.DeTrabajo>().map { it.t }
    private fun ultimo() = runBlocking { nucleo.trabajos.todos.first() }.filter { it.tipo != Tipo.NOTA }.maxByOrNull { it.id }!!
    private fun negro(f: File, q: FloatArray): Int { val b = BitmapFactory.decodeFile(f.path); var n = 0; for (y in q[1].toInt()..q[5].toInt()) for (x in q[0].toInt()..q[2].toInt()) if (Color.green(b.getPixel(x.coerceIn(0, b.width - 1), y.coerceIn(0, b.height - 1))) < 110) n++; return n }

    @Test
    fun a1_escribirEnUnaHojaNueva() {
        nucleo.ajustes.cambiarEstilo { Estilo(tipografia = RefTipografia(false, "Jorge"), fondo = "rayas", tinta = "tinta:negro") }
        ir(Pantalla.Inicio)
        pulsar("Escribir con teclado")
        esperarTeclado()
        regla.captura("80_teclado_hoja_nueva", 700)
        // la primera letra sale en mayúscula sin pedirla; lo que se teclea aparece en la hoja
        teclear("hola, soy ana")
        esperarTexto("Hola, soy ana")
        regla.captura("81_teclado_escribiendo", 300)
        // borrar es exacto y la palabra se puede seguir
        repeat(3) { tecla("borrar") }
        esperarTexto("Hola, soy ")
        teclear("Jorge")
        tecla(".")
        teclear(" vivo aqu")
        tecla("acento"); tecla("i")
        esperarTexto("Hola, soy Jorge. Vivo aquí")
        // renglón nuevo y números
        teclear("\n")
        teclear("tengo 25")
        esperarTexto("Hola, soy Jorge. Vivo aquí\nTengo 25")
        // signos: se cambia de hoja de teclas y, al poner un espacio, regresan las letras
        tecla("signos"); tecla("!"); tecla("espacio")
        esperarTexto("Hola, soy Jorge. Vivo aquí\nTengo 25! ")
        regla.esperar("regresan las letras") { regla.onAllNodesWithTag("tecla_q").fetchSemanticsNodes().isNotEmpty() }
        // dejar presionada una vocal la acentúa
        regla.onNodeWithTag("tecla_e").performTouchInput { longClick(durationMillis = 700) }
        esperarTexto("Hola, soy Jorge. Vivo aquí\nTengo 25! É")
        regla.captura("82_teclado_dos_renglones", 300)
        regla.esperar("guardado solo") { ultimo().texto.contains("Tengo 25!") }
        pulsar("Listo")
        regla.esperar("documento") { hay("Exportar") && hay("Editar") }
        val t = ultimo()
        assertEquals(1, t.paginas); assertEquals(Tipo.TEXTO, t.tipo)
        assertTrue("la página tiene tinta", negro(nucleo.trabajos.paginas(t)[0], floatArrayOf(200f, 100f, 900f, 100f, 900f, 400f, 200f, 400f)) > 1500)
        regla.captura("83_teclado_documento", 900)
    }

    @Test
    fun a2_corregirEnMedio() {
        val t = ultimo()
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        // tocar entre dos letras y meter otras: lo de adelante se recorre y nada se pierde
        val j = palabra("soy")
        toque(j[2] + 3, (j[1] + j[5]) / 2)
        teclear(" yo")
        regla.esperar("en medio") { texto().startsWith("Hola, soy yo Jorge.") }
        // dos toques eligen una palabra; teclear la cambia
        val v = palabra("Vivo")
        toque((v[0] + v[2]) / 2, (v[1] + v[5]) / 2, 2)
        regla.esperar("palabra elegida") { regla.runOnIdle { vista().seleccion.isNotEmpty() } }
        regla.captura("84_teclado_seleccion", 300)
        teclear("Estoy")
        regla.esperar("cambiada") { texto().contains("Jorge. Estoy aquí") }
        // deshacer regresa y rehacer repite
        val con = texto()
        var pasos = 0
        while (!texto().contains("Jorge. Vivo aquí")) { assertTrue("se puede deshacer hasta ahí", pasos < 6); pulsarIcono("Deshacer"); pasos++; regla.pausa(250) }
        repeat(pasos) { pulsarIcono("Rehacer") }
        esperarTexto(con)
        // el cursor se mueve con las flechas y al deslizar en la barra de espacio
        val c0 = regla.runOnIdle { vista().cursor!!.copyOf() }
        pulsarIcono("Cursor a la izquierda")
        regla.esperar("cursor") { regla.runOnIdle { abs(vista().cursor!![0] - c0[0]) > 4 } }
        val c1 = regla.runOnIdle { vista().cursor!!.copyOf() }
        regla.onNodeWithTag("tecla_espacio").performTouchInput { down(center); for (i in 1..12) moveBy(Offset(-14f * density, 0f), 16); up() }
        regla.esperar("cursor deslizado") { regla.runOnIdle { vista().cursor!!.let { c -> abs(c[0] - c1[0]) + abs(c[1] - c1[1]) > 20 } } }
        assertEquals("mover el cursor no escribe nada", con, texto())
        terminar()
    }

    @Test
    fun a3_letraTamanoYColorSinPerderNada() {
        val t = ultimo()
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        val antes = texto()
        val altoAntes = palabra("Jorge.").let { it[5] - it[1] }
        val tinta = { p: String -> renglones().flatMap { r -> r.getJSONArray("p").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.first { it.getString("t") == p }.getJSONArray("l").getJSONObject(0).getString("t") }
        pulsarIcono("Seleccionar"); pulsar("Todo el documento")
        regla.esperar("todo elegido") { regla.runOnIdle { vista().seleccion.size >= 2 } }
        pulsarIcono("Color y lápiz")
        regla.captura("85_teclado_colores", 500)
        pulsar("Azul")
        regla.esperar("azul") { tinta("Jorge.") == "tinta:azul" }
        assertEquals(antes, texto())
        pulsarIcono("Volver al teclado")
        regla.onNodeWithTag("elegir_letra").performTouchInput { click() }
        regla.captura("86_teclado_letras", 1500)
        regla.onNodeWithTag("letras").performScrollToNode(hasText("Compacta"))          // la lista empieza con las tipografías propias
        pulsar("Compacta")
        regla.pausa(900)
        assertEquals("cambiar la letra no toca el texto", antes, texto())
        pulsarIcono("Volver al teclado")
        val alto = palabra("Jorge.").let { it[5] - it[1] }
        repeat(3) { pulsarIcono("Letra más grande") }
        regla.esperar("más grande") { palabra("Jorge.").let { it[5] - it[1] } > alto * 1.25f }
        assertEquals(antes.replace("\n", " "), texto().replace("\n", " "))
        regla.captura("87_teclado_grande", 500)
        // copiar y pegar
        pulsarIcono("Copiar")
        regla.esperar("copiado") { regla.runOnIdle { (contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.contains("Jorge") == true } }
        // todo se deshace, paso por paso
        repeat(5) { pulsarIcono("Deshacer") }
        regla.esperar("como estaba") { tinta("Jorge.") != "tinta:azul" && abs(palabra("Jorge.").let { it[5] - it[1] } - altoAntes) < 1f }
        esperarTexto(antes)
        terminar()
    }

    @Test
    fun a4_agregarContenidoNoTocaLoDemas() {
        val (t, _) = generar(Tipo.TEXTO, "Apuntes de historia\n\nLa independencia empezó en 1810 y terminó once años después.", Estilo(tipografia = RefTipografia(false, "Ian"), fondo = "rayas", tinta = "grafito:HB"))
        val antes = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        ir(Pantalla.Documento, t.id.toString())
        pulsarIcono("Más opciones")
        regla.captura("88_documento_menu", 400)
        pulsar("Agregar contenido")
        esperarTeclado()
        teclear("\n")
        teclear("repasar fechas")                            // la mayúscula la pone el teclado: empieza una frase
        regla.esperar("agregado") { texto().endsWith("Repasar fechas") }
        pulsar("Listo")
        regla.esperar("guardado", 60) { runBlocking { nucleo.trabajos.uno(t.id) }!!.let { it.texto.contains("Repasar fechas") && it.ediciones == 1 } }
        val v = runBlocking { nucleo.trabajos.uno(t.id) }!!
        assertTrue(v.texto, v.texto.startsWith("Apuntes de historia") && v.texto.contains("once años después."))
        val ahora = BitmapFactory.decodeFile(nucleo.trabajos.paginas(v)[0].path)
        val y = palabraEn(v, "Repasar") - 40
        assertTrue("lo de antes sigue idéntico", diferenciaMedia(Bitmap.createBitmap(antes, 0, 0, antes.width, y), Bitmap.createBitmap(ahora, 0, 0, ahora.width, y)) < 0.6f)
        assertTrue("lo nuevo sí aparece", diferenciaMedia(Bitmap.createBitmap(antes, 0, y, antes.width, 160), Bitmap.createBitmap(ahora, 0, y, ahora.width, 160)) > 0.4f)
    }

    /** A qué altura de la página empieza una palabra de un documento guardado. */
    private fun palabraEn(t: com.typeflow.app.datos.Trabajo, p: String): Int = runBlocking {
        Motor.json("editor_abrir", nucleo.trabajos.escena(t).absolutePath)
        palabra(p)[1].toInt().also { Motor.usar { it.callAttr("editor_cerrar") } }
    }

    @Test
    fun a5_regenerarPideConfirmarYGuardaLaVersionAnterior() {
        val t = runBlocking { nucleo.trabajos.todos.first() }.first { it.titulo == "Apuntes de historia" }
        val escena = nucleo.trabajos.escena(t).readBytes()
        val global = nucleo.ajustes.estilo.value
        ir(Pantalla.Documento, t.id.toString())
        pulsarIcono("Más opciones"); pulsar("Regenerar documento")
        regla.esperar("texto del documento") { regla.onNodeWithTag("campo").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.contains("Repasar fechas") }
        assertEquals("se parte de la letra del documento", RefTipografia(false, "Ian"), nucleo.ajustes.estilo.value.tipografia)
        regla.captura("89_regenerar", 700)
        regla.pulsar(hasTestTag("generar"))
        regla.esperar("pide confirmar") { hay("¿Regenerar todo el documento?") }
        regla.captura("90_regenerar_confirmar", 400)
        assertTrue("antes de confirmar no cambia nada", escena.contentEquals(nucleo.trabajos.escena(t).readBytes()))
        regla.pulsar(hasText("Regenerar") and hasAnyAncestor(isDialog()))
        regla.esperar("documento nuevo", 90) { runBlocking { nucleo.trabajos.uno(t.id) }!!.carpeta != t.carpeta }
        regla.esperar("documento") { hay("Exportar") }
        val v = runBlocking { nucleo.trabajos.uno(t.id) }!!
        assertEquals("Apuntes de historia", v.titulo); assertTrue(v.texto.contains("Repasar fechas"))
        assertEquals("los ajustes de la persona regresan", global, nucleo.ajustes.estilo.value)
        val vieja = papelera().first { it.carpeta == t.carpeta }
        assertTrue(vieja.titulo.startsWith("Apuntes de historia") && escena.contentEquals(nucleo.trabajos.escena(vieja).readBytes()))
    }

    @Test
    fun a6_unaHojaSinNadaNoDejaRastro() {
        val antes = runBlocking { nucleo.trabajos.todos.first() }.map { it.id }
        ir(Pantalla.HojaNueva)
        esperarTeclado()
        teclear("a"); regla.pausa(300); tecla("borrar")
        regla.pausa(1600)
        pulsarIcono("Volver")
        regla.esperar("sin rastro") { runBlocking { nucleo.trabajos.todos.first() }.map { it.id } == antes }
        assertTrue(papelera().none { it.texto.isBlank() && it.tipo == Tipo.TEXTO })
    }

    @Test
    fun a7_tecladoConectado() {
        ir(Pantalla.HojaNueva)
        esperarTeclado()
        val i = InstrumentationRegistry.getInstrumentation()
        i.setInTouchMode(false)
        i.sendStringSync("Con teclado")
        esperarTexto("Con teclado")
        i.sendKeyDownUpSync(KeyEvent.KEYCODE_DEL)
        esperarTexto("Con teclad")
        val ahora = SystemClock.uptimeMillis()
        for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) i.sendKeySync(KeyEvent(ahora, ahora, a, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        esperarTexto("Con teclado")
        i.setInTouchMode(true)
        pulsarIcono("Volver")
        regla.esperar("se quedó") { ultimo().texto == "Con teclado" }
    }

    @Test
    fun a8_variasHojasYRapidez() {
        ir(Pantalla.HojaNueva)
        esperarTeclado()
        // llenar una hoja y media de golpe, como al pegar, y seguir tecleando
        val parrafo = "Este párrafo se repite para llenar la hoja y ver que lo que sigue pasa a la siguiente sin perder una sola letra. "
        val largo = List(20) { parrafo.trim() }.joinToString("\n")
        regla.runOnUiThread { (contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("t", largo + "\n")) }
        pulsarIcono("Pegar")
        regla.esperar("pegado", 60) { runBlocking { Motor.json("editor_estado", 0) }.getInt("paginas") >= 2 }
        regla.pausa(800)
        val t0 = SystemClock.uptimeMillis()
        teclear("rapido como se teclea en un telefono")
        regla.esperar("todo llegó") { val e = runBlocking { Motor.json("editor_estado", 0) }; estadoDelMotor(e.getInt("paginas") - 1).getJSONArray("renglones").let { a -> (0 until a.length()).any { a.getJSONObject(it).getString("t") == "Rapido como se teclea en un telefono" } } }
        android.util.Log.i("TypeflowPrueba", "36 teclas en ${SystemClock.uptimeMillis() - t0} ms contando los toques de la prueba")
        regla.captura("91_teclado_segunda_hoja", 700)
        regla.esperar("guardado") { ultimo().texto.endsWith("Rapido como se teclea en un telefono") }
        val u = ultimo()
        assertEquals("no se perdió nada", (largo + "\nRapido como se teclea en un telefono").replace(Regex("\\s+"), " "), u.texto.replace(Regex("\\s+"), " "))
        // el motor solo, sin la pantalla: escribir, acomodar y pintar el pedazo de hoja
        val ms = runBlocking {
            val tt = ArrayList<Long>()
            for (c in "medir cuanto tarda cada tecla") {
                val a = SystemClock.elapsedRealtimeNanos()
                val o = Motor.json("teclado_hacer", JSONArray().put(JSONArray().put("escribir").put(c.toString())).toString())
                val z = o.getJSONArray("zonas")
                for (k in 0 until z.length()) z.getJSONArray(k).let { q -> Motor.zona(q.getInt(0), com.typeflow.app.motor.Zona(q.getInt(1), q.getInt(2), q.getInt(3), q.getInt(4))) }
                tt += (SystemClock.elapsedRealtimeNanos() - a) / 1000
            }
            tt.sorted()[tt.size / 2] / 1000.0
        }
        android.util.Log.i("TypeflowPrueba", "una tecla: $ms ms de motor y pintura")
        assertTrue("una tecla tarda $ms ms", ms < 120)
        pulsarIcono("Volver")
        regla.pausa(1500)
    }

    /** Cuántos puntos de tinta negra se ven en la pantalla dentro de ese pedazo de la hoja. */
    private fun tintaALaVista(q: FloatArray): Int = regla.runOnIdle {
        val v = vista(); val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val a = v.enPantalla(q[0], q[1]); val z = v.enPantalla(q[4], q[5])
        var n = 0
        for (y in a[1].toInt().coerceIn(0, b.height - 1)..z[1].toInt().coerceIn(0, b.height - 1)) for (x in a[0].toInt().coerceIn(0, b.width - 1)..z[0].toInt().coerceIn(0, b.width - 1)) {
            val c = b.getPixel(x, y); if (Color.red(c) < 100 && Color.green(c) < 100 && Color.blue(c) < 100) n++
        }
        n
    }

    @Test
    fun a9_laHojaSeVeNitidaYNuncaSeAtrasa() {
        val (t, _) = generar(Tipo.TEXTO, "Una hoja con algo escrito", Estilo(tipografia = RefTipografia(false, "Jorge"), fondo = "rayas", tinta = "tinta:negro"))
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        teclear(" nitid")
        regla.esperar("lo tecleado") { texto().endsWith("nitid") }
        regla.esperar("al hacer una pausa se vuelve a pintar a la medida de la pantalla") { regla.runOnIdle { vista().nitida } }
        regla.captura("81b_teclado_nitido", 900)
        // con eso puesto, lo que se teclea se ve enseguida: no queda tapado por lo de antes, ni después de volver a pintarse
        for (l in "ammm") {
            val esperado = texto() + l
            teclear(l.toString())
            regla.esperar("la $l") { texto() == esperado }
            val q = palabra(esperado.substringAfterLast(' '))
            val letra = floatArrayOf(q[2] - (q[2] - q[0]) / esperado.substringAfterLast(' ').length, q[1], q[2], q[3], q[4], q[5], q[4], q[5])
            val alMomento = tintaALaVista(letra)
            assertTrue("la $l se ve al momento ($alMomento)", alMomento > 40)
            regla.pausa(1600)
            val luego = tintaALaVista(letra)
            assertTrue("y sigue ahí al repintarse ($luego)", luego > 40)
        }
        terminar()
    }

    @Test
    fun b1_hojaTamanoYMargenesDeLoYaEscrito() {
        val (t, _) = generar(
            Tipo.TEXTO, "Un párrafo largo, para que ocupe varios renglones y se note cómo se reparte otra vez cuando la hoja cambia de tamaño o cuando se mueven sus márgenes. Con esta frase de más ya no le queda lugar libre al último renglón, así que lo que no cabe baja.\nOtro más corto.",
            Estilo(tipografia = RefTipografia(false, "Jorge"), fondo = "rayas", tinta = "tinta:negro")
        )
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        val junto = { texto().replace("\n", " ") }
        val orilla = { renglones().minOf { it.getJSONArray("q").getDouble(0) } }
        val ancho = { estadoDelMotor().getInt("ancho") }
        val ini = junto(); val cuantos = renglones().size; val izq = orilla()
        pulsarIcono("Hoja y márgenes")
        regla.esperar("panel") { hay("Usar los de la hoja") }
        regla.captura("92_teclado_hoja", 900)
        // los márgenes se mueven con el dedo y la hoja se acomoda sola
        pulsar("Usar los de la hoja")
        regla.esperar("controles") { hay("Izquierdo") }
        regla.deslizar("Izquierdo", 0.8f)
        regla.esperar("más adentro y con más renglones") { orilla() > izq + 200 && renglones().size > cuantos }
        assertEquals("el texto es el mismo", ini, junto())
        regla.captura("92b_teclado_margenes", 700)
        // otro tamaño de hoja: la imagen que se ve ya mide lo nuevo
        regla.onNodeWithTag("tamano_de_hoja").performScrollTo()
        pulsar("Media carta")
        regla.esperar("media carta") { ancho() == 1100 }
        regla.esperar("se ve la hoja nueva") { regla.runOnIdle { vista().enPantalla(1100f, 0f)[0] <= vista().width + 1f && vista().enPantalla(1100f, 0f)[0] > vista().width * 0.6f } }
        assertEquals(ini, junto())
        regla.captura("92c_teclado_media_carta", 700)
        // deshacer regresa todo, paso por paso, y rehacer lo repite
        pulsarIcono("Volver al teclado")
        var pasos = 0
        while (ancho() != 1700 || orilla() > izq + 3) { assertTrue("se puede deshacer hasta ahí", pasos < 8); pulsarIcono("Deshacer"); pasos++; regla.pausa(400) }
        assertEquals(ini, junto()); assertEquals(cuantos, renglones().size)
        repeat(pasos) { pulsarIcono("Rehacer"); regla.pausa(250) }
        regla.esperar("rehecho") { ancho() == 1100 }
        teclear(" fin")
        regla.esperar("sigue") { junto().endsWith("corto. fin") }
        terminar()
        regla.esperar("guardado", 60) { runBlocking { nucleo.trabajos.uno(t.id) }!!.texto.endsWith("fin") }
        val v = runBlocking { nucleo.trabajos.uno(t.id) }!!
        regla.esperar("la página guardada ya mide lo nuevo", 60) { BitmapFactory.decodeFile(nucleo.trabajos.paginas(v)[0].path).let { it.width == 1100 && it.height == 1700 } }
        assertEquals("para regenerar se parte de lo mismo", "Media carta", nucleo.trabajos.estiloDe(v).papel)
        ir(Pantalla.Documento, t.id.toString())
        regla.captura("92d_documento_media_carta", 1200)
    }

    @Test
    fun b2_pasarLoEscritoAUnaHojaPropia() {
        val foto = fotoDeLibreta(900, 1200)
        val propia = runBlocking { nucleo.fondos.guardar("Mi libreta de prueba", JSONObject("""{"tipo":"foto","area":[[0.16,0.10],[0.88,0.07],[0.95,0.93],[0.06,0.90]],"renglones":28}"""), foto) }
        val (t, _) = generar(Tipo.TEXTO, "Esto se escribió en una hoja rayada y ahora va en la foto de mi libreta.", Estilo(tipografia = RefTipografia(false, "Ian"), fondo = "rayas", tinta = "tinta:azul"))
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        val ini = texto().replace("\n", " ")
        pulsarIcono("Hoja y márgenes")
        regla.esperar("panel") { hay("Usar los de la hoja") }
        regla.onNodeWithTag("hojas").performScrollToNode(hasText(propia.nombre))
        pulsar(propia.nombre)
        regla.esperar("en la foto") { estadoDelMotor().getInt("ancho") == 900 }
        regla.esperar("aviso") { regla.onAllNodesWithText("Esta hoja es una foto", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ini, texto().replace("\n", " "))
        regla.captura("92e_teclado_foto", 900)
        // el documento se queda con su propia copia de la foto: borrar el fondo no lo afecta
        terminar()
        regla.esperar("guardado", 60) { runBlocking { nucleo.trabajos.uno(t.id) }!!.fondo == propia.nombre }
        runBlocking { nucleo.fondos.eliminar(propia.id) }
        ir(Pantalla.Editor, t.id.toString(), AlAbrir.TECLADO)
        esperarTeclado()
        assertEquals(900, estadoDelMotor().getInt("ancho"))
        assertEquals(ini, texto().replace("\n", " "))
        terminar()
    }

    /** Lo último de esta clase: algo escrito y guardado a la carrera, sin que se alcanzaran a pintar las páginas. DespuesDeCerrarTest lo busca. */
    @Test
    fun z_quedaAMedias() = runBlocking {
        val t = nucleo.trabajos.crearEnBlanco(Estilo(tipografia = RefTipografia(false, "Jorge"), fondo = "rayas", tinta = "tinta:azul"))
        Motor.json("editor_abrir", nucleo.trabajos.escena(t).absolutePath)
        Motor.json("teclado_abrir")
        Motor.json("teclado_hacer", JSONArray().put(JSONArray().put("escribir").put("Esto se escribió justo antes de cerrarse la app.")).toString())
        nucleo.trabajos.escrito(t.id, Motor.texto("editor_guardar_rapido"), 1)
        assertFalse("las páginas todavía no están pintadas", nucleo.trabajos.paginas(runBlocking { nucleo.trabajos.uno(t.id) }!!)[0].isFile)
    }
}
