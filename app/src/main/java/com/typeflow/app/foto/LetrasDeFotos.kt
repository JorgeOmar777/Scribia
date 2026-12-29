package com.typeflow.app.foto

import android.graphics.Bitmap
import android.util.Log
import com.typeflow.app.datos.Perfil
import com.typeflow.app.lienzo.Muestra
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.motor.Motor
import com.typeflow.app.pantallas.Practica
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Lo que se encontró en las fotos de la letra de una persona, antes de entrar a su tipografía. Vive fuera de la pantalla: girar el
 * teléfono o salir un momento no pierde lo que ya se revisó. La lectura es del teléfono (letras.py): ninguna foto sale de él, y
 * los archivos se borran al terminar.
 */
internal class LetrasDeFotos(val perfil: String, private val alcance: CoroutineScope, private val carpeta: File) {
    enum class Estado { Leyendo, Lista, SinLetras, Error }
    data class Hoja(val id: Int, val mini: Bitmap, val archivo: File, val texto: String, val estado: Estado, val aviso: String = "", val foto: Int = 0)

    /** Una letra encontrada: el recorte de la foto y qué parece ser. */
    data class Signo(val hoja: Int, val i: Int, val ch: String, val seguro: Float, val otros: List<String>, val recorte: Bitmap, val sirve: Boolean = true, val revisado: Boolean = false) {
        val clave get() = "$hoja-$i"
        /** No se reconoció con suficiente seguridad: conviene que la persona lo confirme. */
        val dudoso get() = sirve && !revisado && (seguro < DUDA || Practica.claveDe(ch) == null)
    }

    private val _hojas = MutableStateFlow(emptyList<Hoja>())
    val hojas: StateFlow<List<Hoja>> = _hojas
    private val _signos = MutableStateFlow(emptyList<Signo>())
    val signos: StateFlow<List<Signo>> = _signos
    private val turno = Mutex()
    private var siguiente = 1

    /** Lee una foto ya recortada y derecha. [texto]: lo que dice, si la persona lo escribió. */
    fun leer(foto: Bitmap, texto: String) {
        val id = siguiente++
        val f = File(carpeta.apply { mkdirs() }, "hoja_$id.jpg")
        val k = 260f / maxOf(foto.width, foto.height)
        val mini = Bitmap.createScaledBitmap(foto, (foto.width * k).toInt().coerceAtLeast(1), (foto.height * k).toInt().coerceAtLeast(1), true)
        _hojas.update { it + Hoja(id, mini, f, texto, Estado.Leyendo) }
        alcance.launch {
            withContext(Dispatchers.IO) { f.outputStream().use { foto.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
            leer(id)
        }
    }

    /** Vuelve a leer una foto sabiendo qué dice. Las correcciones que se hubieran hecho en ella se pierden. */
    fun decir(id: Int, texto: String) {
        cambiar(id) { it.copy(texto = texto, estado = Estado.Leyendo, aviso = "") }
        _signos.update { l -> l.filter { it.hoja != id } }
        alcance.launch { leer(id) }
    }

    private fun cambiar(id: Int, f: (Hoja) -> Hoja) = _hojas.update { l -> l.map { if (it.id == id) f(it) else it } }

    private suspend fun leer(id: Int) = turno.withLock {
        val h = _hojas.value.firstOrNull { it.id == id } ?: return@withLock
        try {
            if (h.foto != 0) Motor.llamar("letras_soltar", h.foto)
            val o = Motor.json("letras_leer", h.archivo.absolutePath, h.texto)
            val foto = o.getInt("foto"); val a = o.getJSONArray("signos")
            val puntos = Motor.bytes("letras_cuadros", foto, LADO)
            val l = withContext(Dispatchers.Default) {
                List(a.length()) { i ->
                    val s = a.getJSONObject(i)
                    // la tinta queda en el canal alfa: en pantalla toma el color del tema
                    val b = Bitmap.createBitmap(LADO, LADO, Bitmap.Config.ARGB_8888)
                    b.setPixels(IntArray(LADO * LADO) { k -> (puntos[i * LADO * LADO + k].toInt() and 0xFF) shl 24 }, 0, LADO, 0, 0, LADO, LADO)
                    Signo(id, i, s.getString("c"), s.getDouble("s").toFloat(), s.getString("o").map { it.toString() }, b)
                }
            }
            if (_hojas.value.none { it.id == id }) { Motor.llamar("letras_soltar", foto); return@withLock }      // la quitaron mientras se leía
            _signos.update { it.filter { s -> s.hoja != id } + l }
            val aviso = if (h.texto.isNotBlank() && o.getDouble("coincide") < 0.55) "Lo que escribiste no se parece a la foto, así que se leyó sin esa ayuda." else ""
            cambiar(id) { it.copy(estado = if (l.isEmpty()) Estado.SinLetras else Estado.Lista, foto = foto, aviso = aviso) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e("TypeflowLetras", "No se pudo leer la foto", e)
            cambiar(id) { it.copy(estado = Estado.Error, aviso = describirFalla(e, "No se pudo leer esta foto. Prueba con otra más cercana o con más luz.")) }
        }
    }

    fun quitar(id: Int) {
        val h = _hojas.value.firstOrNull { it.id == id } ?: return
        _hojas.update { l -> l.filter { it.id != id } }
        _signos.update { l -> l.filter { it.hoja != id } }
        h.archivo.delete()
        if (h.foto != 0) alcance.launch { runCatching { Motor.llamar("letras_soltar", h.foto) } }
    }

    private fun cambiar(s: Signo, f: (Signo) -> Signo) = _signos.update { l -> l.map { if (it.clave == s.clave) f(it) else it } }
    /** La persona dice qué letra es, o confirma la que se propuso. */
    fun corregir(s: Signo, ch: String) = cambiar(s) { it.copy(ch = ch, revisado = true, sirve = true, otros = (listOf(it.ch) + it.otros).filter { o -> o != ch }.distinct().take(4)) }
    fun descartar(s: Signo) = cambiar(s) { it.copy(sirve = false, revisado = true) }
    fun recuperar(s: Signo) = cambiar(s) { it.copy(sirve = true) }
    fun aceptarTodo() = _signos.update { l -> l.map { if (it.sirve) it.copy(revisado = true) else it } }

    /** Todo lo aceptado, convertido en trazos y repartido por signo, lo más claro primero. */
    suspend fun muestras(estilo: String): Map<String, List<Muestra>> {
        val sale = LinkedHashMap<String, MutableList<Muestra>>()
        val derivadas = LinkedHashMap<String, MutableList<Muestra>>()
        val usables = _signos.value.filter { it.sirve && !it.dudoso && Practica.claveDe(it.ch) != null }.sortedByDescending { if (it.revisado) 1f else it.seguro }
        val ahora = System.currentTimeMillis()
        for ((hoja, l) in usables.groupBy { it.hoja }) {
            val foto = _hojas.value.firstOrNull { it.id == hoja }?.foto ?: continue
            for (tanda in l.chunked(40)) {
                val r = JSONArray(Motor.texto("letras_trazos", foto, JSONArray().also { a -> tanda.forEach { s -> a.put(JSONArray().put(s.i).put(s.ch)) } }.toString()))
                tanda.forEachIndexed { k, s ->
                    val o = r.getJSONObject(k)
                    for (c in o.keys()) {
                        val a = o.getJSONArray(c)
                        val m = Muestra(UUID.randomUUID().toString().take(8), List(a.length()) { Trazo.deJson(a.getJSONArray(it)) }, if (estilo == Perfil.CURSIVA) "aislada" else "", "", false, ahora, foto = true)
                        Practica.claveDe(c)?.let { clave -> (if (c == s.ch) sale else derivadas).getOrPut(clave) { ArrayList() } += m }
                    }
                }
            }
        }
        // el acento de una «á» sirve si no hay acentos sueltos suficientes
        for ((k, l) in derivadas) sale.getOrPut(k) { ArrayList() } += l
        return sale
    }

    fun limpiar() {
        val fotos = _hojas.value.map { it.foto }.filter { it != 0 }
        _hojas.value = emptyList(); _signos.value = emptyList()
        carpeta.deleteRecursively()
        alcance.launch { fotos.forEach { f -> runCatching { Motor.llamar("letras_soltar", f) } } }
    }

    companion object {
        const val LADO = 96
        const val DUDA = 0.6f
    }
}
