package com.typeflow.app.datos

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Una hoja para escribir encima: incluida, digital modificada por la persona o hecha con una foto. */
internal data class Fondo(
    val id: String,
    val nombre: String,
    /** Descripción que entiende el motor (ver fondos.py). */
    val datos: JSONObject,
    val propio: Boolean,
    val creado: Long = 0
) {
    val esFoto get() = datos.optString("tipo") == "foto"
    /** Cambia cuando cambia el dibujo: sirve para no volver a pintar miniaturas iguales. */
    val firma: String get() = datos.toString()
}

/** Mis fondos: los que vienen con la app y los que crea la persona, que se guardan en el teléfono. */
internal class Fondos(private val raiz: File) {
    private val candado = Mutex()
    private var incluidos: List<Fondo> = emptyList()
    private val _todos = MutableStateFlow<List<Fondo>>(emptyList())
    val todos: StateFlow<List<Fondo>> = _todos

    private val carpeta get() = File(raiz, "fondos")

    fun buscar(id: String): Fondo? = _todos.value.firstOrNull { it.id == id }

    /** [catalogo] es la lista de diseños incluidos que entrega el motor. */
    suspend fun cargar(catalogo: List<Fondo>? = null) = enDisco {
        if (catalogo != null) incluidos = catalogo
        publicar()
    }

    suspend fun guardar(nombre: String, datos: JSONObject, foto: Bitmap? = null, id: String? = null): Fondo = enDisco {
        val quien = id ?: UUID.randomUUID().toString().take(12)
        val c = File(carpeta, quien).apply { mkdirs() }
        val d = JSONObject(datos.toString())
        if (foto != null) {
            val f = File(c, "foto.jpg")
            val tmp = File(c, "foto.tmp")
            tmp.outputStream().use { foto.compress(Bitmap.CompressFormat.JPEG, 93, it) }
            check(tmp.renameTo(f)) { "No se pudo guardar la fotografía del fondo." }
            d.put("imagen", f.absolutePath)
        }
        val creado = buscar(quien)?.creado?.takeIf { it > 0 } ?: System.currentTimeMillis()
        escribir(quien, nombre.trim().ifEmpty { "Mi hoja" }, d, creado)
        publicar()
        buscar(quien)!!
    }

    suspend fun renombrar(id: String, nombre: String) = enDisco {
        buscar(id)?.takeIf { it.propio }?.let { escribir(id, nombre.trim().ifEmpty { it.nombre }, it.datos, it.creado) }
        publicar()
    }

    suspend fun duplicar(id: String): Fondo? = enDisco {
        val f = buscar(id) ?: return@enDisco null
        val nuevo = UUID.randomUUID().toString().take(12)
        val c = File(carpeta, nuevo).apply { mkdirs() }
        val d = JSONObject(f.datos.toString())
        if (f.esFoto) {
            val copia = File(c, "foto.jpg")
            File(d.getString("imagen")).copyTo(copia, overwrite = true)
            d.put("imagen", copia.absolutePath)
        }
        escribir(nuevo, f.nombre + " (copia)", d, System.currentTimeMillis())
        publicar()
        buscar(nuevo)
    }

    suspend fun eliminar(id: String) = enDisco {
        if (buscar(id)?.propio == true) File(carpeta, id).deleteRecursively()
        publicar()
    }

    private fun escribir(id: String, nombre: String, datos: JSONObject, creado: Long) =
        guardarTexto(File(File(carpeta, id), "fondo.json"), JSONObject().put("nombre", nombre).put("creado", creado).put("fondo", datos).toString())

    private fun publicar() {
        val propios = carpeta.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { c ->
            runCatching {
                val o = JSONObject(File(c, "fondo.json").readText())
                val d = o.getJSONObject("fondo")
                // la ruta absoluta puede cambiar si el teléfono mueve la app: la foto siempre está junto al JSON
                if (d.optString("tipo") == "foto") d.put("imagen", File(c, "foto.jpg").absolutePath)
                Fondo(c.name, o.getString("nombre"), d, true, o.optLong("creado"))
            }.getOrNull()
        }.sortedByDescending { it.creado }
        _todos.value = propios + incluidos
    }

    private suspend fun <T> enDisco(bloque: suspend () -> T): T = withContext(Dispatchers.IO) { candado.withLock { bloque() } }
}
