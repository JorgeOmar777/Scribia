package com.typeflow.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.Tipo
import com.typeflow.app.motor.Motor
import com.typeflow.app.pantallas.EstadoHoja
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Se corre en otro proceso, después de matar la app y reiniciar el teléfono: todo lo hecho debe seguir ahí. */
@RunWith(AndroidJUnit4::class)
class DespuesDeCerrarTest {
    @Before
    fun listo() { esperarMotor(); runBlocking { nucleo.tipografias.cargar() } }

    @Test
    fun siguenLasTipografiasConSusMuestras() {
        val t = nucleo.tipografias.todas.value.associateBy { it.nombre }
        assertEquals(setOf("Mi molde", "Mi cursiva"), t.keys)
        assertEquals(260 to 260, t.getValue("Mi molde").obligatorias)
        assertEquals(Perfil.CURSIVA, t.getValue("Mi cursiva").estilo)
        val m = runBlocking { nucleo.tipografias.muestras(t.getValue("Mi molde").id, "upper_Q") }
        assertEquals(5, m.size)
        assertTrue(nucleo.tipografias.simbolos.value.conteos.getValue("root") == 5)
        assertEquals(1, nucleo.ajustes.recuadro.value.trazos.size)
    }

    @Test
    fun siguenLosFondos() {
        val f = nucleo.fondos.todos.value.filter { it.propio }
        assertTrue(f.map { it.nombre }.containsAll(listOf("Cuadrícula verde", "Mi libreta de espiral")))
        val foto = f.first { it.nombre == "Mi libreta de espiral" }
        assertTrue(foto.esFoto && java.io.File(foto.datos.getString("imagen")).length() > 20_000)
        assertNotNull(runBlocking { Motor.imagen("miniatura_fondo", foto.firma, 300) })
    }

    @Test
    fun sigueElHistorialDeEscaneos() {
        val l = runBlocking { nucleo.escaneos.todos.first() }
        val q = l.first { it.titulo == "Resumen de química" }
        assertTrue(q.original.contains("100 grados") && q.corregido!!.contains("100 °C"))
        assertTrue(l.any { it.tipo == Tipo.CALCULO })
    }

    @Test
    fun unTrabajoAbreIgualYLoAgregadoSaleConSuLetra() = runBlocking {
        val t = nucleo.trabajos.todos.first().first { it.tipografia == "Mi molde" }
        // aunque ahora esté elegida otra tipografía y otra tinta
        nucleo.ajustes.cambiarEstilo { it.copy(tipografia = com.typeflow.app.datos.RefTipografia(false, "Jorge"), tinta = "tinta:rojo") }
        val antes = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        Motor.json("editor_abrir", nucleo.trabajos.escena(t).absolutePath)
        val hoja = Motor.zona(0, com.typeflow.app.motor.Zona(0, 0, antes.width, antes.height))!!
        assertTrue("se abre con el mismo aspecto", diferencia(antes, hoja, 0, antes.height) < 1.5)
        val o = Motor.json("editor_insertar", 0, 400f, 1500f, "palabra agregada", false, "")
        val e = EstadoHoja.de(o.getJSONObject("estado"))
        assertTrue(e.renglones.any { it.t == "palabra agregada" })
        val r = Motor.json("editor_guardar")
        nucleo.trabajos.editado(t.id, r)
        val conf = JSONObject(nucleo.trabajos.uno(t.id)!!.config)
        assertEquals("propia", conf.getJSONObject("tipografia").getString("tipo"))
        assertEquals("grafito:2B", nucleo.trabajos.uno(t.id)!!.tinta)
        assertEquals("Mi molde", nucleo.trabajos.uno(t.id)!!.tipografia)
        val despues = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t)[0].path)
        assertTrue("lo ya escrito no cambia", diferencia(antes, despues, 0, 1300) < 0.6)
        assertTrue("lo nuevo sí aparece", diferencia(antes, despues, 1400, 1620) > 0.5)
        Motor.usar { it.callAttr("editor_cerrar") }
        tomarCaptura("99_trabajo_editado_despues")
        Unit
    }

    @Test
    fun sigueLaNotaYSePuedeContinuar() = runBlocking {
        val t = nucleo.trabajos.todos.first().first { it.tipo == Tipo.NOTA }
        val e = EstadoHoja.de(Motor.json("editor_abrir", nucleo.trabajos.escena(t).absolutePath))
        assertEquals(5, e.renglones.size)
        assertEquals(2, e.paginas)
        Motor.json("nota_trazo", 1, "[300,300,-1,0,500,320,-1,60,700,300,-1,120]", "tinta:rojo", 1.2f)
        assertEquals(1, Motor.json("editor_estado", 1).getJSONArray("renglones").length())
        Motor.usar { it.callAttr("editor_cerrar") }
        Unit
    }

    @Test
    fun laCopiaDeSeguridadRecuperaLoBorrado() = runBlocking {
        val archivo = java.io.File(contexto.cacheDir, "copia.zip")
        archivo.outputStream().use { nucleo.respaldo.escribir(it) }
        val cursiva = nucleo.tipografias.todas.value.first { it.nombre == "Mi cursiva" }
        val t = nucleo.trabajos.todos.first().first { it.tipografia == "Mi cursiva" }
        nucleo.tipografias.eliminar(cursiva.id)
        nucleo.trabajos.eliminar(t.id)
        val r = archivo.inputStream().use { nucleo.respaldo.leer(it) }
        assertEquals(com.typeflow.app.datos.Respaldo.Resumen(1, 0, 1, 0), r)
        assertEquals(cursiva.conteos, nucleo.tipografias.buscar(cursiva.id)!!.conteos)
        val v = nucleo.trabajos.todos.first().first { it.carpeta == t.carpeta }
        assertTrue(nucleo.trabajos.paginas(v).all { it.isFile } && v.texto == t.texto)
        assertTrue("repetirla no duplica nada", archivo.inputStream().use { nucleo.respaldo.leer(it) }.vacio)
    }

    private fun diferencia(a: Bitmap, b: Bitmap, y0: Int, y1: Int): Double {
        var s = 0.0; var n = 0
        for (y in y0 until y1 step 5) for (x in 0 until a.width step 5) { s += abs(Color.green(a.getPixel(x, y)) - Color.green(b.getPixel(x, y))); n++ }
        return s / n
    }
}
