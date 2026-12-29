package com.typeflow.app

import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.typeflow.app.datos.Base
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Orden
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.ui.Pantalla
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** Carpetas, arrastrar, papelera, borradores y colores, con dedos de verdad. Va después de RecorridoTest. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BibliotecaEnPantallaTest {
    @get:Rule
    val regla = createAndroidComposeRule<MainActivity>()

    @Before
    fun listo() = esperarMotor()

    private fun ir(p: Pantalla, dato: String = "", extra: String = "") { regla.runOnIdle { regla.activity.navegador.ir(p, dato, extra) }; regla.pausa(500) }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty()
    private fun esta(etiqueta: String) = regla.onAllNodesWithTag(etiqueta).fetchSemanticsNodes().isNotEmpty()
    private fun lugarDe(etiqueta: String): Offset = regla.onNodeWithTag(etiqueta).fetchSemanticsNode().boundsInRoot.let { Offset(it.center.x, it.top + it.height * 0.35f) }
    private fun trabajos() = runBlocking { nucleo.trabajos.todos.first() }
    private fun carpetas() = runBlocking { nucleo.biblioteca.carpetas.first() }
    private fun texto(titulo: String): Trabajo = runBlocking { nucleo.trabajos.generar(Tipo.TEXTO, titulo, Estilo(fondo = "blanca"), null).first }

    /** Mantiene el dedo, lo lleva de un punto a otro y lo levanta. */
    private fun arrastrar(de: Offset, a: Offset, captura: String? = null) {
        regla.onRoot().performTouchInput { down(de); advanceEventTime(700); for (i in 1..12) { moveTo(de + (a - de) * (i / 12f)); advanceEventTime(24) } }
        regla.pausa(250)
        captura?.let { tomarCaptura(it) }
        regla.onRoot().performTouchInput { up() }
        regla.pausa(500)
    }

    @Test
    fun a1_laBaseDeAntesSeConservaAlActualizar() = runBlocking {
        val nombre = "anterior.db"
        contexto.deleteDatabase(nombre)
        val f = contexto.getDatabasePath(nombre).apply { parentFile?.mkdirs() }
        // las tablas tal como las creaba la versión anterior de la app
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE `escaneos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `titulo` TEXT NOT NULL, `tipo` TEXT NOT NULL, `original` TEXT NOT NULL, `corregido` TEXT, `creado` INTEGER NOT NULL, `modificado` INTEGER NOT NULL)")
            db.execSQL(
                "CREATE TABLE `trabajos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `titulo` TEXT NOT NULL, `tipo` TEXT NOT NULL, `texto` TEXT NOT NULL, `tipografia` TEXT NOT NULL, `perfil` TEXT NOT NULL, " +
                    "`fondo` TEXT NOT NULL, `tinta` TEXT NOT NULL, `margenes` TEXT NOT NULL, `mate` TEXT NOT NULL, `config` TEXT NOT NULL, `paginas` INTEGER NOT NULL, `carpeta` TEXT NOT NULL, " +
                    "`creado` INTEGER NOT NULL, `modificado` INTEGER NOT NULL, `ediciones` INTEGER NOT NULL)"
            )
            db.execSQL("INSERT INTO escaneos VALUES (3, 'Apuntes', 'texto', 'original', NULL, 100, 200)")
            db.execSQL("INSERT INTO trabajos VALUES (7, 'Mi tarea', 'texto', 'cuerpo', 'Ian', 'molde', 'Rayado', 'grafito:HB', '{}', '{}', '{}', 2, 'abc123', 1000, 2000, 4)")
            db.version = 1
        }
        val b = Base.abrir(contexto, nombre)
        val t = b.trabajos().todos().first().single()
        assertEquals("Mi tarea", t.titulo); assertEquals(2, t.paginas); assertEquals("abc123", t.carpeta); assertEquals(4, t.ediciones)
        assertEquals("queda en la raíz y sin borrar", listOf(0L, 0L), listOf(t.lugar, t.borrado)); assertEquals(2000, t.abierto)
        assertEquals("original", b.escaneos().lista().single().texto)
        b.carpetas().agregar(com.typeflow.app.datos.Carpeta(nombre = "Nueva", creada = 1, modificada = 1))
        b.close()
        contexto.deleteDatabase(nombre)
        Unit
    }

    @Test
    fun b1_carpetasDentroDeCarpetas() {
        ir(Pantalla.Trabajos)
        for (nombre in listOf("Universidad", "Recetas")) {
            regla.pulsar(hasTestTag("nuevo")); regla.pulsar(hasText("Carpeta"))
            regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(nombre)
            regla.pulsar(hasText("Crear") and hasAnyAncestor(isDialog()))
            regla.esperar("carpeta $nombre") { esta("cosa_$nombre") }
        }
        regla.captura("a0_biblioteca", 1200)
        regla.onNodeWithTag("cosa_Universidad").performTouchInput { down(Offset(center.x, height * .3f)); up() }
        regla.esperar("carpeta vacía") { hay("Carpeta vacía") }
        regla.pulsar(hasTestTag("nuevo")); regla.pulsar(hasText("Carpeta"))
        regla.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Matemáticas")
        regla.pulsar(hasText("Crear") and hasAnyAncestor(isDialog()))
        regla.esperar("subcarpeta") { esta("cosa_Matemáticas") }
        val u = carpetas().first { it.nombre == "Universidad" }
        assertEquals(u.id, carpetas().first { it.nombre == "Matemáticas" }.padre)
        // lo que se crea aquí dentro, aquí se queda
        regla.pulsar(hasTestTag("nuevo")); regla.pulsar(hasText("Texto"))
        regla.esperar("campo") { esta("campo") }
        regla.onNodeWithTag("campo").performTextInput("Límites y continuidad")
        regla.pulsar(hasTestTag("generar"))
        regla.esperar("documento", 90) { hay("Exportar") }
        assertEquals(u.id, trabajos().first { it.titulo == "Límites y continuidad" }.lugar)
    }

    @Test
    fun b2_arrastrarALaCarpetaYAcomodar() {
        nucleo.ajustes.ordenBiblioteca = Orden.Modificado
        val a = texto("Primera hoja suelta"); val b = texto("Segunda hoja suelta")
        ir(Pantalla.Trabajos)
        regla.esperar("hojas sueltas") { esta("cosa_Segunda hoja suelta") && esta("cosa_Universidad") }
        val antes = trabajos().map { it.id to it.lugar }.toSet()
        // un dedo que pasa rápido desplaza la lista: no levanta, no abre y no mueve nada
        regla.onRoot().performTouchInput { val p = lugarDe("cosa_Segunda hoja suelta"); down(p); for (i in 1..8) moveTo(p - Offset(0f, 30f * i), 12); up() }
        regla.pausa(700)
        assertEquals("nada cambió de lugar", antes, trabajos().map { it.id to it.lugar }.toSet())
        assertEquals("ni se abrió", Pantalla.Trabajos, regla.runOnIdle { regla.activity.navegador.actual.pantalla })
        regla.onNodeWithTag("rejilla").performTouchInput { down(center); for (i in 1..12) moveTo(center + Offset(0f, 60f * i), 12); up() }
        regla.pausa(700)
        // mantener y soltar sin mover: solo elige
        regla.onRoot().performTouchInput { down(lugarDe("cosa_Segunda hoja suelta")); advanceEventTime(700); up() }
        regla.esperar("un elegido") { hay("1 elegido") }
        assertEquals(antes, trabajos().map { it.id to it.lugar }.toSet())
        regla.pulsar(hasContentDescription("Dejar de elegir"))
        // ahora sí, de la hoja a la carpeta
        val u = carpetas().first { it.nombre == "Universidad" }
        arrastrar(lugarDe("cosa_Segunda hoja suelta"), lugarDe("cosa_Universidad"), "a1_arrastrando_a_carpeta")
        regla.esperar("dentro de Universidad") { trabajos().first { it.id == b.id }.lugar == u.id }
        tomarCaptura("a2_aviso_movido")
        assertEquals("lo demás sigue en su sitio", 0L, trabajos().first { it.id == a.id }.lugar)
        regla.pulsar(hasText("Deshacer"))
        regla.esperar("de vuelta en la raíz") { trabajos().first { it.id == b.id }.lugar == 0L }
        // acomodar: la carpeta Recetas antes de Universidad
        regla.pausa(600)
        val r0 = lugarDe("cosa_Recetas"); val u0 = lugarDe("cosa_Universidad")
        val ancho = regla.onNodeWithTag("cosa_Universidad").fetchSemanticsNode().boundsInRoot.width
        if (r0.x > u0.x) arrastrar(r0, u0 - Offset(ancho * .42f, 0f), "a3_acomodando") else arrastrar(u0, r0 - Offset(ancho * .42f, 0f), "a3_acomodando")
        regla.esperar("orden propio") { nucleo.ajustes.ordenBiblioteca == Orden.Mio }
        regla.pausa(700)
        assertTrue("cambiaron de lugar entre sí", (lugarDe("cosa_Recetas").x < lugarDe("cosa_Universidad").x) == (r0.x > u0.x))
        nucleo.ajustes.ordenBiblioteca = Orden.Modificado
    }

    @Test
    fun b3_buscarListaYFavoritos() {
        runBlocking { nucleo.biblioteca.favorito(Cosa.DeTrabajo(trabajos().first { it.titulo == "Límites y continuidad" }), true) }
        ir(Pantalla.Trabajos)
        regla.pulsar(hasContentDescription("Buscar"))
        regla.esperar("campo de búsqueda") { esta("buscar") }
        regla.onNodeWithTag("buscar").performTextInput("procariotas")          // está en el contenido, no en el título
        regla.esperar("encontrado por su contenido") { esta("cosa_Tarea de biología") && !esta("cosa_Universidad") }
        regla.captura("a4_buscar")
        regla.onNodeWithTag("buscar").performTextReplacement("límites")
        regla.esperar("encontrado dentro de una carpeta") { esta("cosa_Límites y continuidad") && hay("Universidad") }
        regla.pulsar(hasContentDescription("Buscar"))
        regla.pulsar(hasText("Favoritos"))
        regla.esperar("solo favoritos") { esta("cosa_Límites y continuidad") && !esta("cosa_Tarea de biología") }
        regla.pulsar(hasText("Todo"))
        regla.pulsar(hasContentDescription("Ver en lista"))
        regla.captura("a5_lista", 900)
        regla.pulsar(hasContentDescription("Ver en cuadrícula"))
    }

    @Test
    fun c1_papeleraConCarpetasYSubcarpetas() {
        val b = nucleo.biblioteca
        val ids = runBlocking {
            val t = b.crearCarpeta("Temporal", 0); val s = b.crearCarpeta("Dentro", t)
            val x = texto("Hoja en temporal"); val y = texto("Hoja más adentro")
            b.mover(listOf(Cosa.DeTrabajo(x)), t); b.mover(listOf(Cosa.DeTrabajo(y)), s)
            listOf(t, s, x.id, y.id)
        }
        ir(Pantalla.Trabajos)
        regla.esperar("temporal") { esta("cosa_Temporal") }
        regla.pulsar(hasContentDescription("Opciones de Temporal")); regla.pulsar(hasText("Eliminar"))
        regla.esperar("dice lo que se va") { regla.onAllNodes(hasText("2 documentos y 1 subcarpeta", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        regla.captura("a6_eliminar_carpeta")
        regla.pulsar(hasText("Eliminar") and hasAnyAncestor(isDialog()))
        fun hojas() = trabajos().filter { it.id in ids.drop(2) }
        fun dirs() = carpetas().filter { it.id in ids.take(2) }          // carpetas y trabajos se numeran aparte
        regla.esperar("fuera de la biblioteca") { hojas().isEmpty() && dirs().isEmpty() }
        ir(Pantalla.Papelera)
        regla.esperar("en la papelera") { esta("eliminado_Temporal") && !esta("eliminado_Hoja en temporal") }
        regla.captura("a7_papelera", 700)
        regla.pulsar(hasContentDescription("Restaurar «Temporal»"))
        regla.esperar("todo de vuelta") { hojas().size == 2 && dirs().size == 2 }
        val (t, s, x, y) = ids
        assertEquals("cada cosa donde estaba", listOf(t, s, t), listOf(trabajos().first { it.id == x }.lugar, trabajos().first { it.id == y }.lugar, carpetas().first { it.id == s }.padre))
        assertTrue(nucleo.trabajos.escena(trabajos().first { it.id == y }).isFile)
        // para siempre: se borran también los archivos
        val carpeta = nucleo.trabajos.carpeta(trabajos().first { it.id == y })
        runBlocking { b.aPapelera(listOf(Cosa.DeCarpeta(carpetas().first { it.id == t }))) }
        regla.esperar("otra vez en la papelera") { esta("eliminado_Temporal") }
        regla.pulsar(hasContentDescription("Eliminar «Temporal» para siempre"))
        regla.pulsar(hasText("Eliminar para siempre"))
        regla.esperar("borrada") { !carpeta.exists() }
        assertEquals("los originales de fuera siguen", 1, trabajos().count { it.titulo == "Primera hoja suelta" })
        // lo que lleva demasiado tiempo se va solo; lo reciente no
        runBlocking {
            val v = texto("Hoja vieja")
            b.aPapelera(listOf(Cosa.DeTrabajo(v)))
            b.caducar(); assertTrue(b.papelera.first().any { it.nombre == "Hoja vieja" })
            b.caducar(System.currentTimeMillis() + (Biblioteca.DIAS + 1) * 86_400_000L); assertTrue(b.papelera.first().none { it.nombre == "Hoja vieja" })
        }
    }

    @Test
    fun d1_loBorradoNoVuelveComoBorrador() {
        fun contenido() = regla.onNodeWithTag("campo").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        fun abrir() { ir(Pantalla.Inicio); ir(Pantalla.CrearTexto); regla.esperar("campo") { esta("campo") } }
        abrir()
        if (hay("Recuperar")) regla.pulsar(hasContentDescription("Descartar lo pendiente"))
        regla.onNodeWithTag("campo").performTextInput("Esto se va a borrar")
        abrir()
        regla.pulsar(hasText("Recuperar"))
        regla.esperar("recuperado") { contenido() == "Esto se va a borrar" }
        regla.onNodeWithTag("campo").performTextReplacement("")
        regla.pausa(200)
        abrir()
        assertFalse("lo borrado reapareció", hay("Recuperar"))
        assertEquals("", contenido())
        // deshacer trae de vuelta lo borrado, y el borrador lo sigue
        regla.onNodeWithTag("campo").performTextInput("Una idea")
        regla.pausa(700)
        regla.onNodeWithTag("campo").performTextReplacement("")
        regla.pausa(700)
        regla.pulsar(hasContentDescription("Deshacer"))
        regla.esperar("deshecho") { contenido() == "Una idea" }
        regla.captura("a8_borrador_deshacer")
        abrir()
        assertTrue(hay("Recuperar"))
        regla.pulsar(hasContentDescription("Descartar lo pendiente"))
        abrir()
        assertFalse(hay("Recuperar"))
    }

    @Test
    fun d2_unaNotaSinNadaNoSeGuarda() {
        val antes = trabajos().size
        ir(Pantalla.Notas)
        regla.pulsar(hasTestTag("nueva"))
        regla.esperar("nota abierta", 60) { regla.runOnIdle { regla.activity.navegador.actual.pantalla } == Pantalla.Nota && esta("nota") }
        regla.pausa(900)
        ir(Pantalla.Inicio)
        regla.esperar("sin nota vacía") { trabajos().size == antes }
        // con algo escrito sí
        ir(Pantalla.Notas)
        regla.pulsar(hasTestTag("nueva"))
        regla.esperar("nota abierta", 60) { regla.runOnIdle { regla.activity.navegador.actual.pantalla } == Pantalla.Nota && esta("nota") }
        regla.pausa(1500)
        regla.onNodeWithTag("nota").performTouchInput { down(Offset(width * .3f, height * .3f)); for (i in 1..20) moveTo(Offset(width * (.3f + i * .02f), height * .3f), 8); up() }
        regla.pausa(900)
        ir(Pantalla.Inicio)
        regla.pausa(1500)
        assertEquals(antes + 1, trabajos().size)
    }

    @Test
    fun e1_coloresPropios() {
        ir(Pantalla.Escritura, "texto")
        regla.pulsar(hasText("Digital"))
        regla.pausa(900)
        regla.pulsar(hasContentDescription("Elegir otro color"))
        regla.esperar("elegir color") { esta("tono") }
        regla.onNodeWithTag("tono").performTouchInput { down(Offset(width * .8f, height / 2f)); up() }
        regla.onNodeWithTag("viveza").performTouchInput { down(Offset(width * .8f, height * .4f)); moveTo(Offset(width * .85f, height * .45f)); up() }
        regla.onNodeWithTag("nombre_color").performTextInput("Mi violeta")
        regla.captura("b0_elegir_color", 900)
        regla.pulsar(hasTestTag("guardar_color"))
        regla.esperar("color guardado") { nucleo.colores.todos.value.any { it.nombre == "Mi violeta" } }
        val c = nucleo.colores.todos.value.first { it.nombre == "Mi violeta" }
        regla.esperar("en uso") { nucleo.ajustes.estilo.value.tinta == "tinta:#${c.color}" }
        regla.captura("b1_digital", 1500)
        regla.pulsar(hasText("Real"))
        regla.captura("b2_real", 1500)
        regla.pulsar(hasText("2H"))
        assertEquals("grafito:2H", nucleo.ajustes.estilo.value.tinta)
        nucleo.ajustes.cambiarEstilo { it.copy(tinta = "grafito:HB") }
    }
}
