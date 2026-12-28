package com.typeflow.app.datos

import android.util.AtomicFile
import com.typeflow.app.lienzo.Muestra
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Tipografía creada por la persona. Vive en su propia carpeta con perfil.json y muestras/. */
internal data class Perfil(
    val id: String,
    val nombre: String,
    /** molde, cursiva o mate (los símbolos matemáticos) */
    val estilo: String,
    val creado: Long,
    val modificado: Long,
    /** En cursiva: letras unidas entre sí o separadas. */
    val conectada: Boolean = true,
    /** Tipografía incluida con la que se completan los signos sin muestra. */
    val respaldo: String = "Ian",
    /** Cuántas muestras hay de cada signo, palabra o unión. */
    val conteos: Map<String, Int> = emptyMap(),
    val ruta: String = ""
) {
    val total: Int get() = conteos.values.sum()
    val esCursiva get() = estilo == CURSIVA

    companion object {
        const val MOLDE = "molde"
        const val CURSIVA = "cursiva"
        const val MATE = "mate"
    }
}

/**
 * Tipografías propias y símbolos matemáticos. Cada muestra se guarda en cuanto se acepta: si la app se
 * cierra a la mitad de una sesión de práctica no se pierde nada.
 */
internal class Tipografias(private val raiz: File) {
    private val candado = Mutex()
    private val _todas = MutableStateFlow<List<Perfil>>(emptyList())
    val todas: StateFlow<List<Perfil>> = _todas
    private val _simbolos = MutableStateFlow(Perfil(SIMBOLOS, "Símbolos matemáticos", Perfil.MATE, 0, 0))
    val simbolos: StateFlow<Perfil> = _simbolos

    private val carpetaPerfiles get() = File(raiz, "tipografias")
    private val carpetaSimbolos get() = File(raiz, SIMBOLOS)

    suspend fun cargar() = enDisco { publicar() }

    fun carpeta(id: String): File = if (id == SIMBOLOS) carpetaSimbolos else File(carpetaPerfiles, id)

    fun buscar(id: String): Perfil? = if (id == SIMBOLOS) _simbolos.value else _todas.value.firstOrNull { it.id == id }

    suspend fun crear(nombre: String, estilo: String): Perfil = enDisco {
        val ahora = System.currentTimeMillis()
        val p = Perfil(UUID.randomUUID().toString().take(12), nombreLibre(nombre), estilo, ahora, ahora)
        escribir(p)
        publicar()
        buscar(p.id)!!
    }

    suspend fun renombrar(id: String, nombre: String) = cambiar(id) { it.copy(nombre = nombre.trim().ifEmpty { it.nombre }) }
    suspend fun conectar(id: String, conectada: Boolean) = cambiar(id) { it.copy(conectada = conectada) }
    suspend fun respaldar(id: String, nombre: String) = cambiar(id) { it.copy(respaldo = nombre) }

    suspend fun duplicar(id: String): Perfil? = enDisco {
        val p = buscar(id) ?: return@enDisco null
        val ahora = System.currentTimeMillis()
        val q = p.copy(id = UUID.randomUUID().toString().take(12), nombre = nombreLibre(p.nombre + " (copia)"), creado = ahora, modificado = ahora)
        carpeta(id).copyRecursively(carpeta(q.id), overwrite = true)
        escribir(q)
        publicar()
        buscar(q.id)
    }

    suspend fun eliminar(id: String) = enDisco {
        carpeta(id).deleteRecursively()
        publicar()
    }

    /** Muestras guardadas de un signo, en orden. */
    suspend fun muestras(id: String, clave: String): List<Muestra> = enDisco { leer(id, clave) }

    /** La primera muestra de cada signo, para enseñar de un vistazo lo que ya se practicó. */
    suspend fun portadas(id: String): Map<String, Muestra> = enDisco {
        buscar(id)?.conteos?.keys.orEmpty().mapNotNull { k -> leer(id, k).firstOrNull()?.let { k to it } }.toMap()
    }

    /** Pone una muestra en la posición [indice] (o al final) y la deja escrita en el teléfono. */
    suspend fun guardar(id: String, clave: String, indice: Int, muestra: Muestra) = enDisco {
        val lista = leer(id, clave).toMutableList()
        if (indice in lista.indices) lista[indice] = muestra else lista += muestra
        reemplazar(id, clave, lista)
    }

    suspend fun quitar(id: String, clave: String, indice: Int) = enDisco {
        val lista = leer(id, clave).toMutableList()
        if (indice in lista.indices) {
            lista.removeAt(indice)
            reemplazar(id, clave, lista)
        }
    }

    suspend fun borrarSigno(id: String, clave: String) = enDisco { reemplazar(id, clave, emptyList()) }

    // ---------------------------------------------------------------- archivos
    private fun archivo(id: String, clave: String) = File(File(carpeta(id), "muestras"), "$clave.json")

    private fun leer(id: String, clave: String): List<Muestra> {
        val f = archivo(id, clave)
        if (!f.isFile) return emptyList()
        return runCatching {
            val a = JSONObject(f.readText()).getJSONArray("muestras")
            (0 until a.length()).map { Muestra.deJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun reemplazar(id: String, clave: String, lista: List<Muestra>) {
        val f = archivo(id, clave)
        if (lista.isEmpty()) {
            f.delete()
        } else {
            f.parentFile?.mkdirs()
            guardarTexto(f, JSONObject().put("clave", clave).put("muestras", JSONArray().also { a -> lista.forEach { m -> a.put(m.aJson()) } }).toString())
        }
        val p = buscar(id) ?: return
        val conteos = p.conteos.toMutableMap().apply { if (lista.isEmpty()) remove(clave) else put(clave, lista.size) }
        escribir(p.copy(conteos = conteos, modificado = System.currentTimeMillis()))
        publicar()
    }

    private fun escribir(p: Perfil) {
        val c = carpeta(p.id).apply { mkdirs() }
        guardarTexto(
            File(c, "perfil.json"),
            JSONObject().put("version", 1).put("id", p.id).put("nombre", p.nombre).put("estilo", p.estilo)
                .put("creado", p.creado).put("modificado", p.modificado)
                .put("config", JSONObject().put("conectada", p.conectada).put("respaldo", p.respaldo))
                .put("conteos", JSONObject(p.conteos)).toString()
        )
    }

    private fun leerPerfil(c: File): Perfil? = runCatching {
        val o = JSONObject(File(c, "perfil.json").readText())
        val conf = o.optJSONObject("config") ?: JSONObject()
        val n = o.optJSONObject("conteos") ?: contar(c)
        Perfil(
            id = c.name, nombre = o.optString("nombre"), estilo = o.optString("estilo", Perfil.MOLDE), creado = o.optLong("creado"),
            modificado = o.optLong("modificado"), conectada = conf.optBoolean("conectada", true), respaldo = conf.optString("respaldo", "Ian"),
            conteos = n.keys().asSequence().associateWith { n.getInt(it) }, ruta = c.absolutePath
        )
    }.getOrNull()

    private fun contar(c: File): JSONObject = JSONObject().also { o ->
        File(c, "muestras").listFiles { f -> f.extension == "json" }?.forEach { f ->
            runCatching { JSONObject(f.readText()).getJSONArray("muestras").length() }.getOrNull()?.let { o.put(f.nameWithoutExtension, it) }
        }
    }

    private fun publicar() {
        _todas.value = carpetaPerfiles.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { leerPerfil(it) }.sortedBy { it.creado }
        if (!File(carpetaSimbolos, "perfil.json").isFile) escribir(Perfil(SIMBOLOS, "Símbolos matemáticos", Perfil.MATE, System.currentTimeMillis(), 0))
        leerPerfil(carpetaSimbolos)?.let { _simbolos.value = it }
    }

    private fun nombreLibre(nombre: String): String {
        val base = nombre.trim().ifEmpty { "Mi letra" }
        val usados = _todas.value.map { it.nombre.lowercase() }.toSet() + setOf("ian", "jorge")
        if (base.lowercase() !in usados) return base
        return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it.lowercase() !in usados }
    }

    private suspend fun cambiar(id: String, f: (Perfil) -> Perfil) = enDisco {
        buscar(id)?.let { escribir(f(it).copy(modificado = System.currentTimeMillis())); publicar() }
        Unit
    }

    private suspend fun <T> enDisco(bloque: suspend () -> T): T = withContext(Dispatchers.IO) { candado.withLock { bloque() } }

    companion object {
        const val SIMBOLOS = "simbolos"
    }
}

/** Escritura atómica: o queda el archivo nuevo completo o se conserva el anterior. */
internal fun guardarTexto(f: File, texto: String) {
    f.parentFile?.mkdirs()
    val a = AtomicFile(f)
    val s = a.startWrite()
    try {
        s.write(texto.toByteArray(Charsets.UTF_8))
        a.finishWrite(s)
    } catch (e: Exception) {
        a.failWrite(s)
        throw e
    }
}
