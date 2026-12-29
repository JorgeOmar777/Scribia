package com.typeflow.app.nota

import com.typeflow.app.motor.Motor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.roundToInt

/**
 * Una hoja en un archivo. Los trazos van en binario (la diferencia entre un punto y el siguiente, que cabe en dos o
 * tres bytes) y lo demás en JSON; todo comprimido y con una suma de control para saber si quedó completo.
 */
internal object Archivo {
    private const val MARCA = 0x54464831          // «TFH1»

    fun escribir(h: Hoja): ByteArray {
        val cuerpo = ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(cuerpo, Deflater(4))).use { s ->
            s.texto(encabezado(h).toString())
            val utiles = h.elementos.filterIsInstance<Rasgo>().map { it.util }.distinct()
            s.entero(utiles.size); utiles.forEach { s.texto(it) }
            s.entero(h.elementos.size)
            for (e in h.elementos) if (e is Rasgo) { s.writeByte(1); rasgo(s, e, utiles.indexOf(e.util)) } else { s.writeByte(2); s.texto(aJson(e).toString()) }
        }
        val b = cuerpo.toByteArray()
        val sal = ByteArrayOutputStream(b.size + 16)
        DataOutputStream(sal).use { it.writeInt(MARCA); it.writeInt(b.size); it.writeLong(CRC32().apply { update(b) }.value); it.write(b) }
        return sal.toByteArray()
    }

    /** Lanza una excepción si el archivo no está completo. */
    fun leer(b: ByteArray): Hoja {
        val d = DataInputStream(ByteArrayInputStream(b))
        require(b.size > 16 && d.readInt() == MARCA) { "No es una hoja de TypeFlow." }
        val n = d.readInt()
        val suma = d.readLong()
        require(n == b.size - 16 && CRC32().apply { update(b, 16, n) }.value == suma) { "La hoja está incompleta." }
        DataInputStream(InflaterInputStream(ByteArrayInputStream(b, 16, n)).buffered()).use { s ->
            val h = hoja(JSONObject(s.texto()))
            val utiles = List(s.entero()) { s.texto() }
            return h.copy(elementos = List(s.entero()) { if (s.readByte().toInt() == 1) rasgo(s, utiles) else elemento(JSONObject(s.texto())) })
        }
    }

    // ------------------------------------------------------------ trazos
    private fun rasgo(s: DataOutputStream, r: Rasgo, util: Int) {
        s.writeLong(r.id); s.entero(r.capa); s.entero(util); s.writeFloat(r.grosor); s.writeInt(r.semilla); s.writeFloat(r.desde); s.writeLong(r.grupo); s.entero(r.n)
        var x = 0; var y = 0; var p = 0; var g = 0
        for (i in 0 until r.n) {
            val a = (r.puntos[i * 4] * 16f).roundToInt(); val b = (r.puntos[i * 4 + 1] * 16f).roundToInt(); val c = (r.puntos[i * 4 + 2] * 200f).roundToInt(); val d = (r.puntos[i * 4 + 3] * 100f).roundToInt()
            s.dif(a - x); s.dif(b - y); s.dif(c - p); s.dif(d - g)
            x = a; y = b; p = c; g = d
        }
    }

    private fun rasgo(s: DataInputStream, utiles: List<String>): Rasgo {
        val id = s.readLong(); val capa = s.entero(); val util = utiles[s.entero()]; val grosor = s.readFloat(); val semilla = s.readInt(); val desde = s.readFloat(); val grupo = s.readLong(); val n = s.entero()
        var x = 0; var y = 0; var p = 0; var g = 0
        val f = FloatArray(n * 4)
        for (i in 0 until n) {
            x += s.dif(); y += s.dif(); p += s.dif(); g += s.dif()
            f[i * 4] = x / 16f; f[i * 4 + 1] = y / 16f; f[i * 4 + 2] = p / 200f; f[i * 4 + 3] = g / 100f
        }
        return Rasgo(id, capa, util, grosor, semilla, f, desde, grupo)
    }

    private fun DataOutputStream.entero(v: Int) { var x = v; while (x and 0x7F.inv() != 0) { writeByte(x and 0x7F or 0x80); x = x ushr 7 }; writeByte(x) }
    private fun DataInputStream.entero(): Int { var r = 0; var k = 0; while (true) { val b = readUnsignedByte(); r = r or ((b and 0x7F) shl k); if (b < 0x80) return r; k += 7 } }
    private fun DataOutputStream.dif(v: Int) = entero((v shl 1) xor (v shr 31))
    private fun DataInputStream.dif(): Int = entero().let { (it ushr 1) xor -(it and 1) }
    private fun DataOutputStream.texto(t: String) { val b = t.toByteArray(Charsets.UTF_8); entero(b.size); write(b) }
    private fun DataInputStream.texto(): String = ByteArray(entero()).also { readFully(it) }.toString(Charsets.UTF_8)

    // ------------------------------------------------------------ lo demás
    fun encabezado(h: Hoja): JSONObject = JSONObject().put("id", h.id).put("grano", h.grano).put("papel", aJson(h.papel))
        .put("capas", JSONArray().also { a -> h.capas.forEach { a.put(JSONObject().put("id", it.id).put("n", it.nombre).put("v", it.visible).put("b", it.bloqueada)) } })
        .put("guias", JSONArray().also { a -> h.guias.forEach { a.put(JSONObject().put("v", it.vertical).put("en", it.en.toDouble())) } })

    private fun hoja(o: JSONObject): Hoja {
        val c = o.getJSONArray("capas"); val g = o.getJSONArray("guias")
        return Hoja(
            o.getString("id"), papel(o.getJSONObject("papel")), List(c.length()) { i -> c.getJSONObject(i).let { Capa(it.getInt("id"), it.getString("n"), it.getBoolean("v"), it.getBoolean("b")) } }, emptyList(),
            List(g.length()) { i -> g.getJSONObject(i).let { Guia(it.getBoolean("v"), it.f("en")) } }, o.getInt("grano")
        )
    }

    fun aJson(p: Papel): JSONObject = JSONObject().put("w", p.ancho.toDouble()).put("h", p.alto.toDouble()).put("color", p.color).put("patron", p.patron.name).put("paso", p.paso.toDouble()).put("tinta", p.tinta)
        .put("izq", p.izquierdo.toDouble()).put("der", p.derecho.toDouble()).put("sup", p.superior.toDouble()).put("inf", p.inferior.toDouble()).put("margen", p.margen).put("imagen", p.imagen)

    fun papel(o: JSONObject) = Papel(
        o.f("w"), o.f("h"), o.getInt("color"), runCatching { Patron.valueOf(o.getString("patron")) }.getOrDefault(Patron.Blanco), o.f("paso"), o.getInt("tinta"),
        o.f("izq"), o.f("der"), o.f("sup"), o.f("inf"), o.optBoolean("margen"), o.optString("imagen")
    )

    private fun JSONObject.f(k: String, si: Float = 0f) = optDouble(k, si.toDouble()).toFloat()
    private fun JSONObject.objeto(e: Objeto) = put("id", e.id).put("c", e.capa).put("g", e.grupo).put("x", e.x.toDouble()).put("y", e.y.toDouble()).put("w", e.ancho.toDouble()).put("h", e.alto.toDouble()).put("r", e.giro.toDouble())

    fun aJson(e: Elemento): JSONObject = when (e) {
        is Figura -> JSONObject().put("t", "figura").objeto(e).put("clase", e.clase.name).put("color", e.color).put("grosor", e.grosor.toDouble()).put("relleno", e.relleno).put("linea", e.lineado.name)
        is Linea -> JSONObject().put("t", "linea").put("id", e.id).put("c", e.capa).put("g", e.grupo).put("x0", e.x0.toDouble()).put("y0", e.y0.toDouble()).put("x1", e.x1.toDouble()).put("y1", e.y1.toDouble())
            .put("color", e.color).put("grosor", e.grosor.toDouble()).put("linea", e.lineado.name).put("pa", e.puntaInicio).put("pb", e.puntaFin).put("forma", e.forma.name).put("de", e.desde).put("a", e.hasta)
        is Foto -> JSONObject().put("t", "foto").objeto(e).put("archivo", e.archivo)
        is MarcaDeAudio -> JSONObject().put("t", "audio").objeto(e).put("audio", e.audio).put("nombre", e.nombre)
        is Letrero -> JSONObject().put("t", "texto").objeto(e).put("texto", e.texto).put("tam", e.tamano.toDouble()).put("color", e.color).put("fuente", e.fuente).put("b", e.negrita).put("i", e.cursiva)
            .put("al", e.alineado.name).put("fondo", e.fondo).put("util", e.util).put("calculo", e.calculo).put("renglon", e.renglon.toDouble()).put("rasgos", JSONArray().also { a -> e.rasgos.forEach { a.put(aJson(it)) } })
        is Rasgo -> JSONObject().put("t", "rasgo").put("id", e.id).put("c", e.capa).put("g", e.grupo).put("util", e.util).put("grosor", e.grosor.toDouble()).put("sem", e.semilla).put("desde", e.desde.toDouble())
            .put("p", JSONArray().also { a -> for (i in 0 until e.n) { a.put((e.puntos[i * 4] * 16f).roundToInt()); a.put((e.puntos[i * 4 + 1] * 16f).roundToInt()); a.put((e.puntos[i * 4 + 2] * 200f).roundToInt()); a.put((e.puntos[i * 4 + 3] * 100f).roundToInt()) } })
    }

    fun elemento(o: JSONObject): Elemento {
        val id = o.getLong("id"); val c = o.getInt("c"); val g = o.optLong("g")
        val x = o.f("x"); val y = o.f("y"); val w = o.f("w"); val h = o.f("h"); val r = o.f("r")
        return when (o.getString("t")) {
            "figura" -> Figura(id, c, valor(o, "clase", Clase.Rectangulo), x, y, w, h, r, o.getInt("color"), o.f("grosor", 5f), o.optInt("relleno"), valor(o, "linea", Lineado.Continua), g)
            "linea" -> Linea(id, c, o.f("x0"), o.f("y0"), o.f("x1"), o.f("y1"), o.getInt("color"), o.f("grosor", 5f), valor(o, "linea", Lineado.Continua), o.optBoolean("pa"), o.optBoolean("pb"), valor(o, "forma", Linea.Forma.Recta), o.optLong("de"), o.optLong("a"), g)
            "foto" -> Foto(id, c, File(o.getString("archivo")).name, x, y, w, h, r, g)
            "audio" -> MarcaDeAudio(id, c, o.getLong("audio"), o.optString("nombre"), x, y, g)
            "texto" -> Letrero(
                id, c, o.getString("texto"), x, y, w, h, r, o.f("tam", 42f), o.getInt("color"), o.optString("fuente", "sans"), o.optBoolean("b"), o.optBoolean("i"), valor(o, "al", Alineado.Izquierda), o.optInt("fondo"),
                o.optString("util"), o.optBoolean("calculo"), o.optJSONArray("rasgos")?.let { a -> List(a.length()) { i -> elemento(a.getJSONObject(i)) as Rasgo } }.orEmpty(), o.f("renglon"), g
            )
            else -> Rasgo(id, c, o.getString("util"), o.f("grosor", 1f), o.getInt("sem"), puntos(o.getJSONArray("p")), o.f("desde"), g)
        }
    }

    /** Puntos como los entrega el motor, en enteros. */
    fun puntos(p: JSONArray) = FloatArray(p.length()) { i -> p.getInt(i) / when (i % 4) { 0, 1 -> 16f; 2 -> 200f; else -> 100f } }

    private inline fun <reified T : Enum<T>> valor(o: JSONObject, k: String, si: T): T = enumValues<T>().firstOrNull { it.name == o.optString(k) } ?: si
}

/**
 * La carpeta de una nota: un archivo por hoja, las imágenes y un índice.
 *
 * Guardar nunca pisa lo que ya estaba bien. Una hoja que cambió se escribe completa en un archivo nuevo; cuando ya
 * está en el disco se cambia el índice, de un solo golpe, para que apunte a ella. Si el teléfono se apaga a la mitad,
 * el índice sigue apuntando a la versión anterior. De cada hoja se conserva además la versión previa.
 */
internal class CarpetaNota(val raiz: File) {
    private val hojas = File(raiz, "hojas")
    val imagenes = File(raiz, "imagenes")
    private val indice = File(raiz, INDICE)
    private val versiones = HashMap<String, Int>()
    private var guardadas: Map<String, Hoja> = emptyMap()
    private var ordenGuardado: List<String> = emptyList()

    val existe get() = indice.isFile
    /** Hojas que se dañaron y se recuperaron de su versión anterior, o que no se pudieron leer. */
    var danadas = 0
        private set

    fun leer(): Nota {
        val o = JSONObject(indice.readText())
        val a = o.getJSONArray("hojas")
        val l = List(a.length()) { i ->
            val id = a.getJSONObject(i).getString("id"); val v = a.getJSONObject(i).getInt("v")
            versiones[id] = v
            val h = leerHoja(File(hojas, "$id-$v.tfh"))
            h ?: run {
                danadas++
                // la versión más nueva que sí esté completa; si no hay ninguna, una hoja en blanco para no perder las demás
                hojas.listFiles { f -> f.name.startsWith("$id-") && f.extension == "tfh" }.orEmpty().sortedByDescending { it.nameWithoutExtension.substringAfterLast('-').toIntOrNull() ?: 0 }.firstNotNullOfOrNull { leerHoja(it) } ?: Hoja(id)
            }
        }
        guardadas = if (danadas == 0) l.associateBy { it.id } else emptyMap()
        ordenGuardado = if (danadas == 0) l.map { it.id } else emptyList()
        return Nota(l.ifEmpty { listOf(Hoja(nuevoId())) })
    }

    private fun leerHoja(f: File): Hoja? = runCatching { Archivo.leer(f.readBytes()) }.getOrNull()

    /** Escribe lo que cambió desde la última vez. Devuelve si hubo algo que guardar. */
    @Synchronized
    fun guardar(n: Nota): Boolean {
        val nuevas = n.hojas.filter { guardadas[it.id] !== it }
        if (nuevas.isEmpty() && ordenGuardado == n.hojas.map { it.id }) return false
        hojas.mkdirs()
        for (h in nuevas) {
            val v = (versiones[h.id] ?: 0) + 1
            escribir(File(hojas, "${h.id}-$v.tfh"), Archivo.escribir(h))
            versiones[h.id] = v
        }
        val o = JSONObject().put("version", 1).put("hojas", JSONArray().also { a -> n.hojas.forEach { a.put(JSONObject().put("id", it.id).put("v", versiones.getValue(it.id))) } })
        val t = File(raiz, "$INDICE.tmp")
        escribir(t, o.toString().toByteArray(Charsets.UTF_8))
        check(t.renameTo(indice)) { "No se pudo guardar la nota." }
        guardadas = n.hojas.associateBy { it.id }
        ordenGuardado = n.hojas.map { it.id }
        val vivas = n.hojas.associate { it.id to versiones.getValue(it.id) }
        hojas.listFiles().orEmpty().forEach { f ->
            val id = f.nameWithoutExtension.substringBeforeLast('-'); val v = f.nameWithoutExtension.substringAfterLast('-').toIntOrNull() ?: -1
            val viva = vivas[id]
            // una hoja quitada se queda un tiempo en el disco, por si se deshace; se limpia al volver a abrir la nota
            if (viva != null && v < viva - 1) f.delete()
        }
        return true
    }

    private fun escribir(f: File, b: ByteArray) = FileOutputStream(f).use { it.write(b); it.flush(); it.fd.sync() }

    /** Al abrir no hay nada que deshacer: lo que ya no usa ninguna hoja se puede borrar. */
    fun limpiar(n: Nota) {
        val ids = n.hojas.map { it.id }.toSet()
        hojas.listFiles().orEmpty().filter { it.nameWithoutExtension.substringBeforeLast('-') !in ids }.forEach { it.delete() }
        val usadas = n.hojas.flatMap { h -> h.elementos.filterIsInstance<Foto>().map { it.archivo } + h.papel.imagen }.toSet()
        imagenes.listFiles().orEmpty().filter { it.name !in usadas }.forEach { it.delete() }
        raiz.listFiles { f -> f.name.startsWith("mini_") && f.nameWithoutExtension.removePrefix("mini_") !in ids }.orEmpty().forEach { it.delete() }
    }

    fun miniatura(id: String) = File(raiz, "mini_$id.jpg")
    /** Lo que se ve en la biblioteca: el dibujo de la primera hoja. */
    val portada = File(raiz, "miniatura.jpg")

    /** La primera hoja, si su dibujo es más viejo que lo escrito. Pasa cuando la app se cerró de golpe después de guardar. */
    fun portadaAtrasada(): Hoja? {
        if (!existe) return null
        val p = JSONObject(indice.readText()).getJSONArray("hojas").optJSONObject(0) ?: return null
        val f = File(hojas, "${p.getString("id")}-${p.getInt("v")}.tfh")
        return if (portada.isFile && miniatura(p.getString("id")).lastModified() >= f.lastModified()) null else leerHoja(f)
    }

    /** Guarda el dibujo de una hoja, completo o nada. */
    fun ponerMiniatura(id: String, b: android.graphics.Bitmap) {
        val f = miniatura(id); val t = File(f.path + ".tmp")
        t.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        t.renameTo(f)
    }

    companion object {
        const val INDICE = "nota.json"
        fun nuevoId(): String = java.util.UUID.randomUUID().toString().take(8)

        /** Las hojas de algo hecho con el motor (un documento, o una nota de versiones anteriores), con sus mismos trazos y su mismo papel. */
        suspend fun convertir(escena: String, imagenes: File): List<Hoja> = withContext(Dispatchers.IO) {
            val f = File(imagenes.parentFile, "convertida.json")
            Motor.usar { it.callAttr("nota_convertir", escena, imagenes.absolutePath, f.absolutePath) }
            val a = JSONObject(f.readText()).getJSONArray("hojas"); f.delete()
            var i = 1L
            List(a.length()) { k ->
                val h = a.getJSONObject(k); val r = h.getJSONArray("rasgos")
                Hoja(
                    nuevoId(), Papel(ancho = h.getDouble("w").toFloat(), alto = h.getDouble("h").toFloat(), patron = Patron.Blanco, margen = false, imagen = h.getString("imagen")), grano = h.getInt("grano"),
                    elementos = List(r.length()) { j ->
                        val x = r.getJSONObject(j)
                        Rasgo(i++, 1, x.getString("util"), x.getDouble("grosor").toFloat(), x.getInt("sem"), Archivo.puntos(x.getJSONArray("p")), grupo = x.getLong("grupo").let { if (it == 0L) 0L else it + 1_000_000L })
                    }
                )
            }
        }
    }
}
