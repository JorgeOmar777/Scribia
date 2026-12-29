package com.typeflow.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.typeflow.app.datos.Tipo
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Abre las pantallas principales y las fotografía. Se corre varias veces: en oscuro, en chico y en grande. */
@RunWith(AndroidJUnit4::class)
class PantallasTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() = esperarMotor()

    private fun ver(nombre: String, p: Pantalla, dato: String = "", extra: String = "", espera: Long = 1200) {
        regla.runOnUiThread { regla.activity.navegador.ir(p, dato, extra) }
        regla.captura(nombre, espera)
    }

    @Test
    fun todasLasPantallas() {
        val trabajos = runBlocking { nucleo.trabajos.todos.first() }
        val texto = trabajos.first { it.tipo == Tipo.TEXTO }
        val molde = nucleo.tipografias.todas.value.first { it.nombre == "Mi molde" }
        regla.captura("01_inicio", 1500)
        ver("02_trabajos", Pantalla.Trabajos, espera = 2500)
        ver("02b_papelera", Pantalla.Papelera)
        ver("03_crear", Pantalla.Crear)
        ver("04_mi_letra", Pantalla.MiLetra)
        ver("05_ajustes", Pantalla.Ajustes)
        ver("06_texto", Pantalla.CrearTexto)
        ver("07_calculo", Pantalla.CrearCalculo)
        regla.onNodeWithTag("campo").performTextInput("x = \\frac{1}{2} + \\sqrt{5}")
        regla.captura("08_calculo_con_vista", 2000)
        ver("09_escritura", Pantalla.Escritura, "texto", espera = 5000)
        ver("10_documento", Pantalla.Documento, texto.id.toString())
        ver("11_editor", Pantalla.Editor, texto.id.toString(), "0", 2500)
        // con una palabra elegida, en los dos modos: la hoja debe seguir a la vista aunque la pantalla sea chica
        val q = estadoDelMotor().getJSONArray("renglones").getJSONObject(0).getJSONArray("p").getJSONObject(1).getJSONArray("q")
        val p = regla.vista(LienzoEditor::class.java).enPantalla(((q.getDouble(0) + q.getDouble(2)) / 2).toFloat(), ((q.getDouble(1) + q.getDouble(5)) / 2).toFloat())
        regla.onNodeWithTag("hoja").performTouchInput { down(Offset(p[0], p[1])); up() }
        regla.pulsar(hasText("Color"))
        regla.captura("11b_editor_palabra", 900)
        regla.pulsar(hasContentDescription("Más opciones"))
        regla.pulsar(hasText("Editor avanzado"))
        regla.pulsar(hasContentDescription("Lista de renglones"))
        regla.captura("11c_editor_avanzado", 900)
        val alto = regla.onNodeWithTag("hoja").fetchSemanticsNode().size.height / contexto.resources.displayMetrics.density
        check(alto >= 150f) { "A la hoja solo le quedan $alto dp" }
        ver("11d_teclado", Pantalla.Editor, texto.id.toString(), "teclado", 3000)
        regla.pulsar(hasContentDescription("Seleccionar")); regla.pulsar(hasText("Palabra"))
        regla.captura("11e_teclado_seleccion", 700)
        val conTeclas = regla.onNodeWithTag("hoja").fetchSemanticsNode().size.height / contexto.resources.displayMetrics.density
        check(conTeclas >= 120f) { "Con el teclado abierto a la hoja solo le quedan $conTeclas dp" }
        regla.pulsar(hasContentDescription("Hoja y márgenes"))
        regla.captura("11f_teclado_hoja", 1500)
        ver("12_tipografias", Pantalla.Tipografias, espera = 2500)
        ver("13_perfil", Pantalla.Perfil, molde.id, espera = 2500)
        ver("13b_comparar", Pantalla.Comparar, molde.id, espera = 2500)
        ver("14_captura", Pantalla.Captura, molde.id, "upper_R")
        ver("15_mate", Pantalla.PracticarMate, espera = 2000)
        ver("16_formato", Pantalla.FormatoRespuesta, espera = 3000)
        ver("17_fondos", Pantalla.Fondos, espera = 3500)
        ver("18_fondo_digital", Pantalla.FondoDigital, "copia:rayas", espera = 2500)
        ver("19_escaneos", Pantalla.Escaneos)
        ver("20_nueva_tipografia", Pantalla.NuevaTipografia)
        ver("20b_guia", Pantalla.Guia, "", "ajustes", 2500)
        (trabajos.firstOrNull { it.titulo == "Nota exportada" } ?: trabajos.firstOrNull { it.tipo == Tipo.NOTA })?.let {
            ver("21_nota", Pantalla.Nota, it.id.toString(), espera = 2500)
            regla.pulsar(hasContentDescription("Insertar")); regla.captura("21b_nota_insertar", 900)
            regla.pulsar(hasContentDescription("Más opciones")); regla.pulsar(hasText("Papel y tamaño")); regla.captura("21c_nota_papel", 1200)
        }
        ver("22_notas", Pantalla.Notas)
        ver("23_audio", Pantalla.Notas, "audio")
        kotlinx.coroutines.runBlocking { nucleo.audios.todos.first() }.firstOrNull { it.texto.isNotBlank() }?.let { ver("24_grabacion", Pantalla.Audio, it.id.toString(), espera = 1500) }
        check(regla.onAllNodesWithText("No se pudo abrir").fetchSemanticsNodes().isEmpty())
    }
}
