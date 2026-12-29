package com.typeflow.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Formato
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Salida
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.foto.Escaner
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.motor.Motor
import com.typeflow.app.pantallas.Practica
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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

/**
 * La app completa en un Android de verdad: pantallas, motor, base de datos y archivos. El orden importa,
 * porque los trabajos y tipografías que se crean aquí los vuelve a buscar DespuesDeCerrarTest.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RecorridoTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() = esperarMotor()

    private fun ir(p: Pantalla, dato: String = "", extra: String = "") {
        regla.runOnUiThread { regla.activity.navegador.ir(p, dato, extra) }
        regla.waitForIdle()
    }

    private fun hay(texto: String) = regla.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty()
    private fun captura(nombre: String, espera: Long = 450) = regla.captura(nombre, espera)
    private fun pulsar(texto: String) = regla.pulsar(hasText(texto))
    private fun pulsarIcono(descripcion: String) = regla.pulsar(hasContentDescription(descripcion))
    private fun pulsarBoton(etiqueta: String) = regla.pulsar(hasTestTag(etiqueta))
    private fun pulsarEnDialogo(texto: String) = regla.pulsar(hasText(texto) and hasAnyAncestor(isDialog()))
    private fun escribirEnDialogo(texto: String) = regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(texto)

    /** Toca el lugar de la pantalla donde está ese punto de la hoja, con el acercamiento que tenga el editor. */
    private fun toque(x: Float, y: Float) {
        regla.pausa(350)
        val p = regla.vista(LienzoEditor::class.java).enPantalla(x, y)
        regla.onNodeWithTag("hoja").performTouchInput { down(Offset(p[0], p[1])); up() }
    }
    private fun hojaCompleta() = regla.vista(LienzoEditor::class.java).let { v -> regla.runOnUiThread { v.ajustar() } }

    private fun palabra(texto: String): JSONObject {
        val rr = estadoDelMotor().getJSONArray("renglones")
        for (i in 0 until rr.length()) { val pp = rr.getJSONObject(i).getJSONArray("p"); for (j in 0 until pp.length()) if (pp.getJSONObject(j).getString("t") == texto) return pp.getJSONObject(j) }
        throw AssertionError("No está la palabra «$texto»")
    }
    private fun centro(o: JSONObject): Pair<Float, Float> { val q: JSONArray = o.getJSONArray("q"); return ((q.getDouble(0) + q.getDouble(2)) / 2).toFloat() to ((q.getDouble(1) + q.getDouble(5)) / 2).toFloat() }

    // ------------------------------------------------------------ la primera vez
    @Test
    fun a0_guiaInicial() {
        regla.esperar("guía") { hay("Lo que escribes sale a mano") }
        captura("00a_guia_letra", 2500)
        pulsarIcono("Azul")
        captura("00b_guia_letra_azul", 1200)
        pulsarBoton("siguiente_guia")
        regla.esperar("teclear") { hay("Tecleas y aparece en la hoja") }
        for (c in "ana") regla.onNodeWithTag("guia_$c").performClick()
        regla.esperar("lo tecleado") { regla.onNodeWithTag("hoja_guia").fetchSemanticsNode().config[SemanticsProperties.ContentDescription] == listOf("Ana") }
        captura("00c_guia_teclado", 1200)
        pulsarBoton("siguiente_guia")
        regla.esperar("tu letra") { hay("Enséñale tu letra") && regla.onAllNodesWithTag("lienzo_guia").fetchSemanticsNodes().isNotEmpty() }
        regla.dibujarEnPractica(regla.onNodeWithTag("lienzo_guia"), Practica.ejercicio(Perfil.MOLDE, "lower_a")!!, Mano(5), 92.dp)
        // con esa sola «a» el motor ya escribe una frase
        regla.esperar("escrito con esa letra", 40) { regla.onAllNodesWithTag("con_tu_letra").fetchSemanticsNodes().isNotEmpty() }
        captura("00d_guia_tu_letra", 900)
        pulsarBoton("siguiente_guia")
        regla.esperar("cuaderno") { hay("Un cuaderno para tus clases") }
        regla.pausa(500)
        regla.onNodeWithTag("garabato").performTouchInput {
            down(Offset(width * .2f, height * .5f)); for (i in 1..40) moveTo(Offset(width * (.2f + i * .015f), height * (.5f + .22f * kotlin.math.sin(i * .5f))), 10); up()
        }
        regla.esperar("garabato") { regla.onAllNodes(hasText("Deshacer") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        captura("00e_guia_notas", 700)
        pulsarBoton("siguiente_guia")
        regla.esperar("nada se pierde") { hay("Nada se pierde") }
        regla.pausa(700)
        val de = regla.onNodeWithTag("hoja_que_se_arrastra").fetchSemanticsNode().boundsInRoot.center
        val a = regla.onNodeWithTag("carpeta_guia").fetchSemanticsNode().boundsInRoot.center
        regla.onRoot().performTouchInput { down(de); for (i in 1..16) moveTo(de + (a - de) * (i / 16f), 16) }
        captura("00f_guia_arrastrando", 200)
        regla.onRoot().performTouchInput { up() }
        regla.esperar("guardada") { hay("1 elemento") }
        captura("00g_guia_guardada", 500)
        pulsarBoton("siguiente_guia")
        regla.esperar("inicio") { hay("Crear texto") }
        // no vuelve a salir sola, y se puede consultar cuando se quiera
        regla.activityRule.scenario.recreate()
        regla.esperar("inicio otra vez") { hay("Crear texto") }
        assertFalse(hay("Lo que escribes sale a mano"))
        ir(Pantalla.Ajustes)
        pulsar("Ver la guía otra vez")
        regla.esperar("guía desde ajustes") { hay("Lo que escribes sale a mano") }
        pulsarBoton("saltar_guia")
        regla.esperar("de vuelta en ajustes") { hay("Acerca de") }
    }

    // ------------------------------------------------------------ escribir
    @Test
    fun a1_textoNuevoAbreVacioYSeGenera() {
        regla.esperar("inicio") { hay("Crear texto") }
        captura("01_inicio_primera_vez")
        pulsar("Crear texto")
        regla.esperar("campo") { regla.onNodeWithTag("campo").fetchSemanticsNode(); true }
        val campo = regla.onNodeWithTag("campo").fetchSemanticsNode()
        assertEquals("el campo debe abrir vacío", "", campo.config[SemanticsProperties.EditableText].text)
        regla.onNodeWithText("Escribe o pega aquí tu texto...").assertIsDisplayed()
        captura("02_texto_nuevo_vacio")
        regla.onNodeWithTag("campo").performTextInput("Tarea de biología\n\nLa célula es la unidad básica de la vida. Todos los seres vivos están formados por una o más células, y cada una nace de otra que ya existía.\n\nHay dos tipos: las procariotas, que no tienen núcleo, y las eucariotas, que sí lo tienen.")
        captura("03_texto_escrito")
        pulsarBoton("generar")
        regla.esperar("documento", 90) { hay("Exportar") && hay("Editar") }
        captura("04_documento", 900)
        val t = runBlocking { nucleo.trabajos.todos.first() }.first()
        assertEquals("Tarea de biología", t.titulo); assertEquals(Tipo.TEXTO, t.tipo); assertEquals("Compacta", t.tipografia)
        assertTrue(nucleo.trabajos.paginas(t).all { it.length() > 50_000 })
        // al volver a abrir «Nuevo texto» no aparece nada de lo anterior
        ir(Pantalla.Inicio)
        captura("05_inicio_con_trabajos")
        ir(Pantalla.CrearTexto)
        assertEquals("", regla.onNodeWithTag("campo").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertFalse("lo ya generado no se ofrece como borrador", hay("Recuperar"))
        // lo que se queda a medias se ofrece, pero no se escribe solo
        regla.onNodeWithTag("campo").performTextInput("Idea a medias")
        ir(Pantalla.Inicio)
        ir(Pantalla.CrearTexto)
        assertEquals("", regla.onNodeWithTag("campo").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        pulsar("Recuperar")
        regla.onNodeWithTag("campo").assertTextContains("Idea a medias")
    }

    @Test
    fun a2_editorPorPalabraRenglonYLetra() {
        val t = runBlocking { nucleo.trabajos.todos.first() }.first { it.titulo == "Tarea de biología" }
        ir(Pantalla.Editor, t.id.toString(), "0")
        regla.esperar("editor") { hay("Agregar texto") && estadoDelMotor().getInt("ancho") == 1700 }
        captura("10_editor", 600)
        val antes = File(nucleo.trabajos.carpeta(t), "pagina_1.jpg").readBytes()
        val barra = regla.comoSeVe("Editar")
        // palabra: elegir, pintar de rojo, cambiar
        centro(palabra("célula")).let { (x, y) -> toque(x, y) }
        regla.esperar("selección") { hay("«célula»") }
        pulsar("Color")
        pulsarIcono("Tinta roja")
        regla.esperar("roja") { palabra("célula").getJSONArray("l").getJSONObject(0).getString("t") == "tinta:rojo" }
        captura("11_editor_palabra_roja", 500)
        pulsar("Cambiar")
        escribirEnDialogo("neurona")
        captura("12_editor_cambiar_palabra")
        pulsarEnDialogo("Cambiar")
        regla.esperar("cambiada") { palabra("neurona"); true }
        assertEquals("la palabra corregida conserva su color", "tinta:rojo", palabra("neurona").getJSONArray("l").getJSONObject(0).getString("t"))
        // deshacer y rehacer
        pulsarIcono("Deshacer")
        regla.esperar("deshecha") { palabra("célula"); true }
        pulsarIcono("Rehacer")
        regla.esperar("rehecha") { palabra("neurona"); true }
        // letra: al elegirla la hoja se acerca sola, para poder tocar la de al lado
        pulsarIcono("Quitar selección")
        pulsar("Letra")
        val l = palabra("Todos").getJSONArray("l").getJSONObject(1)
        centro(l).let { (x, y) -> toque(x, y) }
        regla.esperar("letra elegida") { hay("«o»") }
        captura("13_editor_letra", 700)
        val vista = regla.vista(LienzoEditor::class.java)
        val cerca = l.getJSONArray("q").let { q -> vista.enPantalla(0f, q.getDouble(5).toFloat())[1] - vista.enPantalla(0f, q.getDouble(1).toFloat())[1] } / contexto.resources.displayMetrics.density
        assertTrue("la letra mide $cerca dp", cerca > 14f)
        val tapada = diferenciaMedia(barra, regla.comoSeVe("Editar"))
        assertTrue("la hoja ampliada tapa la barra de arriba ($tapada)", tapada < 4f)
        // renglón: arrastrarlo
        pulsar("Renglón")
        regla.pausa(400)
        hojaCompleta()
        val y0 = estadoDelMotor().getJSONArray("renglones").getJSONObject(0).getInt("y")
        centro(palabra("Tarea")).let { (x, y) -> toque(x, y) }
        regla.esperar("renglón elegido") { hay("«Tarea de biología»") }
        regla.pausa(900)
        val c = centro(palabra("de")).let { (x, y) -> vista.enPantalla(x, y) }
        regla.onNodeWithTag("hoja").performTouchInput {
            down(Offset(c[0], c[1])); for (i in 1..12) moveTo(Offset(c[0] + i * 9f, c[1] - i * 3f), 16)
        }
        captura("14_editor_arrastrando_renglon")
        regla.onNodeWithTag("hoja").performTouchInput { up() }
        regla.esperar("renglón movido") { estadoDelMotor().getJSONArray("renglones").getJSONObject(0).getInt("y") < y0 - 10 }
        // texto nuevo en un espacio vacío
        pulsarIcono("Quitar selección")
        pulsar("Agregar texto")
        hojaCompleta()
        toque(400f, 1500f)
        regla.onNodeWithTag("insertar").performTextInput("Preguntar en clase")
        pulsarBoton("aceptar")
        regla.esperar("texto agregado") { palabra("Preguntar"); true }
        captura("15_editor_texto_agregado", 700)
        // modo avanzado
        pulsarIcono("Más opciones")
        pulsar("Editor avanzado")
        pulsarIcono("Lista de renglones")
        val x1 = estadoDelMotor().getJSONArray("renglones").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("t") == "Preguntar en clase" }.getInt("x") }
        repeat(3) { pulsarIcono("Mover a la derecha") }
        regla.esperar("empujones") { estadoDelMotor().getJSONArray("renglones").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("t") == "Preguntar en clase" }.getInt("x") } >= x1 + 14 }
        captura("16_editor_avanzado")
        // se guarda solo, sin salir ni pulsar nada
        regla.esperar("guardado solo", 20) { runBlocking { nucleo.trabajos.uno(t.id) }!!.texto.contains("Preguntar en clase") }
        pulsarBoton("guardar")
        regla.esperar("guardado", 60) { runBlocking { nucleo.trabajos.uno(t.id) }!!.ediciones == 1 }
        val v = runBlocking { nucleo.trabajos.uno(t.id) }!!
        assertTrue(v.texto.contains("neurona") && v.texto.contains("Preguntar en clase"))
        assertEquals("la tipografía del trabajo no cambia", "Compacta", v.tipografia)
        assertFalse(antes.contentEquals(File(nucleo.trabajos.carpeta(t), "pagina_1.jpg").readBytes()))
    }

    // ------------------------------------------------------------ mi letra
    @Test
    fun b1_moldeSeDibujaEnPantalla() {
        ir(Pantalla.Tipografias)
        regla.onNodeWithText("Todavía no hay ninguna. Toma fotos de tu letra o dibújala aquí, y la app escribirá con ella.").assertIsDisplayed()
        captura("20_tipografias_vacias")
        ir(Pantalla.NuevaTipografia)
        captura("21_crear_tipografia")
        regla.onNodeWithTag("nombre").performTextInput("Mi molde")
        pulsar("Dibujándola aquí")
        pulsarBoton("crear")
        regla.esperar("primera letra") { hay("Letra a") }
        captura("22_practicar_a", 900)
        val p = nucleo.tipografias.todas.value.single()
        val mano = Mano(3)
        val e = Practica.ejercicio(Perfil.MOLDE, "lower_a")!!
        for (i in 0 until 5) {
            regla.dibujarEnPractica(regla.onNodeWithTag("lienzo"), e, mano)
            regla.waitForIdle()
            if (i == 2) captura("23_practicar_a_dibujada")
            pulsarBoton("ok")
            regla.esperar("muestra ${i + 1}") { (nucleo.tipografias.buscar(p.id)!!.conteos["lower_a"] ?: 0) == i + 1 }
        }
        regla.esperar("pasa sola a la b") { hay("Letra b") }
        val m = runBlocking { nucleo.tipografias.muestras(p.id, "lower_a") }
        assertTrue("se guardan trazos, no imágenes", m.size == 5 && m.all { it.trazos.isNotEmpty() && it.trazos.sumOf { t -> t.n } > 15 })
        // corregir una ya guardada
        pulsarIcono("Signo anterior")
        regla.esperar("regresa a la a") { hay("Letra a") }
        pulsarIcono("Muestra 2, guardada")
        pulsarIcono("Borrar lo dibujado")
        regla.dibujarEnPractica(regla.onNodeWithTag("lienzo"), e, mano)
        pulsarBoton("ok")
        regla.esperar("corregida") { runBlocking { nucleo.tipografias.muestras(p.id, "lower_a") }[1].hecha != m[1].hecha }
        assertEquals(5, nucleo.tipografias.buscar(p.id)!!.conteos["lower_a"])
        captura("24_practicar_corregida")
    }

    @Test
    fun b2_moldeCompletoYDocumento() {
        val p = nucleo.tipografias.todas.value.first { it.nombre == "Mi molde" }
        practicarTodo(p.id, Perfil.MOLDE, Mano(11)) { it.obligatorio }
        val lleno = nucleo.tipografias.buscar(p.id)!!
        assertEquals("52 letras, 10 números y 10 signos con 5 variantes", 360 to 360, lleno.obligatorias)
        ir(Pantalla.Perfil, p.id)
        regla.esperar("perfil") { hay("360 de 360") }
        captura("25_perfil_molde_completo", 1500)
        pulsar("Escribir con esta letra")
        assertEquals(RefTipografia(true, p.id), nucleo.ajustes.estilo.value.tipografia)
        val (t, avisos) = generar(Tipo.TEXTO, "El murciélago voló sobre la montaña. Mañana iré con Quique, Xavier y Wendy a jugar básquet, después haré la tarea.", nucleo.ajustes.estilo.value.copy(tinta = "grafito:2B"))
        assertTrue("todo sale con la letra propia: $avisos", avisos.prestados.isEmpty() && avisos.faltan.isEmpty() && avisos.modelo.isEmpty())
        assertEquals("Mi molde", t.tipografia)
        ir(Pantalla.Documento, t.id.toString())
        captura("26_documento_mi_molde", 1500)
    }

    @Test
    fun b3_cursivaConConexiones() {
        val p = runBlocking { nucleo.tipografias.crear("Mi cursiva", Perfil.CURSIVA) }
        practicarTodo(p.id, Perfil.CURSIVA, Mano(21, 0.0f, 1.0f)) { it.obligatorio }
        ir(Pantalla.Captura, p.id, "lower_h")
        captura("30_practicar_cursiva_h", 900)
        ir(Pantalla.Captura, p.id, "frase_TypeFlow_es_mi_aplicación")
        captura("31_practicar_frase", 900)
        val o = runBlocking { Motor.json("analizar_cursiva_json", nucleo.tipografias.carpeta(p.id).absolutePath) }
        assertTrue("aprendió uniones: $o", o.getInt("uniones") >= 30 && o.getInt("palabras") >= 20)
        ir(Pantalla.Perfil, p.id)
        captura("32_perfil_cursiva", 2500)
        val e = Estilo(tipografia = RefTipografia(true, p.id), tinta = "tinta:azul", tamano = 1.15f)
        val texto = "Hola, ¿cómo estás? Mi nombre es Jorge y esta es mi aplicación para escribir a mano. Buenos días a todos."
        val (t, a) = generar(Tipo.TEXTO, texto, e)
        assertTrue("las letras salen de sus muestras: $a", a.modelo.isEmpty())
        val uniones = runBlocking { Motor.json("resumen_escena_json", nucleo.trabajos.escena(t).absolutePath) }
        assertNotNull(uniones)
        ir(Pantalla.Documento, t.id.toString())
        captura("33_documento_cursiva", 1500)
        // separada
        runBlocking { nucleo.tipografias.conectar(p.id, false) }
        val (s, _) = generar(Tipo.TEXTO, texto, e)
        ir(Pantalla.Documento, s.id.toString())
        captura("34_documento_cursiva_separada", 1500)
        runBlocking { nucleo.tipografias.conectar(p.id, true); nucleo.trabajos.eliminar(s.id) }
    }

    @Test
    fun b4_administrarTipografias() {
        ir(Pantalla.Tipografias)
        regla.esperar("lista") { hay("Mi cursiva") && hay("Mi molde") }
        captura("35_tipografias", 1500)
        pulsarIcono("Opciones de Mi cursiva")
        pulsar("Duplicar")
        regla.esperar("copia") { nucleo.tipografias.todas.value.any { it.nombre == "Mi cursiva (copia)" } }
        val copia = nucleo.tipografias.todas.value.first { it.nombre == "Mi cursiva (copia)" }
        assertEquals(nucleo.tipografias.todas.value.first { it.nombre == "Mi cursiva" }.total, copia.total)
        regla.onNodeWithContentDescription("Opciones de Mi cursiva (copia)").performScrollTo().performClick()
        pulsar("Renombrar")
        escribirEnDialogo("Para borrar")
        pulsarEnDialogo("Renombrar")
        regla.esperar("renombrada") { nucleo.tipografias.todas.value.any { it.nombre == "Para borrar" } }
        regla.onNodeWithContentDescription("Opciones de Para borrar").performScrollTo().performClick()
        pulsar("Eliminar")
        pulsarEnDialogo("Eliminar")
        regla.esperar("eliminada") { nucleo.tipografias.todas.value.none { it.id == copia.id } }
        assertFalse(nucleo.tipografias.carpeta(copia.id).exists())
        ir(Pantalla.PracticarLetras)
        captura("36_practicar_letras", 600)
    }

    @Test
    fun b5_usarLaLetraEnOtrasApps() {
        for ((nombre, foto) in listOf("Mi molde" to "37_archivo_de_fuente", "Mi cursiva" to "38_archivo_de_fuente_cursiva")) {
            ir(Pantalla.Perfil, nucleo.tipografias.todas.value.first { it.nombre == nombre }.id)
            pulsar("Usar en otras apps")
            regla.esperar("fuente lista", 240) { regla.onAllNodes(hasTestTag("guardar_fuente")).fetchSemanticsNodes().isNotEmpty() }
            captura(foto, 1200)
            regla.pulsar(hasTestTag("guardar_fuente"))
            regla.esperar("guardada") { hay("Fuente guardada en Descargas/Typeflow") }
        }
        // lo guardado es una fuente como cualquier otra: Android la abre, conoce sus letras y turna las formas
        val r = contexto.contentResolver
        r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf("_id", "_display_name"), "_display_name LIKE 'Mi%.ttf'", null, "_display_name")!!.use { c ->
            assertEquals("las dos fuentes", 2, c.count)
            while (c.moveToNext()) {
                val f = File(contexto.cacheDir, "prueba_${c.position}.ttf")
                r.openInputStream(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))).use { e -> f.outputStream().use { e!!.copyTo(it) } }
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.createFromFile(f); textSize = 90f }
                for (x in listOf("a", "ñ", "É", "R", "7", "¿")) assertTrue("${c.getString(1)} tiene «$x»", p.hasGlyph(x))
                assertTrue("mide lo suyo", p.measureText("mmmm") > p.measureText("iiii") * 1.3f)
                fun dibujo(t: String, desde: Int) = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).apply { drawColor(-1); translate(-p.measureText(t.substring(0, desde)), 0f); drawTextRun(t, desde, desde + 1, 0, t.length, 40f, 120f, false, p) } }
                assertTrue("dos letras seguidas no salen iguales", diferenciaMedia(dibujo("aaaa", 1), dibujo("aaaa", 2)) > 0.3f)
                f.delete()
            }
        }
    }

    /** Una hoja escrita con otra letra, como la vería la cámara: luz dispareja, un poco girada y con el grano del sensor. */
    private fun hojaFotografiada(texto: String): Bitmap {
        val t = runBlocking { Motor.imagen("tira_escrita", JSONObject().put("tipo", "incluida").put("nombre", "Jorge").toString(), texto, "tinta:negro", 900, texto.lines().size, 1.6f) }!!
        val b = Bitmap.createBitmap(t.width + 160, t.height + 160, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val w = b.width.toFloat(); val h = b.height.toFloat()
        c.drawRect(0f, 0f, w, h, android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, w, h, 0xFFEEEAE2.toInt(), 0xFFC4BEB4.toInt(), android.graphics.Shader.TileMode.CLAMP) })
        c.rotate(1.2f, w / 2, h / 2)
        c.drawBitmap(t, 80f, 80f, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        val azar = kotlin.random.Random(4); val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) { val d = azar.nextInt(-6, 7); val p = px[i]; px[i] = android.graphics.Color.rgb(((p shr 16 and 255) + d).coerceIn(0, 255), ((p shr 8 and 255) + d).coerceIn(0, 255), ((p and 255) + d).coerceIn(0, 255)) }
        b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return b
    }

    @Test
    fun b6_letrasDesdeUnaFoto() {
        val p = runBlocking { nucleo.tipografias.crear("De una foto", Perfil.MOLDE, 3) }
        ir(Pantalla.LetrasDeFoto, p.id)
        captura("39_letras_de_foto", 700)
        val s = nucleo.letrasDeFotos(p.id)
        val dice = "a a a b b b d d d e e e\nA A A B B B D D D E E E\nR R R 2 2 2 5 5 5 7 7"
        val foto = hojaFotografiada(dice)
        regla.runOnIdle { s.leer(foto, "") }                 // sin decirle qué dice
        regla.esperar("foto leída", 120) { s.hojas.value.single().estado == com.typeflow.app.foto.LetrasDeFotos.Estado.Lista }
        val espera = dice.filter { !it.isWhitespace() }
        val leido = s.signos.value.joinToString("") { it.ch }
        assertEquals("una pieza por letra: $leido", espera.length, leido.length)
        val bien = espera.indices.count { espera[it] == leido[it] }
        assertTrue("reconoce $bien de ${espera.length}: $leido", bien >= espera.length - 3)
        captura("39b_letras_encontradas", 900)
        // una que esté mal se corrige tocándola; aquí se corrigen todas las que hagan falta
        regla.runOnIdle { s.signos.value.forEachIndexed { i, x -> if (x.ch != espera[i].toString() || x.dudoso) s.corregir(x, espera[i].toString()) } }
        regla.esperar("todo revisado") { hay("Agregar ${espera.length}") }
        pulsarBoton("agregar_letras")
        regla.esperar("agregadas", 60) { nucleo.tipografias.buscar(p.id)!!.total == espera.length }
        val lleno = nucleo.tipografias.buscar(p.id)!!
        assertEquals("mayúsculas y minúsculas no se mezclan", listOf(3, 3, 3, 2), listOf("lower_a", "upper_A", "upper_R", "digit_7").map { lleno.conteos[it] })
        assertFalse("no está completa: le faltan signos", com.typeflow.app.pantallas.Practica.terminada(lleno))
        assertEquals("lo que falta del 7", 1, com.typeflow.app.pantallas.Practica.faltan(lleno).first { it.first.clave == "digit_7" }.second)
        // ya se puede escribir con ella, y lo que falta sale de «Completar con»
        val (t, avisos) = generar(Tipo.TEXTO, "Beba de A a R en 25", Estilo(tipografia = RefTipografia(true, p.id), tinta = "tinta:negro"))
        assertEquals("solo se presta la «n»", listOf("n"), avisos.prestados)
        ir(Pantalla.Perfil, p.id)
        captura("39c_perfil_de_foto", 1500)
        runBlocking { nucleo.trabajos.eliminar(t.id); nucleo.tipografias.eliminar(p.id) }
        assertTrue("las fotos no se guardan", contexto.cacheDir.listFiles().orEmpty().none { it.name.startsWith("letras_") && it.walk().any { f -> f.extension == "jpg" } })
    }

    // ------------------------------------------------------------ matemáticas
    @Test
    fun c1_simbolosPropiosYCalculo() {
        practicarTodo(Tipografias.SIMBOLOS, Perfil.MATE, Mano(31, 0.10f)) { true }
        val s = nucleo.tipografias.simbolos.value
        assertEquals(s.obligatorias.second, s.obligatorias.first)
        ir(Pantalla.PracticarMate)
        captura("40_practicar_matematicas", 2000)
        ir(Pantalla.Captura, Tipografias.SIMBOLOS, "root")
        captura("41_practicar_raiz", 900)
        ir(Pantalla.Captura, Tipografias.SIMBOLOS, "exponente")
        captura("42_practicar_exponente", 900)
        nucleo.ajustes.cambiarEstilo { it.copy(fondo = "cuadros", tinta = "grafito:2B", tipografia = RefTipografia(false, "Jorge")) }
        ir(Pantalla.CrearCalculo)
        regla.onNodeWithTag("campo").performTextInput("x = \\frac{-b + \\sqrt{b^2 - 4ac}}{2a}\n\\int_{0}^{1} x^2 dx = \\frac{1}{3}")
        captura("43_calculo_nuevo", 2500)
        val texto = "1) x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}\n   x = \\frac{-6 + \\sqrt{36 - 20}}{2} = -1\n\n2) \\sqrt[3]{27} + \\sqrt{x + 1} = 5\n\n3) \\lim_{x \\to 0} \\frac{sen(x)}{x} = 1\n\n4) \\int_{0}^{\\pi} sen(x) dx = 2\n\n5) \\sum_{i=1}^{n} i = \\frac{n(n+1)}{2}\n\n6) f'(x) = 3x^2 + 2x_1 - \\frac{\\partial y}{\\partial x}"
        val (t, a) = generar(Tipo.CALCULO, texto, nucleo.ajustes.estilo.value.copy(formato = Formato.RECUADRO, aplicar = "cada"))
        assertTrue("$a", a.faltan.isEmpty() && a.modelo.isEmpty())
        assertTrue("el documento lleva sus símbolos", JSONObject(t.mate).getString("simbolos").contains(t.carpeta))
        ir(Pantalla.Documento, t.id.toString())
        captura("44_documento_calculo", 1500)
    }

    @Test
    fun c2_formatoDeRespuestaDibujado() {
        ir(Pantalla.FormatoRespuesta)
        regla.esperar("lienzo") { regla.onNodeWithTag("lienzo").fetchSemanticsNode(); true }
        regla.pausa(1200)
        pulsar("Recuadro")
        // un óvalo alrededor del ejemplo, de un solo trazo
        regla.onNodeWithTag("lienzo").performTouchInput {
            val cx = width / 2f; val cy = height / 2f
            fun p(i: Int) = Offset(cx + width * .27f * kotlin.math.cos(-1.7 + i * 6.6 / 60).toFloat(), cy + height * .33f * kotlin.math.sin(-1.7 + i * 6.6 / 60).toFloat())
            down(p(0)); for (i in 1..60) moveTo(p(i), 8); up()
        }
        captura("45_formato_respuesta", 2500)
        pulsarBoton("usar")
        assertEquals(Formato.RECUADRO, nucleo.ajustes.estilo.value.formato)
        assertEquals(1, nucleo.ajustes.recuadro.value.trazos.size)
        val (t, _) = generar(Tipo.CALCULO, "A = \\frac{8 \\cdot 5}{2} = 20 cm^2\n\nP = 2(3 + 4) = \\frac{28}{2}", nucleo.ajustes.estilo.value.copy(aplicar = "cada"))
        ir(Pantalla.Documento, t.id.toString())
        captura("46_respuesta_encerrada", 1500)
        nucleo.ajustes.cambiarEstilo { it.copy(formato = Formato.NORMAL, fondo = "rayas") }
    }

    // ------------------------------------------------------------ hojas
    @Test
    fun d1_fondoDigitalPropio() {
        ir(Pantalla.Fondos)
        captura("50_fondos", 3500)
        ir(Pantalla.FondoDigital, "copia:cuadros")
        regla.pausa(1500)
        regla.onNodeWithContentDescription("Papel Verde").performScrollTo().performClick()
        regla.onNodeWithContentDescription("Líneas Morado").performScrollTo().performClick()
        captura("51_fondo_digital", 1800)
        pulsarBoton("guardar")
        escribirEnDialogo("Cuadrícula verde")
        pulsarEnDialogo("Guardar")
        regla.esperar("fondo guardado") { nucleo.fondos.todos.value.any { it.nombre == "Cuadrícula verde" && it.propio } }
        assertEquals(nucleo.fondos.todos.value.first { it.nombre == "Cuadrícula verde" }.id, nucleo.ajustes.estilo.value.fondo)
    }

    @Test
    fun d2_fondoDesdeFoto() {
        val foto = fotoDeLibreta()
        val archivo = File(contexto.cacheDir, "libreta.jpg").apply { outputStream().use { foto.compress(Bitmap.CompressFormat.JPEG, 93, it) } }
        // el área se marca en perspectiva, como lo haría la persona sobre los renglones
        val d = JSONObject("""{"tipo":"foto","area":[[0.29,0.20],[0.86,0.18],[0.915,0.86],[0.225,0.84]]}""").put("imagen", archivo.absolutePath)
        val r = runBlocking { Motor.json("detectar_renglones_json", d.toString()) }
        assertTrue("encuentra los renglones impresos: $r", r.getBoolean("encontrado"))
        d.put("renglones", r.getDouble("renglones")).put("fase", r.getDouble("fase")).put("vista", foto.width / foto.height.toDouble())
        val f = runBlocking { nucleo.fondos.guardar("Mi libreta de espiral", d, foto) }
        ir(Pantalla.FondoFoto, f.id)
        regla.esperar("ajuste de la foto") { hay("Renglones en el área") }
        captura("52_fondo_foto_ajuste", 2500)
        regla.onNodeWithText("Mover el área").performScrollTo().performClick()
        captura("53_fondo_foto_area", 900)
        val (t, _) = generar(Tipo.TEXTO, "Apuntes de la clase de hoy. La letra sigue la inclinación de la libreta y se queda dentro del área que marqué, aunque el texto sea largo y ocupe varios renglones seguidos.", nucleo.ajustes.estilo.value.copy(fondo = f.id, tinta = "grafito:2B", tipografia = RefTipografia(false, "Ian")))
        ir(Pantalla.Documento, t.id.toString())
        captura("54_documento_en_foto", 1500)
    }

    @Test
    fun d3_tomarFotoConLaCamara() {
        ir(Pantalla.FondoFoto)
        captura("55_camara", 4000)
        pulsarBoton("disparador")
        regla.esperar("foto tomada", 40) { hay("Recortar") }
        captura("56_recortar", 700)
        pulsarBoton("continuar")
        regla.esperar("área", 40) { hay("Área para escribir") }
        captura("57_area", 700)
        pulsarBoton("continuar")
        regla.esperar("ajustes", 40) { hay("Ajustar la hoja") }
    }

    // ------------------------------------------------------------ escáner e historial
    @Test
    fun e1_laTranscripcionSeGuardaSola() {
        var intentos = 0
        nucleo.escaner.transcribir = { _, _, avisa ->
            avisa("Enviando la fotografía a Gemini…"); kotlinx.coroutines.delay(600)
            // la primera vez contesta como cuando está saturado: la app insiste sola
            if (intentos++ == 0) throw IllegalStateException("This model is currently experiencing high demand. Please try again later.")
            "Resumen de química\nEl agua hierve a 100 grados al nivel del mar."
        }
        try {
            ir(Pantalla.Escanear, "texto")
            regla.pausa(3500)
            pulsarBoton("disparador")
            regla.esperar("foto", 40) { hay("Marcar qué leer") }
            captura("60_marcar_que_leer")
            pulsarBoton("leer")
            regla.esperar("reintento") { hay("Gemini está saturado. Reintentando…") }
            regla.esperar("transcripción", 40) { hay("Escribir este texto a mano") }
            assertEquals(2, intentos)
            // ya está en la base antes de tocar nada
            val e = runBlocking { nucleo.escaneos.todos.first() }.first()
            assertEquals("Resumen de química", e.titulo); assertEquals(null, e.corregido); assertEquals(Tipo.TEXTO, e.tipo)
            captura("61_transcripcion")
            regla.onNodeWithTag("transcripcion").performTextReplacement("Resumen de química\nEl agua hierve a 100 °C al nivel del mar.")
            regla.esperar("corrección guardada") { runBlocking { nucleo.escaneos.uno(e.id) }!!.corregido?.contains("100 °C") == true }
            assertTrue("el original se conserva", runBlocking { nucleo.escaneos.uno(e.id) }!!.original.contains("100 grados"))
            pulsarBoton("usar")
            regla.esperar("pasa al texto nuevo") { regla.onNodeWithTag("campo").assertTextContains("100 °C", substring = true); true }
        } finally { nucleo.escaner.transcribir = GeminiOcr::recognize }
        runBlocking { nucleo.escaneos.registrar("x^2 + 1 = 5", true) }
        ir(Pantalla.Escaneos)
        regla.esperar("historial") { hay("Resumen de química") }
        captura("62_escaneos")
        runBlocking { nucleo.escaneos.registrar("Para borrar", false) }
        regla.esperar("nuevo") { hay("Para borrar") }
        pulsarIcono("Opciones de Para borrar")
        pulsar("Eliminar")
        pulsarEnDialogo("Eliminar")
        regla.esperar("borrado") { runBlocking { nucleo.escaneos.todos.first() }.none { it.titulo == "Para borrar" } }
    }

    /** Una sola lectura real, y solo cuando se pide: gasta una petición de Gemini. */
    @Test
    fun e2_geminiLeeDeVerdad() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gemini") == "si")
        assumeTrue(BuildConfig.TYPEFLOW_WORKER_URL.startsWith("https://"))
        val (t, _) = generar(Tipo.TEXTO, "Hola, esta es una prueba de lectura", Estilo(tipografia = RefTipografia(false, "Jorge"), tinta = "tinta:negro", tamano = 1.3f))
        val hoja = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        val recorte = Bitmap.createBitmap(hoja, 0, 120, hoja.width, 420)
        // por el mismo camino que la pantalla: foto, Worker, Gemini e historial. Si Gemini está saturado se vuelve a pedir más tarde
        var r: Escaner.Estado = Escaner.Estado.Libre
        for (ronda in 1..4) {
            regla.runOnUiThread { nucleo.escaner.leer(recorte, false) }
            val fin = System.currentTimeMillis() + 260_000
            while (nucleo.escaner.estado.value is Escaner.Estado.Leyendo && System.currentTimeMillis() < fin) Thread.sleep(200)
            r = nucleo.escaner.estado.value
            android.util.Log.i("TypeflowGemini", "Ronda $ronda, respuesta real: $r")
            if (r is Escaner.Estado.Listo) break
            nucleo.escaner.atendido(); Thread.sleep(40_000)
        }
        assertTrue("respondió: $r", r is Escaner.Estado.Listo)
        val e = runBlocking { nucleo.escaneos.uno((r as Escaner.Estado.Listo).id) }!!
        android.util.Log.i("TypeflowGemini", "Leyó: ${e.original}")
        assertTrue("Gemini leyó: ${e.original}", e.original.lowercase().contains("prueba") && e.original.lowercase().contains("hola"))
        nucleo.escaner.atendido()
        runBlocking { nucleo.escaneos.eliminar(e.id); nucleo.trabajos.eliminar(t.id) }
    }

    // ------------------------------------------------------------ exportar
    @Test
    fun g1_exportarPngPdfYZip() {
        val largo = (1..46).joinToString("\n") { "Renglón número $it de un documento de dos páginas" }
        val (t, _) = generar(Tipo.TEXTO, largo, Estilo(tipografia = RefTipografia(false, "Jorge"), tinta = "tinta:negro"))
        assertEquals(2, t.paginas)
        runBlocking { nucleo.trabajos.renombrar(t.id, "Exportación de prueba") }
        val e = runBlocking { nucleo.trabajos.uno(t.id) }!!
        runBlocking {
            val o = nucleo.exportar.abrir(e)
            assertEquals("2 imágenes guardadas en Imágenes/Typeflow", nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Png, puntos = 300)))
            nucleo.exportar.guardar(o, Salida())
            nucleo.exportar.guardar(o, Salida(formato = Salida.Formato.Jpg), zip = true)
        }
        val r = contexto.contentResolver
        r.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf("_id", "_display_name", "width", "height"), "_display_name LIKE 'Exportacion de prueba%'", null, "_display_name")!!.use { c ->
            assertEquals(2, c.count)
            c.moveToFirst()
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
            val m = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            r.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, m) }
            assertEquals("300 ppp", 2550 to 3300, m.outWidth to m.outHeight); assertEquals("image/png", m.outMimeType)
        }
        r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf("_id", "_display_name"), "_display_name LIKE 'Exportacion de prueba%'", null, "_display_name")!!.use { c ->
            assertEquals("un PDF y un ZIP", 2, c.count)
            c.moveToFirst()
            assertTrue(c.getString(1).endsWith(".pdf"))
            r.openFileDescriptor(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)), "r")!!.use { fd ->
                PdfRenderer(fd).use { pdf ->
                    assertEquals(2, pdf.pageCount)
                    pdf.openPage(1).use { p ->
                        assertEquals(612, p.width); assertEquals(792, p.height)
                        val b = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var oscuros = 0
                        for (y in 0 until 792 step 2) for (x in 0 until 612 step 2) if (android.graphics.Color.green(b.getPixel(x, y)) < 110) oscuros++
                        assertTrue("la página del PDF tiene escritura", oscuros > 300)
                    }
                }
            }
        }
        val i = runBlocking { nucleo.exportar.compartir(nucleo.exportar.abrir(e), Salida()) }
        assertEquals(android.content.Intent.ACTION_CHOOSER, i.action)
        ir(Pantalla.Documento, t.id.toString())
        regla.esperar("documento") { hay("Exportar") }
        pulsar("Exportar")
        regla.esperar("vista previa") { regla.onAllNodes(hasTestTag("vista_exportar")).fetchSemanticsNodes().isNotEmpty() }
        captura("80_exportar", 1500)
    }

    @Test
    fun h1_trabajosYAjustes() {
        ir(Pantalla.Trabajos)
        captura("90_trabajos", 1500)
        pulsarIcono("Buscar")
        regla.esperar("campo de búsqueda") { regla.onAllNodes(hasTestTag("buscar")).fetchSemanticsNodes().isNotEmpty() }
        regla.onNodeWithTag("buscar").performTextInput("murciélago")
        regla.esperar("búsqueda") { regla.onAllNodesWithText("Tarea de biología").fetchSemanticsNodes().isEmpty() }
        ir(Pantalla.Escritura, "texto")
        captura("91_ajustes_de_escritura", 3000)
        regla.onNodeWithText("Con qué se escribe").performScrollTo()
        captura("92_lapices_y_tintas", 900)
        regla.onNodeWithText("Márgenes").performScrollTo()
        captura("93_medidas")
        ir(Pantalla.Ajustes)
        captura("94_ajustes")
        ir(Pantalla.MiLetra)
        captura("95_mi_letra")
        ir(Pantalla.Crear)
        captura("96_crear")
        ir(Pantalla.Inicio)
        captura("97_inicio", 1500)
        regla.onAllNodesWithText("Practicar letras").onFirst().performScrollTo()
        captura("98_inicio_abajo")
        assertTrue(hay("Mis fondos"))
        regla.onNode(hasContentDescription("Esta es mi letra", substring = true)).fetchSemanticsNode()
    }
}
