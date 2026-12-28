package com.typeflow.app.datos

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Copia de seguridad en un solo ZIP: letras, símbolos, hojas, trabajos e historial. La persona decide dónde
 * guardarla. Sirve para cambiar de teléfono o cuando hay que desinstalar para poner otra versión de prueba.
 */
internal class Respaldo(
    private val context: Context, private val raiz: File, private val base: Base,
    private val tipografias: Tipografias, private val fondos: Fondos
) {
    internal data class Resumen(val tipografias: Int, val fondos: Int, val trabajos: Int, val escaneos: Int) {
        val vacio get() = tipografias + fondos + trabajos + escaneos == 0
    }

    suspend fun guardar(uri: Uri) = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "No se pudo crear el archivo." }.use { escribir(it) }
    }

    suspend fun recuperar(uri: Uri): Resumen = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openInputStream(uri)) { "No se pudo abrir ese archivo." }.use { leer(it) }
    }

    suspend fun escribir(salida: OutputStream) {
        val datos = JSONObject().put("app", "typeflow").put("version", 1)
            .put("escaneos", JSONArray().also { a -> base.escaneos().lista().forEach { a.put(it.aJson()) } })
            .put("trabajos", JSONArray().also { a -> base.trabajos().lista().forEach { a.put(it.aJson()) } })
        ZipOutputStream(salida.buffered()).use { z ->
            z.putNextEntry(ZipEntry(INDICE)); z.write(datos.toString().toByteArray(Charsets.UTF_8)); z.closeEntry()
            for (carpeta in CARPETAS) File(raiz, carpeta).walkTopDown().filter { it.isFile && it.extension != "tmp" }.forEach { f ->
                z.putNextEntry(ZipEntry("archivos/" + f.relativeTo(raiz).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    /** Agrega lo que falta sin tocar lo que ya hay: recuperar dos veces la misma copia no duplica nada. */
    suspend fun leer(entrada: InputStream): Resumen {
        val paso = File(raiz.parentFile, "recuperando").apply { deleteRecursively(); mkdirs() }
        try {
            var indice: JSONObject? = null
            ZipInputStream(entrada.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    if (e.name == INDICE) { indice = JSONObject(z.readBytes().toString(Charsets.UTF_8)); continue }
                    val f = File(paso, e.name)
                    // un ZIP preparado con «../» no puede escribir fuera de la carpeta de paso
                    require(f.canonicalPath.startsWith(paso.canonicalPath + File.separator)) { "Ese archivo no es una copia de TypeFlow." }
                    f.parentFile?.mkdirs()
                    f.outputStream().use { z.copyTo(it) }
                }
            }
            val datos = requireNotNull(indice?.takeIf { it.optString("app") == "typeflow" }) { "Ese archivo no es una copia de TypeFlow." }
            val archivos = File(paso, "archivos")
            val letras = mezclar(archivos, "tipografias")
            val hojas = mezclar(archivos, "fondos")
            val simbolos = simbolos(File(archivos, Tipografias.SIMBOLOS))
            var trabajos = 0
            val vivos = base.trabajos().carpetas().toSet()
            for (t in datos.getJSONArray("trabajos").objetos().map { trabajoDe(it) }) {
                val origen = File(File(archivos, "trabajos"), t.carpeta)
                if (t.carpeta in vivos || !File(origen, "escena.npz").isFile) continue
                mover(origen, File(File(raiz, "trabajos"), t.carpeta))
                base.trabajos().agregar(t)
                trabajos++
            }
            var escaneos = 0
            val ya = base.escaneos().lista().map { it.creado to it.original }.toSet()
            for (e in datos.getJSONArray("escaneos").objetos().map { escaneoDe(it) }) if ((e.creado to e.original) !in ya) { base.escaneos().agregar(e); escaneos++ }
            tipografias.cargar()
            fondos.cargar()
            return Resumen(letras + simbolos, hojas, trabajos, escaneos)
        } finally { paso.deleteRecursively() }
    }

    private fun mezclar(archivos: File, carpeta: String): Int = File(archivos, carpeta).listFiles { f -> f.isDirectory }.orEmpty().count { c ->
        val destino = File(File(raiz, carpeta), c.name)
        if (destino.exists()) false else { mover(c, destino); true }
    }

    /** Los símbolos son un solo grupo: se agregan los que la persona todavía no ha dibujado aquí. */
    private fun simbolos(origen: File): Int {
        val destino = File(raiz, Tipografias.SIMBOLOS)
        val nuevos = File(origen, "muestras").listFiles { f -> f.extension == "json" && !File(File(destino, "muestras"), f.name).exists() }.orEmpty()
        if (nuevos.isEmpty()) return 0
        nuevos.forEach { it.copyTo(File(File(destino, "muestras").apply { mkdirs() }, it.name)) }
        // sin conteos, la app los vuelve a calcular a partir de los archivos
        val perfil = File(destino, "perfil.json").takeIf { it.isFile } ?: File(origen, "perfil.json")
        guardarTexto(File(destino, "perfil.json"), JSONObject(perfil.readText()).apply { remove("conteos"); put("modificado", System.currentTimeMillis()) }.toString())
        return 1
    }

    private fun mover(a: File, b: File) { b.parentFile?.mkdirs(); if (!a.renameTo(b)) { a.copyRecursively(b, overwrite = true); a.deleteRecursively() } }

    companion object {
        private const val INDICE = "typeflow.json"
        private val CARPETAS = listOf("tipografias", Tipografias.SIMBOLOS, "fondos", "trabajos")

        private fun JSONArray.objetos() = (0 until length()).map { getJSONObject(it) }

        private fun Escaneo.aJson() = JSONObject().put("titulo", titulo).put("tipo", tipo).put("original", original).put("corregido", corregido ?: JSONObject.NULL).put("creado", creado).put("modificado", modificado)
        private fun escaneoDe(o: JSONObject) = Escaneo(
            titulo = o.getString("titulo"), tipo = o.getString("tipo"), original = o.getString("original"), corregido = if (o.isNull("corregido")) null else o.getString("corregido"),
            creado = o.getLong("creado"), modificado = o.getLong("modificado")
        )

        private fun Trabajo.aJson() = JSONObject().put("titulo", titulo).put("tipo", tipo).put("texto", texto).put("tipografia", tipografia).put("perfil", perfil).put("fondo", fondo).put("tinta", tinta)
            .put("margenes", margenes).put("mate", mate).put("config", config).put("paginas", paginas).put("carpeta", carpeta).put("creado", creado).put("modificado", modificado).put("ediciones", ediciones)

        private fun trabajoDe(o: JSONObject) = Trabajo(
            titulo = o.getString("titulo"), tipo = o.getString("tipo"), texto = o.getString("texto"), tipografia = o.getString("tipografia"), perfil = o.getString("perfil"), fondo = o.getString("fondo"),
            tinta = o.getString("tinta"), margenes = o.getString("margenes"), mate = o.getString("mate"), config = o.getString("config"), paginas = o.getInt("paginas"),
            carpeta = File(o.getString("carpeta")).name, creado = o.getLong("creado"), modificado = o.getLong("modificado"), ediciones = o.getInt("ediciones")
        )
    }
}
