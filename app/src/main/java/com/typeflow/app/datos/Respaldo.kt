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
 * Copia de seguridad en un solo ZIP: letras, símbolos, hojas, biblioteca, grabaciones, colores e historial. La persona decide dónde
 * guardarla. Sirve para cambiar de teléfono o cuando hay que desinstalar para poner otra versión de prueba.
 */
internal class Respaldo(
    private val context: Context, private val raiz: File, private val base: Base,
    private val tipografias: Tipografias, private val fondos: Fondos
) {
    internal data class Resumen(val tipografias: Int, val fondos: Int, val trabajos: Int, val escaneos: Int, val audios: Int = 0) {
        val vacio get() = tipografias + fondos + trabajos + escaneos + audios == 0
    }

    suspend fun guardar(uri: Uri) = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "No se pudo crear el archivo." }.use { escribir(it) }
    }

    suspend fun recuperar(uri: Uri): Resumen = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openInputStream(uri)) { "No se pudo abrir ese archivo." }.use { leer(it) }
    }

    suspend fun escribir(salida: OutputStream) {
        val datos = JSONObject().put("app", "typeflow").put("version", 2)
            .put("escaneos", JSONArray().also { a -> base.escaneos().lista().forEach { a.put(it.aJson()) } })
            .put("trabajos", JSONArray().also { a -> base.trabajos().lista().forEach { a.put(it.aJson()) } })
            .put("carpetas", JSONArray().also { a -> base.carpetas().lista().forEach { a.put(it.aJson()) } })
            .put("audios", JSONArray().also { a -> base.audios().lista().forEach { a.put(it.aJson()) } })
            .put("colores", JSONArray().also { a -> base.colores().lista().forEach { a.put(it.aJson()) } })
        ZipOutputStream(salida.buffered()).use { z ->
            z.putNextEntry(ZipEntry(INDICE)); z.write(datos.toString().toByteArray(Charsets.UTF_8)); z.closeEntry()
            // lo que se está grabando ahora mismo todavía no es una grabación: entra en la copia cuando se termina
            for (carpeta in CARPETAS) File(raiz, carpeta).walkTopDown().onEnter { it.name != "grabando" }.filter { it.isFile && it.extension != "tmp" }.forEach { f ->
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
            val lugares = carpetas(datos)
            var trabajos = 0
            // número que tenía cada trabajo en la copia -> el que tiene aquí; las grabaciones lo necesitan para seguir junto a su nota
            val numeros = HashMap<Long, Long>()
            val vivos = base.trabajos().lista().associate { it.carpeta to it.id }
            for (o in datos.getJSONArray("trabajos").objetos()) {
                val t = trabajoDe(o)
                val viejo = o.optLong("id")
                vivos[t.carpeta]?.let { numeros[viejo] = it }
                val origen = File(File(archivos, "trabajos"), t.carpeta)
                if (t.carpeta in vivos || !(File(origen, "escena.npz").isFile || File(origen, "nota.json").isFile)) continue
                mover(origen, File(File(raiz, "trabajos"), t.carpeta))
                numeros[viejo] = base.trabajos().agregar(t.copy(lugar = lugares[t.lugar] ?: 0, borradoCon = lugares[t.borradoCon] ?: 0))
                trabajos++
            }
            var audios = 0
            val sonidos = base.audios().lista().map { it.archivo }.toSet()
            for (a in datos.optJSONArray("audios")?.objetos().orEmpty().map { audioDe(it) }) {
                val origen = File(File(archivos, "audios"), a.archivo)
                if (a.archivo in sonidos || !origen.isFile) continue
                mover(origen, File(File(raiz, "audios"), a.archivo))
                val onda = a.archivo.substringBeforeLast('.') + ".onda"
                File(File(archivos, "audios"), onda).let { if (it.isFile) mover(it, File(File(raiz, "audios"), onda)) }
                base.audios().agregar(a.copy(trabajoId = numeros[a.trabajoId] ?: 0))
                audios++
            }
            val colores = base.colores().lista().map { it.color to it.nombre }.toSet()
            for (c in datos.optJSONArray("colores")?.objetos().orEmpty().map { colorDe(it) }) if ((c.color to c.nombre) !in colores) base.colores().agregar(c)
            mezclar(archivos, "plantillas")
            var escaneos = 0
            val ya = base.escaneos().lista().map { it.creado to it.original }.toSet()
            for (e in datos.getJSONArray("escaneos").objetos().map { escaneoDe(it) }) if ((e.creado to e.original) !in ya) { base.escaneos().agregar(e); escaneos++ }
            tipografias.cargar()
            fondos.cargar()
            return Resumen(letras + simbolos, hojas, trabajos, escaneos, audios)
        } finally { paso.deleteRecursively() }
    }

    /** Rehace las carpetas que falten y dice con qué número quedó cada una. Una con el mismo nombre en el mismo lugar es la misma. */
    private suspend fun carpetas(datos: JSONObject): Map<Long, Long> {
        val r = HashMap<Long, Long>()
        val faltan = datos.optJSONArray("carpetas")?.objetos().orEmpty().map { carpetaDe(it) }.toMutableList()
        val hay = base.carpetas().lista().toMutableList()
        while (true) {
            // primero las de arriba: cada una necesita saber dónde quedó la que la contiene
            val c = faltan.firstOrNull { it.padre == 0L || it.padre in r } ?: break
            faltan.remove(c)
            val padre = r[c.padre] ?: 0L
            val ya = hay.firstOrNull { it.padre == padre && it.nombre == c.nombre && (it.borrado > 0) == (c.borrado > 0) }
            r[c.id] = ya?.id ?: c.copy(id = 0, padre = padre, borradoCon = r[c.borradoCon] ?: 0).let { x -> base.carpetas().agregar(x).also { hay += x.copy(id = it) } }
        }
        return r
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
        private val CARPETAS = listOf("tipografias", Tipografias.SIMBOLOS, "fondos", "trabajos", "audios", "plantillas")

        private fun JSONArray.objetos() = (0 until length()).map { getJSONObject(it) }

        private fun Escaneo.aJson() = JSONObject().put("titulo", titulo).put("tipo", tipo).put("original", original).put("corregido", corregido ?: JSONObject.NULL).put("creado", creado).put("modificado", modificado)
        private fun escaneoDe(o: JSONObject) = Escaneo(
            titulo = o.getString("titulo"), tipo = o.getString("tipo"), original = o.getString("original"), corregido = if (o.isNull("corregido")) null else o.getString("corregido"),
            creado = o.getLong("creado"), modificado = o.getLong("modificado")
        )

        private fun Carpeta.aJson() = JSONObject().put("id", id).put("nombre", nombre).put("padre", padre).put("color", color).put("favorita", favorita).put("orden", orden)
            .put("creada", creada).put("modificada", modificada).put("borrado", borrado).put("borradoCon", borradoCon)
        private fun carpetaDe(o: JSONObject) = Carpeta(
            o.getLong("id"), o.getString("nombre"), o.getLong("padre"), o.optString("color"), o.optBoolean("favorita"), o.optLong("orden"),
            o.getLong("creada"), o.getLong("modificada"), o.optLong("borrado"), o.optLong("borradoCon")
        )

        private fun Audio.aJson() = JSONObject().put("nombre", nombre).put("archivo", archivo).put("duracion", duracion).put("creado", creado).put("modificado", modificado).put("trabajoId", trabajoId)
            .put("hoja", hoja).put("favorito", favorito).put("estado", estado).put("idioma", idioma).put("transcripcion", transcripcion).put("texto", texto).put("borrado", borrado)
        private fun audioDe(o: JSONObject) = Audio(
            nombre = o.getString("nombre"), archivo = File(o.getString("archivo")).name, duracion = o.getLong("duracion"), creado = o.getLong("creado"), modificado = o.getLong("modificado"),
            trabajoId = o.optLong("trabajoId"), hoja = o.optString("hoja"), favorito = o.optBoolean("favorito"), estado = o.optString("estado"), idioma = o.optString("idioma", "es"),
            transcripcion = o.optString("transcripcion"), texto = o.optString("texto"), borrado = o.optLong("borrado")
        )

        private fun ColorPropio.aJson() = JSONObject().put("nombre", nombre).put("color", color).put("favorito", favorito).put("creado", creado).put("usado", usado)
        private fun colorDe(o: JSONObject) = ColorPropio(nombre = o.getString("nombre"), color = o.getString("color"), favorito = o.optBoolean("favorito"), creado = o.getLong("creado"), usado = o.optLong("usado"))

        private fun Trabajo.aJson() = JSONObject().put("id", id).put("lugar", lugar).put("favorito", favorito).put("orden", orden).put("abierto", abierto).put("borrado", borrado)
            .put("borradoCon", borradoCon).put("portada", portada).put("titulo", titulo).put("tipo", tipo).put("texto", texto).put("tipografia", tipografia).put("perfil", perfil).put("fondo", fondo).put("tinta", tinta)
            .put("margenes", margenes).put("mate", mate).put("config", config).put("paginas", paginas).put("carpeta", carpeta).put("creado", creado).put("modificado", modificado).put("ediciones", ediciones)

        private fun trabajoDe(o: JSONObject) = Trabajo(
            titulo = o.getString("titulo"), tipo = o.getString("tipo"), texto = o.getString("texto"), tipografia = o.getString("tipografia"), perfil = o.getString("perfil"), fondo = o.getString("fondo"),
            tinta = o.getString("tinta"), margenes = o.getString("margenes"), mate = o.getString("mate"), config = o.getString("config"), paginas = o.getInt("paginas"),
            carpeta = File(o.getString("carpeta")).name, creado = o.getLong("creado"), modificado = o.getLong("modificado"), ediciones = o.getInt("ediciones"),
            lugar = o.optLong("lugar"), favorito = o.optBoolean("favorito"), orden = o.optLong("orden"), abierto = o.optLong("abierto", o.getLong("modificado")),
            borrado = o.optLong("borrado"), borradoCon = o.optLong("borradoCon"), portada = o.optString("portada")
        )
    }
}
