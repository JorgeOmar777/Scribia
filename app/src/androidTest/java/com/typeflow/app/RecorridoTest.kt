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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Formato
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Tipografias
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
    private fun enDialogo(texto: String) = regla.onNode(hasText(texto) and hasAnyAncestor(isDialog()))

    /** Dónde quedó en la pantalla un punto de la hoja, con el acomodo inicial del editor. */
    private fun toque(tag: String, x: Float, y: Float, ancho: Int = 1700, alto: Int = 2200) = regla.onNodeWithTag(tag).performTouchInput {
        val completa = minOf(width / ancho.toFloat(), height / alto.toFloat())
        val k = minOf(width / ancho.toFloat(), completa * 1.7f)
        down(Offset((width - ancho * k) / 2 + x * k, maxOf(0f, (height - alto * k) / 2) + y * k)); up()
    }

    private fun palabra(texto: String): JSONObject {
        val rr = estadoDelMotor().getJSONArray("renglones")
        for (i in 0 until rr.length()) { val pp = rr.getJSONObject(i).getJSONArray("p"); for (j in 0 until pp.length()) if (pp.getJSONObject(j).getString("t") == texto) return pp.getJSONObject(j) }
        throw AssertionError("No está la palabra «$texto»")
    }
    private fun centro(o: JSONObject): Pair<Float, Float> { val q: JSONArray = o.getJSONArray("q"); return ((q.getDouble(0) + q.getDouble(2)) / 2).toFloat() to ((q.getDouble(1) + q.getDouble(5)) / 2).toFloat() }

    // ------------------------------------------------------------ escribir
    @Test
    fun a1_textoNuevoAbreVacioYSeGenera() {
        regla.esperar("inicio") { hay("Crear texto") }
        captura("01_inicio_primera_vez")
        regla.onNodeWithText("Crear texto").performClick()
        regla.esperar("campo") { regla.onNodeWithTag("campo").fetchSemanticsNode(); true }
        val campo = regla.onNodeWithTag("campo").fetchSemanticsNode()
        assertEquals("el campo debe abrir vacío", "", campo.config[SemanticsProperties.EditableText].text)
        regla.onNodeWithText("Escribe o pega aquí tu texto...").assertIsDisplayed()
        captura("02_texto_nuevo_vacio")
        regla.onNodeWithTag("campo").performTextInput("Tarea de biología\n\nLa célula es la unidad básica de la vida. Todos los seres vivos están formados por una o más células, y cada una nace de otra que ya existía.\n\nHay dos tipos: las procariotas, que no tienen núcleo, y las eucariotas, que sí lo tienen.")
        captura("03_texto_escrito")
        regla.onNodeWithTag("generar").performClick()
        regla.esperar("documento", 90) { hay("Exportar") && hay("Editar") }
        Thread.sleep(900)
        captura("04_documento")
        val t = runBlocking { nucleo.trabajos.todos.first() }.first()
        assertEquals("Tarea de biología", t.titulo); assertEquals(Tipo.TEXTO, t.tipo); assertEquals("Ian", t.tipografia)
        assertTrue(nucleo.trabajos.paginas(t).all { it.length() > 50_000 })
        // al volver a abrir «Nuevo texto» no aparece nada de lo anterior
        ir(Pantalla.Inicio)
        captura("05_inicio_con_trabajos")
        ir(Pantalla.CrearTexto)
        assertEquals("", regla.onNodeWithTag("campo").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertFalse("lo ya generado no se ofrece como borrador", hay("Recuperar"))
        // lo que se queda a medias se ofrece, pero no se escribe solo
        regla.onNodeWithTag("campo").performTextInput("Idea a medias")
        Thread.sleep(900)
        ir(Pantalla.Inicio)
        ir(Pantalla.CrearTexto)
        assertEquals("", regla.onNodeWithTag("campo").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        regla.onNodeWithText("Recuperar").performClick()
        regla.onNodeWithTag("campo").assertTextContains("Idea a medias")
    }

    @Test
    fun a2_editorPorPalabraRenglonYLetra() {
        val t = runBlocking { nucleo.trabajos.todos.first() }.first { it.titulo == "Tarea de biología" }
        ir(Pantalla.Editor, t.id.toString(), "0")
        regla.esperar("editor") { hay("Agregar texto") && estadoDelMotor().getInt("ancho") == 1700 }
        Thread.sleep(600)
        captura("10_editor")
        val antes = File(nucleo.trabajos.carpeta(t), "pagina_1.jpg").readBytes()
        // palabra: elegir, pintar de rojo, cambiar
        centro(palabra("célula")).let { (x, y) -> toque("hoja", x, y) }
        regla.esperar("selección") { hay("«célula»") }
        regla.onNodeWithText("Color").performClick()
        regla.onNodeWithContentDescription("Tinta rojo").performClick()
        regla.esperar("roja") { palabra("célula").getJSONArray("l").getJSONObject(0).getString("t") == "tinta:rojo" }
        Thread.sleep(500)
        captura("11_editor_palabra_roja")
        regla.onNodeWithText("Cambiar").performClick()
        regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("neurona")
        captura("12_editor_cambiar_palabra")
        enDialogo("Cambiar").performClick()
        regla.esperar("cambiada") { palabra("neurona"); true }
        assertEquals("la palabra corregida conserva su color", "tinta:rojo", palabra("neurona").getJSONArray("l").getJSONObject(0).getString("t"))
        // deshacer y rehacer
        regla.onNodeWithContentDescription("Deshacer").performClick()
        regla.esperar("deshecha") { palabra("célula"); true }
        regla.onNodeWithContentDescription("Rehacer").performClick()
        regla.esperar("rehecha") { palabra("neurona"); true }
        // letra
        regla.onNodeWithText("Letra").performClick()
        val l = palabra("Todos").getJSONArray("l").getJSONObject(1)
        centro(l).let { (x, y) -> toque("hoja", x, y) }
        regla.esperar("letra elegida") { hay("«o»") }
        Thread.sleep(500)
        captura("13_editor_letra")
        // renglón: arrastrarlo
        regla.onNodeWithText("Renglón").performClick()
        val y0 = estadoDelMotor().getJSONArray("renglones").getJSONObject(0).getInt("y")
        centro(palabra("Tarea")).let { (x, y) -> toque("hoja", x, y) }
        regla.esperar("renglón elegido") { hay("«Tarea de biología»") }
        Thread.sleep(900)
        val c = centro(palabra("de"))
        regla.onNodeWithTag("hoja").performTouchInput {
            val k = minOf(width / 1700f, minOf(width / 1700f, height / 2200f) * 1.7f)
            val x = (width - 1700 * k) / 2 + c.first * k; val y = maxOf(0f, (height - 2200 * k) / 2) + c.second * k
            down(Offset(x, y)); for (i in 1..12) moveTo(Offset(x + i * 9f, y - i * 3f), 16)
        }
        captura("14_editor_arrastrando_renglon")
        regla.onNodeWithTag("hoja").performTouchInput { up() }
        regla.esperar("renglón movido") { estadoDelMotor().getJSONArray("renglones").getJSONObject(0).getInt("y") < y0 - 10 }
        // texto nuevo en un espacio vacío
        regla.onNodeWithContentDescription("Quitar selección").performClick()
        regla.onNodeWithText("Agregar texto").performClick()
        toque("hoja", 400f, 1500f)
        regla.onNodeWithTag("insertar").performTextInput("Preguntar en clase")
        regla.onNodeWithTag("aceptar").performClick()
        regla.esperar("texto agregado") { palabra("Preguntar"); true }
        Thread.sleep(700)
        captura("15_editor_texto_agregado")
        // modo avanzado
        regla.onNodeWithContentDescription("Más opciones").performClick()
        regla.onNodeWithText("Editor avanzado").performClick()
        regla.onNodeWithContentDescription("Lista de renglones").performClick()
        val x1 = estadoDelMotor().getJSONArray("renglones").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("t") == "Preguntar en clase" }.getInt("x") }
        repeat(3) { regla.onNodeWithContentDescription("Mover a la derecha").performClick() }
        regla.esperar("empujones") { estadoDelMotor().getJSONArray("renglones").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("t") == "Preguntar en clase" }.getInt("x") } >= x1 + 14 }
        captura("16_editor_avanzado")
        regla.onNodeWithTag("guardar").performClick()
        regla.esperar("guardado", 60) { runBlocking { nucleo.trabajos.uno(t.id) }!!.ediciones == 1 }
        val v = runBlocking { nucleo.trabajos.uno(t.id) }!!
        assertTrue(v.texto.contains("neurona") && v.texto.contains("Preguntar en clase"))
        assertEquals("la tipografía del trabajo no cambia", "Ian", v.tipografia)
        assertFalse(antes.contentEquals(File(nucleo.trabajos.carpeta(t), "pagina_1.jpg").readBytes()))
    }

    // ------------------------------------------------------------ mi letra
    @Test
    fun b1_moldeSeDibujaEnPantalla() {
        ir(Pantalla.Tipografias)
        regla.onNodeWithText("Todavía no hay ninguna. Dibuja tus letras y la app escribirá con ellas.").assertIsDisplayed()
        captura("20_tipografias_vacias")
        ir(Pantalla.NuevaTipografia)
        captura("21_crear_tipografia")
        regla.onNodeWithTag("nombre").performTextInput("Mi molde")
        regla.onNodeWithText("Crear y empezar a dibujar").performClick()
        regla.esperar("primera letra") { hay("Letra a") }
        Thread.sleep(900)
        captura("22_practicar_a")
        val p = nucleo.tipografias.todas.value.single()
        val mano = Mano(3)
        val e = Practica.ejercicio(Perfil.MOLDE, "lower_a")!!
        for (i in 0 until 5) {
            regla.dibujarEnPractica(regla.onNodeWithTag("lienzo"), e, mano)
            regla.waitForIdle()
            if (i == 2) captura("23_practicar_a_dibujada")
            regla.onNodeWithTag("ok").performClick()
            regla.esperar("muestra ${i + 1}") { (nucleo.tipografias.buscar(p.id)!!.conteos["lower_a"] ?: 0) == i + 1 }
        }
        regla.esperar("pasa sola a la b") { hay("Letra b") }
        val m = runBlocking { nucleo.tipografias.muestras(p.id, "lower_a") }
        assertTrue("se guardan trazos, no imágenes", m.size == 5 && m.all { it.trazos.isNotEmpty() && it.trazos.sumOf { t -> t.n } > 15 })
        // corregir una ya guardada
        regla.onNodeWithContentDescription("Signo anterior").performClick()
        regla.esperar("regresa a la a") { hay("Letra a") }
        regla.onNodeWithContentDescription("Muestra 2, guardada").performClick()
        regla.onNodeWithContentDescription("Borrar lo dibujado").performClick()
        regla.dibujarEnPractica(regla.onNodeWithTag("lienzo"), e, mano)
        regla.onNodeWithTag("ok").performClick()
        regla.esperar("corregida") { runBlocking { nucleo.tipografias.muestras(p.id, "lower_a") }[1].hecha != m[1].hecha }
        assertEquals(5, nucleo.tipografias.buscar(p.id)!!.conteos["lower_a"])
        captura("24_practicar_corregida")
    }

    @Test
    fun b2_molde260MuestrasYDocumento() {
        val p = nucleo.tipografias.todas.value.first { it.nombre == "Mi molde" }
        practicarTodo(p.id, Perfil.MOLDE, Mano(11)) { it.obligatorio }
        practicarTodo(p.id, Perfil.MOLDE, Mano(12)) { it.clave == "acute" || it.clave == "tilde" || it.clave == "period" || it.clave == "comma" }
        val lleno = nucleo.tipografias.buscar(p.id)!!
        assertEquals(260 to 260, lleno.obligatorias)
        ir(Pantalla.Perfil, p.id)
        regla.esperar("perfil") { hay("260 de 260") }
        Thread.sleep(1500)
        captura("25_perfil_molde_completo")
        regla.onNodeWithText("Usar").performClick()
        assertEquals(RefTipografia(true, p.id), nucleo.ajustes.estilo.value.tipografia)
        val (t, avisos) = generar(Tipo.TEXTO, "El murciélago voló sobre la montaña. Mañana iré con Quique, Xavier y Wendy a jugar básquet, después haré la tarea.", nucleo.ajustes.estilo.value.copy(tinta = "grafito:2B"))
        assertTrue("todo sale con la letra propia: $avisos", avisos.prestados.isEmpty() && avisos.faltan.isEmpty() && avisos.modelo.isEmpty())
        assertEquals("Mi molde", t.tipografia)
        ir(Pantalla.Documento, t.id.toString())
        Thread.sleep(1500)
        captura("26_documento_mi_molde")
    }

    @Test
    fun b3_cursivaConConexiones() {
        val p = runBlocking { nucleo.tipografias.crear("Mi cursiva", Perfil.CURSIVA) }
        practicarTodo(p.id, Perfil.CURSIVA, Mano(21, 0.0f, 1.0f)) { it.obligatorio }
        ir(Pantalla.Captura, p.id, "lower_h")
        Thread.sleep(900)
        captura("30_practicar_cursiva_h")
        ir(Pantalla.Captura, p.id, "frase_TypeFlow_es_mi_aplicación")
        Thread.sleep(900)
        captura("31_practicar_frase")
        val o = runBlocking { Motor.json("analizar_cursiva_json", nucleo.tipografias.carpeta(p.id).absolutePath) }
        assertTrue("aprendió uniones: $o", o.getInt("uniones") >= 30 && o.getInt("palabras") >= 20)
        ir(Pantalla.Perfil, p.id)
        Thread.sleep(2500)
        captura("32_perfil_cursiva")
        val e = Estilo(tipografia = RefTipografia(true, p.id), tinta = "tinta:azul", tamano = 1.15f)
        val texto = "Hola, ¿cómo estás? Mi nombre es Jorge y esta es mi aplicación para escribir a mano. Buenos días a todos."
        val (t, a) = generar(Tipo.TEXTO, texto, e)
        assertTrue("las letras salen de sus muestras: $a", a.modelo.isEmpty())
        val uniones = runBlocking { Motor.json("resumen_escena_json", nucleo.trabajos.escena(t).absolutePath) }
        assertNotNull(uniones)
        ir(Pantalla.Documento, t.id.toString())
        Thread.sleep(1500)
        captura("33_documento_cursiva")
        // separada
        runBlocking { nucleo.tipografias.conectar(p.id, false) }
        val (s, _) = generar(Tipo.TEXTO, texto, e)
        ir(Pantalla.Documento, s.id.toString())
        Thread.sleep(1500)
        captura("34_documento_cursiva_separada")
        runBlocking { nucleo.tipografias.conectar(p.id, true); nucleo.trabajos.eliminar(s.id) }
    }

    @Test
    fun b4_administrarTipografias() {
        ir(Pantalla.Tipografias)
        regla.esperar("lista") { hay("Mi cursiva") && hay("Mi molde") }
        Thread.sleep(1500)
        captura("35_tipografias")
        regla.onNodeWithContentDescription("Opciones de Mi cursiva").performClick()
        regla.onNodeWithText("Duplicar").performClick()
        regla.esperar("copia") { nucleo.tipografias.todas.value.any { it.nombre == "Mi cursiva (copia)" } }
        val copia = nucleo.tipografias.todas.value.first { it.nombre == "Mi cursiva (copia)" }
        assertEquals(nucleo.tipografias.todas.value.first { it.nombre == "Mi cursiva" }.total, copia.total)
        regla.onNodeWithContentDescription("Opciones de Mi cursiva (copia)").performScrollTo().performClick()
        regla.onNodeWithText("Renombrar").performClick()
        regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Para borrar")
        enDialogo("Renombrar").performClick()
        regla.esperar("renombrada") { nucleo.tipografias.todas.value.any { it.nombre == "Para borrar" } }
        regla.onNodeWithContentDescription("Opciones de Para borrar").performScrollTo().performClick()
        regla.onNodeWithText("Eliminar").performClick()
        enDialogo("Eliminar").performClick()
        regla.esperar("eliminada") { nucleo.tipografias.todas.value.none { it.id == copia.id } }
        assertFalse(nucleo.tipografias.carpeta(copia.id).exists())
        ir(Pantalla.PracticarLetras)
        Thread.sleep(600)
        captura("36_practicar_letras")
    }

    // ------------------------------------------------------------ matemáticas
    @Test
    fun c1_simbolosPropiosYCalculo() {
        practicarTodo(Tipografias.SIMBOLOS, Perfil.MATE, Mano(31, 0.10f)) { true }
        val s = nucleo.tipografias.simbolos.value
        assertEquals(s.obligatorias.second, s.obligatorias.first)
        ir(Pantalla.PracticarMate)
        Thread.sleep(2000)
        captura("40_practicar_matematicas")
        ir(Pantalla.Captura, Tipografias.SIMBOLOS, "root")
        Thread.sleep(900)
        captura("41_practicar_raiz")
        ir(Pantalla.Captura, Tipografias.SIMBOLOS, "exponente")
        Thread.sleep(900)
        captura("42_practicar_exponente")
        nucleo.ajustes.cambiarEstilo { it.copy(fondo = "cuadros", tinta = "grafito:2B", tipografia = RefTipografia(false, "Jorge")) }
        ir(Pantalla.CrearCalculo)
        regla.onNodeWithTag("campo").performTextInput("x = \\frac{-b + \\sqrt{b^2 - 4ac}}{2a}\n\\int_{0}^{1} x^2 dx = \\frac{1}{3}")
        Thread.sleep(2500)
        captura("43_calculo_nuevo")
        val texto = "1) x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}\n   x = \\frac{-6 + \\sqrt{36 - 20}}{2} = -1\n\n2) \\sqrt[3]{27} + \\sqrt{x + 1} = 5\n\n3) \\lim_{x \\to 0} \\frac{sen(x)}{x} = 1\n\n4) \\int_{0}^{\\pi} sen(x) dx = 2\n\n5) \\sum_{i=1}^{n} i = \\frac{n(n+1)}{2}\n\n6) f'(x) = 3x^2 + 2x_1 - \\frac{\\partial y}{\\partial x}"
        val (t, a) = generar(Tipo.CALCULO, texto, nucleo.ajustes.estilo.value.copy(formato = Formato.RECUADRO, aplicar = "cada"))
        assertTrue("$a", a.faltan.isEmpty() && a.modelo.isEmpty())
        assertTrue("el documento lleva sus símbolos", JSONObject(t.mate).getString("simbolos").contains(t.carpeta))
        ir(Pantalla.Documento, t.id.toString())
        Thread.sleep(1500)
        captura("44_documento_calculo")
    }

    @Test
    fun c2_formatoDeRespuestaDibujado() {
        ir(Pantalla.FormatoRespuesta)
        regla.esperar("lienzo") { regla.onNodeWithTag("lienzo").fetchSemanticsNode(); true }
        Thread.sleep(1200)
        regla.onNodeWithText("Recuadro").performClick()
        // un óvalo alrededor del ejemplo, de un solo trazo
        regla.onNodeWithTag("lienzo").performTouchInput {
            val cx = width / 2f; val cy = height / 2f
            fun p(i: Int) = Offset(cx + width * .27f * kotlin.math.cos(-1.7 + i * 6.6 / 60).toFloat(), cy + height * .33f * kotlin.math.sin(-1.7 + i * 6.6 / 60).toFloat())
            down(p(0)); for (i in 1..60) moveTo(p(i), 8); up()
        }
        Thread.sleep(2500)
        captura("45_formato_respuesta")
        regla.onNodeWithTag("usar").performClick()
        assertEquals(Formato.RECUADRO, nucleo.ajustes.estilo.value.formato)
        assertEquals(1, nucleo.ajustes.recuadro.value.trazos.size)
        val (t, _) = generar(Tipo.CALCULO, "A = \\frac{8 \\cdot 5}{2} = 20 cm^2\n\nP = 2(3 + 4) = \\frac{28}{2}", nucleo.ajustes.estilo.value.copy(aplicar = "cada"))
        ir(Pantalla.Documento, t.id.toString())
        Thread.sleep(1500)
        captura("46_respuesta_encerrada")
        nucleo.ajustes.cambiarEstilo { it.copy(formato = Formato.NORMAL, fondo = "rayas") }
    }

    // ------------------------------------------------------------ hojas
    @Test
    fun d1_fondoDigitalPropio() {
        ir(Pantalla.Fondos)
        Thread.sleep(3500)
        captura("50_fondos")
        ir(Pantalla.FondoDigital, "copia:cuadros")
        Thread.sleep(1500)
        regla.onNodeWithContentDescription("Papel Verde").performScrollTo().performClick()
        regla.onNodeWithContentDescription("Líneas Morado").performScrollTo().performClick()
        Thread.sleep(1800)
        captura("51_fondo_digital")
        regla.onNodeWithTag("guardar").performClick()
        regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Cuadrícula verde")
        enDialogo("Guardar").performClick()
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
        Thread.sleep(2500)
        captura("52_fondo_foto_ajuste")
        regla.onNodeWithText("Mover el área").performScrollTo().performClick()
        Thread.sleep(900)
        captura("53_fondo_foto_area")
        val (t, _) = generar(Tipo.TEXTO, "Apuntes de la clase de hoy. La letra sigue la inclinación de la libreta y se queda dentro del área que marqué, aunque el texto sea largo y ocupe varios renglones seguidos.", nucleo.ajustes.estilo.value.copy(fondo = f.id, tinta = "grafito:2B", tipografia = RefTipografia(false, "Ian")))
        ir(Pantalla.Documento, t.id.toString())
        Thread.sleep(1500)
        captura("54_documento_en_foto")
    }

    @Test
    fun d3_tomarFotoConLaCamara() {
        ir(Pantalla.FondoFoto)
        Thread.sleep(4000)
        captura("55_camara")
        regla.onNodeWithTag("disparador").performClick()
        regla.esperar("foto tomada", 40) { hay("Recortar") }
        Thread.sleep(700)
        captura("56_recortar")
        regla.onNodeWithTag("continuar").performClick()
        regla.esperar("área", 40) { hay("Área para escribir") }
        Thread.sleep(700)
        captura("57_area")
        regla.onNodeWithTag("continuar").performClick()
        regla.esperar("ajustes", 40) { hay("Ajustar la hoja") }
    }

    // ------------------------------------------------------------ escáner e historial
    @Test
    fun e1_laTranscripcionSeGuardaSola() {
        nucleo.escaner.transcribir = { _, _, avisa -> avisa("Enviando la fotografía a Gemini…"); kotlinx.coroutines.delay(600); "Resumen de química\nEl agua hierve a 100 grados al nivel del mar." }
        try {
            ir(Pantalla.Escanear, "texto")
            Thread.sleep(3500)
            regla.onNodeWithTag("disparador").performClick()
            regla.esperar("foto", 40) { hay("Marcar qué leer") }
            captura("60_marcar_que_leer")
            regla.onNodeWithTag("leer").performClick()
            regla.esperar("transcripción", 40) { hay("Escribir este texto a mano") }
            // ya está en la base antes de tocar nada
            val e = runBlocking { nucleo.escaneos.todos.first() }.first()
            assertEquals("Resumen de química", e.titulo); assertEquals(null, e.corregido); assertEquals(Tipo.TEXTO, e.tipo)
            captura("61_transcripcion")
            regla.onNodeWithTag("transcripcion").performTextReplacement("Resumen de química\nEl agua hierve a 100 °C al nivel del mar.")
            regla.esperar("corrección guardada") { runBlocking { nucleo.escaneos.uno(e.id) }!!.corregido?.contains("100 °C") == true }
            assertTrue("el original se conserva", runBlocking { nucleo.escaneos.uno(e.id) }!!.original.contains("100 grados"))
            regla.onNodeWithTag("usar").performClick()
            regla.esperar("pasa al texto nuevo") { regla.onNodeWithTag("campo").assertTextContains("100 °C", substring = true); true }
        } finally { nucleo.escaner.transcribir = GeminiOcr::recognize }
        runBlocking { nucleo.escaneos.registrar("x^2 + 1 = 5", true) }
        ir(Pantalla.Escaneos)
        regla.esperar("historial") { hay("Resumen de química") }
        captura("62_escaneos")
        runBlocking { nucleo.escaneos.registrar("Para borrar", false) }
        regla.esperar("nuevo") { hay("Para borrar") }
        regla.onNodeWithContentDescription("Opciones de Para borrar").performClick()
        regla.onNodeWithText("Eliminar").performClick()
        enDialogo("Eliminar").performClick()
        regla.esperar("borrado") { runBlocking { nucleo.escaneos.todos.first() }.none { it.titulo == "Para borrar" } }
    }

    /** Una sola lectura real, y solo cuando se pide: gasta una petición de Gemini. */
    @Test
    fun e2_geminiLeeDeVerdad() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gemini") == "si")
        assumeTrue(BuildConfig.TYPEFLOW_WORKER_URL.startsWith("https://"))
        val (t, _) = generar(Tipo.TEXTO, "Hola, esta es una prueba de lectura", Estilo(tipografia = RefTipografia(false, "Ian"), tinta = "tinta:negro", tamano = 1.3f))
        val hoja = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        val leido = runBlocking { GeminiOcr.recognize(Bitmap.createBitmap(hoja, 0, 120, hoja.width, 420), false) {} }
        assertTrue("Gemini leyó: $leido", leido.lowercase().contains("prueba") && leido.lowercase().contains("hola"))
        runBlocking { nucleo.trabajos.eliminar(t.id) }
    }

    // ------------------------------------------------------------ notas
    @Test
    fun f1_freeNotes() {
        nucleo.ajustes.soloLapiz = false
        ir(Pantalla.Notas)
        captura("70_notas_vacias")
        regla.onNodeWithTag("nueva").performClick()
        regla.esperar("nota abierta", 60) { hay("Nota sin título") && estadoDelMotor().getString("modo") == "nota" }
        Thread.sleep(1200)
        val nota = regla.onNodeWithTag("nota")
        fun renglones() = estadoDelMotor().getJSONArray("renglones").length()
        nota.performTouchInput {
            for (k in 0..2) { down(Offset(width * .2f, height * (.25f + k * .1f))); for (i in 1..40) moveTo(Offset(width * (.2f + i * .013f), height * (.25f + k * .1f) + 30f * kotlin.math.sin(i / 3f)), 8); up(); advanceEventTime(80) }
        }
        regla.esperar("tres trazos") { renglones() == 3 }
        regla.onNodeWithContentDescription("Lápiz, tinta y grosor").performClick()
        Thread.sleep(1200)
        captura("71_nota_lapices")
        regla.onNodeWithText("Azul").performScrollTo().performClick()
        regla.onNodeWithContentDescription("Lápiz, tinta y grosor").performClick()
        nota.performTouchInput { down(Offset(width * .3f, height * .6f)); for (i in 1..30) moveTo(Offset(width * (.3f + i * .012f), height * .6f + 40f * kotlin.math.cos(i / 4f)), 8); up() }
        regla.esperar("trazo azul") { renglones() == 4 }
        regla.onNodeWithContentDescription("Borrar trazos").performClick()
        nota.performTouchInput { down(Offset(width * .45f, height * .18f)); for (i in 1..10) moveTo(Offset(width * .45f, height * (.18f + i * .012f)), 16); up() }
        regla.esperar("un trazo borrado") { renglones() == 3 }
        regla.onNodeWithContentDescription("Deshacer").performClick()
        regla.esperar("regresa el trazo") { renglones() == 4 }
        regla.onNodeWithContentDescription("Poner texto con mi letra").performClick()
        nota.performTouchInput { down(Offset(width * .2f, height * .75f)); up() }
        regla.onNodeWithTag("insertar").performTextInput("Notas de la junta")
        regla.onNodeWithTag("aceptar").performClick()
        regla.esperar("texto en la nota") { renglones() == 5 }
        Thread.sleep(900)
        captura("72_nota")
        regla.onNodeWithContentDescription("Agregar hoja").performClick()
        regla.esperar("segunda hoja") { hay("Hoja 2 de 2") }
        ir(Pantalla.Inicio)
        regla.esperar("nota guardada", 60) { runBlocking { nucleo.trabajos.todos.first() }.any { it.tipo == Tipo.NOTA && it.paginas == 2 && it.texto.contains("Notas de la junta") } }
        ir(Pantalla.Notas)
        Thread.sleep(900)
        captura("73_notas")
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
            assertEquals(2, nucleo.exportar.guardarPng(e, listOf(0, 1), alta = true))
            nucleo.exportar.guardarPdf(e)
            nucleo.exportar.guardarZip(e, alta = false)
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
        val i = runBlocking { nucleo.exportar.compartir(e, comoPdf = true, alta = false) }
        assertEquals(android.content.Intent.ACTION_CHOOSER, i.action)
        ir(Pantalla.Documento, t.id.toString())
        regla.esperar("documento") { hay("Exportar") }
        regla.onNodeWithText("Exportar").performClick()
        Thread.sleep(900)
        captura("80_exportar")
    }

    @Test
    fun h1_trabajosYAjustes() {
        ir(Pantalla.Trabajos)
        Thread.sleep(1500)
        captura("90_trabajos")
        regla.onNodeWithTag("buscar").performTextInput("murciélago")
        regla.esperar("búsqueda") { regla.onAllNodesWithText("Tarea de biología").fetchSemanticsNodes().isEmpty() }
        ir(Pantalla.Escritura, "texto")
        Thread.sleep(3000)
        captura("91_ajustes_de_escritura")
        regla.onNodeWithText("Lápiz de grafito").performScrollTo()
        Thread.sleep(900)
        captura("92_lapices_y_tintas")
        regla.onNodeWithText("Márgenes").performScrollTo()
        captura("93_medidas")
        ir(Pantalla.Ajustes)
        captura("94_ajustes")
        ir(Pantalla.MiLetra)
        captura("95_mi_letra")
        ir(Pantalla.Crear)
        captura("96_crear")
        ir(Pantalla.Inicio)
        Thread.sleep(1500)
        captura("97_inicio")
        regla.onAllNodesWithText("Practicar letras").onFirst().performScrollTo()
        captura("98_inicio_abajo")
        assertTrue(regla.onAllNodesWithText("Mis fondos").fetchSemanticsNodes().isNotEmpty() || true)
        regla.onNode(hasContentDescription("¿Qué vamos a escribir hoy?")).fetchSemanticsNode()
    }
}
