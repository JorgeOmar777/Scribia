package com.typeflow.app.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Lo que hace falta para entender un idioma: un modelo que corre en el teléfono. */
internal class Paquete(val id: String, val nombre: String, val url: String, val bytes: Long, val sha256: String) {
    val megas get() = (bytes / 1_000_000).toInt()
}

/**
 * Los idiomas que se pueden transcribir. Cada uno se baja una sola vez, cuando la persona lo acepta; desde entonces todo
 * ocurre en el teléfono. También se puede poner desde un archivo, para no usar Internet nunca.
 */
internal class Paquetes(private val contexto: Context, raiz: File, private val alcance: CoroutineScope) {
    private val carpeta = File(raiz, "voces")
    val todos: List<Paquete> = JSONArray(contexto.assets.open("voces.json").use { it.readBytes().decodeToString() }).let { a ->
        List(a.length()) { i -> a.getJSONObject(i).let { Paquete(it.getString("id"), it.getString("nombre"), it.getString("base") + it.getString("modelo"), it.getLong("bytes"), it.getString("sha256")) } }
    }

    data class Descarga(val id: String, val hecho: Long, val total: Long, val revisando: Boolean = false)
    private val _descarga = MutableStateFlow<Descarga?>(null)
    val descarga: StateFlow<Descarga?> = _descarga
    private val _listos = MutableStateFlow(todos.filter { modelo(it.id).length() == it.bytes }.map { it.id }.toSet())
    val listos: StateFlow<Set<String>> = _listos
    private var tarea: Job? = null

    fun uno(id: String) = todos.firstOrNull { it.id == id }
    fun modelo(id: String) = File(carpeta, "$id.onnx")
    /** Qué letra o sílaba significa cada número del modelo. */
    fun letras(id: String): List<String> = contexto.assets.open("voces/$id.txt").bufferedReader().useLines { l -> l.filter { it.isNotEmpty() }.map { it.substringBeforeLast(' ') }.toList() }

    enum class Red { No, Medida, Libre }
    fun red(): Red {
        val c = contexto.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return if (c.activeNetwork == null) Red.No else if (c.isActiveNetworkMetered) Red.Medida else Red.Libre
    }

    /** Baja un paquete. Si se cortó antes, sigue desde donde iba. [alTerminar] recibe null si todo salió bien, o qué pasó. */
    fun bajar(id: String, alTerminar: (String?) -> Unit) {
        if (tarea?.isActive == true) return
        val p = uno(id) ?: return
        _descarga.value = Descarga(id, 0, p.bytes)
        tarea = alcance.launch {
            val r = runCatching { withContext(Dispatchers.IO) { bajar(p) } }
            _descarga.value = null
            r.onSuccess { _listos.value += id; alTerminar(null) }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) return@onFailure
                Log.w("TypeflowVoz", "No se bajó el paquete", e)
                alTerminar(if (e is IllegalStateException) e.message else if (red() == Red.No) "Se fue la conexión. Lo que ya se bajó se conserva: continúa cuando vuelva." else "No se pudo bajar el paquete. Inténtalo de nuevo en un momento.")
            }
        }
    }
    fun cancelar() { tarea?.cancel(); _descarga.value = null }

    private suspend fun bajar(p: Paquete) {
        carpeta.mkdirs()
        val t = File(carpeta, "${p.id}.parte")
        if (t.length() > p.bytes) t.delete()
        check(carpeta.usableSpace > p.bytes - t.length() + 40_000_000) { "No hay espacio: hacen falta ${p.megas + 40} MB libres." }
        var vueltas = 0
        while (t.length() < p.bytes) {
            val ya = t.length()
            val c = URL(p.url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "TypeFlow"); c.setRequestProperty("Accept-Encoding", "identity")
            if (ya > 0) c.setRequestProperty("Range", "bytes=$ya-")
            try {
                val codigo = c.responseCode
                check(codigo == 200 || codigo == 206) { "El servidor del paquete no respondió bien ($codigo). Inténtalo más tarde." }
                FileOutputStream(t, codigo == 206).use { s ->
                    var n = if (codigo == 206) ya else 0L
                    val b = ByteArray(1 shl 16)
                    c.inputStream.use { e ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val k = e.read(b); if (k < 0) break
                            s.write(b, 0, k); n += k
                            _descarga.value = Descarga(p.id, n, p.bytes)
                        }
                    }
                }
            } finally { c.disconnect() }
            check(++vueltas < 6) { "La descarga se corta a cada rato. Prueba con otra conexión." }
        }
        poner(p, t)
    }

    /** Un paquete que la persona ya tiene en un archivo. Se reconoce por su contenido, no por su nombre. */
    suspend fun importar(uri: Uri): Paquete = withContext(Dispatchers.IO) {
        carpeta.mkdirs()
        val t = File(carpeta, "traido.parte")
        try {
            _descarga.value = Descarga("", 0, 0, revisando = true)
            checkNotNull(contexto.contentResolver.openInputStream(uri)) { "No se pudo abrir ese archivo." }.use { e -> t.outputStream().use { e.copyTo(it, 1 shl 16) } }
            val s = suma(t)
            val p = checkNotNull(todos.firstOrNull { it.sha256 == s }) { "Ese archivo no es uno de los paquetes de voz que TypeFlow entiende." }
            check(t.renameTo(modelo(p.id))) { "No se pudo guardar el paquete." }
            _listos.value += p.id
            p
        } finally { t.delete(); _descarga.value = null }
    }

    private fun poner(p: Paquete, t: File) {
        _descarga.value = Descarga(p.id, p.bytes, p.bytes, revisando = true)
        if (suma(t) != p.sha256) { t.delete(); error("El paquete llegó dañado y se descartó. Vuelve a intentarlo.") }
        check(t.renameTo(modelo(p.id))) { "No se pudo guardar el paquete." }
    }

    private fun suma(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 18)
        f.inputStream().use { while (true) { val k = it.read(b); if (k < 0) break; d.update(b, 0, k) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    fun quitar(id: String) { modelo(id).delete(); File(carpeta, "$id.parte").delete(); _listos.value -= id }
}
