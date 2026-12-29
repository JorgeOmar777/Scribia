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
        assertEquals(360 to 360, t.getValue("Mi molde").obligatorias)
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
        Unit
    }

    @Test
    fun sigueLaNotaConSusHojas() = runBlocking {
        val t = nucleo.trabajos.todos.first().first { it.titulo == "Nota de prueba" }
        val c = com.typeflow.app.nota.CarpetaNota(nucleo.trabajos.carpeta(t))
        val n = c.leer()
        assertEquals(0, c.danadas)
        assertEquals(listOf(5, 1), n.hojas.map { it.elementos.size })
        // si el teléfono se apagó mientras se escribía una hoja, se abre su versión anterior y no se pierde la nota
        c.guardar(n.con(n.hojas[0].copy(elementos = n.hojas[0].elementos.drop(1))))
        val hojas = java.io.File(nucleo.trabajos.carpeta(t), "hojas").listFiles()!!.filter { it.name.startsWith(n.hojas[0].id + "-") }.sortedBy { it.nameWithoutExtension.substringAfterLast('-').toInt() }
        hojas.last().writeBytes(hojas.last().readBytes().copyOf(40))
        val d = com.typeflow.app.nota.CarpetaNota(nucleo.trabajos.carpeta(t))
        assertEquals(5, d.leer().hojas[0].elementos.size); assertEquals(1, d.danadas)
        Unit
    }

    @Test
    fun loEscritoALaCarreraSeRecupera() = runBlocking {
        // la app se cerró después de guardar el texto y antes de pintar la página: al volver a abrirse, la pinta sola
        val fin = System.currentTimeMillis() + 60_000
        var t: com.typeflow.app.datos.Trabajo?
        do { Thread.sleep(300); t = nucleo.trabajos.todos.first().firstOrNull { it.texto.startsWith("Esto se escribió justo antes") } } while ((t == null || !nucleo.trabajos.paginas(t)[0].isFile) && System.currentTimeMillis() < fin)
        val pagina = BitmapFactory.decodeFile(nucleo.trabajos.paginas(t!!)[0].path)
        var azul = 0
        for (y in 100 until 320 step 2) for (x in 200 until 1500 step 2) pagina.getPixel(x, y).let { c -> if (Color.blue(c) > Color.red(c) + 60) azul++ }
        assertTrue("la página recuperada tiene lo escrito ($azul)", azul > 400)
    }

    @Test
    fun siguenLasGrabacionesConSuTexto() = runBlocking {
        val a = nucleo.audios.todos.first().first { it.nombre == "Explicación de cálculo" }
        assertTrue(nucleo.audios.archivo(a).length() > 1000 && a.texto.contains("integral definida") && a.trabajoId != 0L)
        assertTrue(com.typeflow.app.audio.TextoConTiempos.deJson(a.transcripcion).parrafos.size == 2)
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

    /** La 1.0 guardaba menos datos de cada trabajo y no conocía carpetas, grabaciones ni colores: su copia es el camino para traer todo a esta versión. */
    @Test
    fun laCopiaDeLaVersionAnteriorTambienSirve() = runBlocking {
        val archivo = java.io.File(contexto.cacheDir, "copia.zip"); val vieja = java.io.File(contexto.cacheDir, "copia_vieja.zip")
        archivo.outputStream().use { nucleo.respaldo.escribir(it) }
        java.util.zip.ZipOutputStream(vieja.outputStream()).use { z ->
            java.util.zip.ZipFile(archivo).use { a ->
                for (e in a.entries()) {
                    val b = a.getInputStream(e).readBytes()
                    z.putNextEntry(java.util.zip.ZipEntry(e.name))
                    z.write(if (e.name != "typeflow.json") b else JSONObject(String(b)).apply {
                        put("version", 1)
                        listOf("carpetas", "audios", "colores").forEach { remove(it) }
                        val l = getJSONArray("trabajos")
                        for (i in 0 until l.length()) l.getJSONObject(i).let { o -> listOf("id", "lugar", "favorito", "orden", "abierto", "borrado", "borradoCon", "portada").forEach { o.remove(it) } }
                    }.toString().toByteArray())
                    z.closeEntry()
                }
            }
        }
        val t = nucleo.trabajos.todos.first().first { it.tipografia == "Mi molde" }
        nucleo.trabajos.eliminar(t.id)
        val r = vieja.inputStream().use { nucleo.respaldo.leer(it) }
        assertEquals(com.typeflow.app.datos.Respaldo.Resumen(0, 0, 1, 0), r)
        val v = nucleo.trabajos.todos.first().first { it.carpeta == t.carpeta }
        assertTrue(nucleo.trabajos.paginas(v).all { it.isFile })
        assertEquals(t.copy(id = v.id, lugar = 0, favorito = false, orden = 0, abierto = t.modificado, portada = ""), v)
    }

    private fun diferencia(a: Bitmap, b: Bitmap, y0: Int, y1: Int): Double {
        var s = 0.0; var n = 0
        for (y in y0 until y1 step 5) for (x in 0 until a.width step 5) { s += abs(Color.green(a.getPixel(x, y)) - Color.green(b.getPixel(x, y))); n++ }
        return s / n
    }
}
