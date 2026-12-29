package com.typeflow.app.datos

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.typeflow.app.audio.TextoConTiempos
import com.typeflow.app.motor.AvancePorPaginas
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.textos
import com.typeflow.app.nota.CarpetaNota
import com.typeflow.app.nota.Elemento
import com.typeflow.app.nota.Figura
import com.typeflow.app.nota.Foto
import com.typeflow.app.nota.Hoja
import com.typeflow.app.nota.Letrero
import com.typeflow.app.nota.Linea
import com.typeflow.app.nota.MarcaDeAudio
import com.typeflow.app.nota.PX_MM
import com.typeflow.app.nota.Papel
import com.typeflow.app.nota.Patron
import com.typeflow.app.nota.Pintor
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.Svg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/** Cómo debe salir algo al exportarlo. Lo que se elige aquí es exactamente lo que enseña la vista previa. */
internal data class Salida(
    val formato: Formato = Formato.Pdf,
    /** Páginas, desde cero; vacío son todas. */
    val paginas: Set<Int> = emptySet(),
    /** Puntos por pulgada. */
    val puntos: Int = 200,
    /** Compresión de las imágenes JPEG, también las que van dentro del PDF. */
    val calidad: Int = 92,
    /** Nombre de un tamaño de [Papel.TAMANOS]; vacío es el de cada página. */
    val tamano: String = "",
    /** «v», «h», o vacío para dejar el de cada página. */
    val orientacion: String = "",
    /** Orilla blanca alrededor, en milímetros. */
    val margen: Float = 0f,
    val fondo: Fondo = Fondo.Hoja,
    /** Lo que se deja fuera. */
    val sin: Set<Que> = emptySet()
) {
    enum class Formato(val nombre: String, val ext: String, val mime: String) {
        Pdf("PDF", "pdf", "application/pdf"), Png("PNG", "png", "image/png"), Jpg("JPG", "jpg", "image/jpeg"), Svg("SVG", "svg", "image/svg+xml"),
        Word("Word", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"), Texto("Texto", "txt", "text/plain");

        val esImagen get() = this == Png || this == Jpg || this == Svg
    }
    enum class Fondo(val nombre: String) { Hoja("Con su hoja"), Blanco("Blanco"), Transparente("Transparente") }
    enum class Que(val nombre: String) { Escritura("Escritura"), Figuras("Figuras y líneas"), Imagenes("Imágenes"), Textos("Textos"), Audios("Marcas de audio") }
}

/** Lo que se va a exportar, abierto: un documento o una nota. */
internal interface Original {
    val titulo: String
    val cuantas: Int
    /** Qué clases de cosas tiene, para no ofrecer quitar lo que no hay. */
    val tiene: Set<Salida.Que>
    /** Ancho y alto a 200 puntos por pulgada. */
    suspend fun tamano(p: Int): Pair<Float, Float>
    suspend fun pintar(p: Int, k: Float, s: Salida): Bitmap
    suspend fun palabras(p: Int): List<PalabraEnPagina>
    suspend fun texto(p: Int): String
    suspend fun svg(p: Int, s: Salida, ancho: Float, alto: Float, k: Float, x: Float, y: Float): String
}

/** Guarda documentos y notas en la galería o en Descargas, y los prepara para compartir. Todo se pinta de nuevo desde lo que se escribió. */
internal class Exportar(private val context: Context, private val trabajos: Trabajos, private val tintaLista: suspend () -> Unit, private val tinta: (String) -> com.typeflow.app.Tinta, private val pintor: (File) -> Pintor) {
    private val temporales get() = File(context.cacheDir, "exportar").apply { mkdirs() }

    suspend fun abrir(t: Trabajo): Original = withContext(Dispatchers.IO) {
        val c = CarpetaNota(trabajos.carpeta(t))
        if (c.existe) { tintaLista(); DeNota(t.titulo, c.leer().hojas, pintor(c.imagenes), c.imagenes) } else DeDocumento(t)
    }

    private inner class DeNota(override val titulo: String, val hojas: List<Hoja>, val pintor: Pintor, val imagenes: File) : Original {
        override val cuantas get() = hojas.size
        override val tiene = hojas.flatMap { h -> h.elementos.map { que(it) } }.toSet()
        override suspend fun tamano(p: Int) = hojas[p].papel.let { it.ancho to it.alto }
        override suspend fun pintar(p: Int, k: Float, s: Salida): Bitmap = withContext(Dispatchers.Default) {
            val h = hojas[p].let { h -> if (s.fondo == Salida.Fondo.Blanco) h.copy(papel = h.papel.copy(color = Color.WHITE, patron = Patron.Blanco, margen = false, imagen = "")) else h }
            Bitmap.createBitmap((h.papel.ancho * k).roundToInt().coerceAtLeast(1), (h.papel.alto * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                .also { b -> pintor.pintar(b, h, k, papel = s.fondo != Salida.Fondo.Transparente, omitir = h.elementos.filter { que(it) in s.sin }.map { it.id }.toSet()) }
        }
        override suspend fun palabras(p: Int): List<PalabraEnPagina> {
            val h = hojas[p]; val l = ArrayList<PalabraEnPagina>()
            for (e in h.enOrden()) if (e is Letrero && e.texto.isNotBlank()) {
                val c = if (e.manuscrito) null else pintor.composicion(e)
                val n = c?.lineCount ?: e.texto.count { it == '\n' } + 1
                for (i in 0 until n) {
                    val t = (if (c != null) e.texto.substring(c.getLineStart(i), c.getLineEnd(i)) else e.texto.split('\n')[i]).trim()
                    if (t.isEmpty()) continue
                    val y0 = if (c != null) c.getLineTop(i).toFloat() else e.alto * i / n; val y1 = if (c != null) c.getLineBottom(i).toFloat() else e.alto * (i + 1) / n
                    val x0 = c?.getLineLeft(i) ?: 0f; val x1 = c?.getLineRight(i) ?: e.ancho
                    l += PalabraEnPagina(t, (e.x + x0) / h.papel.ancho, (e.y + y0) / h.papel.alto, (e.x + x1) / h.papel.ancho, (e.y + y1) / h.papel.alto)
                }
            }
            return l
        }
        override suspend fun texto(p: Int) = hojas[p].elementos.filterIsInstance<Letrero>().sortedWith(compareBy({ (it.y / 60).toInt() }, { it.x })).joinToString("\n\n") { it.texto.trim() }
        override suspend fun svg(p: Int, s: Salida, ancho: Float, alto: Float, k: Float, x: Float, y: Float) = withContext(Dispatchers.Default) { Svg(pintor, imagenes, tinta).hoja(hojas[p], s.fondo == Salida.Fondo.Hoja, s.fondo != Salida.Fondo.Transparente, { que(it) in s.sin }, ancho, alto, k, x, y) }
    }

    private inner class DeDocumento(val t: Trabajo) : Original {
        private val escena = trabajos.escena(t).absolutePath
        private val datos = HashMap<Int, JSONObject>()
        private suspend fun datos(p: Int) = datos.getOrPut(p) { Motor.json("pagina_datos", escena, p) }
        override val titulo get() = t.titulo
        override val cuantas get() = t.paginas
        override val tiene get() = setOf(Salida.Que.Escritura)
        override suspend fun tamano(p: Int) = datos(p).let { it.getDouble("ancho").toFloat() to it.getDouble("alto").toFloat() }
        override suspend fun pintar(p: Int, k: Float, s: Salida): Bitmap {
            val b = ByteBuffer.wrap(Motor.bytes("pagina_pixeles", escena, p, k, s.fondo == Salida.Fondo.Hoja)).order(ByteOrder.LITTLE_ENDIAN)
            val m = Bitmap.createBitmap(b.int, b.int, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(b) }
            if (s.fondo != Salida.Fondo.Blanco) return m
            return Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).also { x -> Canvas(x).apply { drawColor(Color.WHITE); drawBitmap(m, 0f, 0f, null) }; m.recycle() }
        }
        override suspend fun palabras(p: Int): List<PalabraEnPagina> {
            val o = datos(p); val a = o.getJSONArray("palabras"); val w = o.getDouble("ancho").toFloat(); val h = o.getDouble("alto").toFloat()
            return List(a.length()) { i -> a.getJSONArray(i).let { PalabraEnPagina(it.getString(0), it.getDouble(1).toFloat() / w, it.getDouble(2).toFloat() / h, it.getDouble(3).toFloat() / w, it.getDouble(4).toFloat() / h) } }
        }
        override suspend fun texto(p: Int): String = datos(p).getString("texto")
        private var hojas: Pair<List<Hoja>, File>? = null
        override suspend fun svg(p: Int, s: Salida, ancho: Float, alto: Float, k: Float, x: Float, y: Float): String {
            tintaLista()
            val (l, im) = hojas ?: withContext(Dispatchers.IO) {
                val c = File(temporales, "svg_${t.id}").apply { deleteRecursively(); mkdirs() }
                CarpetaNota.convertir(escena, File(c, "imagenes")) to File(c, "imagenes")
            }.also { hojas = it }
            return withContext(Dispatchers.Default) { Svg(pintor(im), im, tinta).hoja(l[p], s.fondo == Salida.Fondo.Hoja, s.fondo != Salida.Fondo.Transparente, { false }, ancho, alto, k, x, y) }
        }
    }

    // ------------------------------------------------------------ una página terminada
    /** Dónde queda la página original dentro de la que sale: su tamaño en píxeles a [ppp], la escala y la esquina. */
    private class Lugar(val ancho: Int, val alto: Int, val k: Float, val x: Float, val y: Float)

    private suspend fun lugar(o: Original, p: Int, s: Salida, ppp: Float): Lugar {
        val (w, h) = o.tamano(p); val f = ppp / 200f; val m = s.margen * PX_MM
        var (a, b) = Papel.TAMANOS.firstOrNull { it.first == s.tamano }?.let { it.second * PX_MM to it.third * PX_MM } ?: (w to h)
        val apaisada = when (s.orientacion) { "h" -> true; "v" -> false; else -> w > h }
        if (apaisada != a > b && a != b) { val t = a; a = b; b = t }
        val k = min((a - 2 * m) / w, (b - 2 * m) / h).coerceAtLeast(0.02f)
        return Lugar((a * f).roundToInt(), (b * f).roundToInt(), k * f, (a - w * k) / 2 * f, (b - h * k) / 2 * f)
    }

    /** La página como va a quedar. Sirve igual para la vista previa, con pocos puntos, y para el archivo final. */
    suspend fun pagina(o: Original, p: Int, s: Salida, ppp: Float = s.puntos.toFloat()): Bitmap {
        val l = lugar(o, p, s, ppp)
        val b = o.pintar(p, l.k, s)
        if (b.width == l.ancho && b.height == l.alto) return b
        return withContext(Dispatchers.Default) {
            Bitmap.createBitmap(l.ancho, l.alto, Bitmap.Config.ARGB_8888).also { x ->
                Canvas(x).apply { if (s.fondo != Salida.Fondo.Transparente) drawColor(Color.WHITE); drawBitmap(b, null, RectF(l.x, l.y, l.x + b.width, l.y + b.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
                b.recycle()
            }
        }
    }

    private fun paginas(o: Original, s: Salida) = if (s.paginas.isEmpty()) (0 until o.cuantas).toList() else s.paginas.filter { it < o.cuantas }.sorted()

    /** Escribe en [destino] un archivo de una sola pieza (PDF, Word o texto), o la página [p] si es una imagen. */
    private suspend fun escribir(o: Original, s: Salida, destino: OutputStream, p: Int = -1, avance: (Int, Int) -> Unit = { _, _ -> }) {
        val l = paginas(o, s)
        when (s.formato) {
            Salida.Formato.Pdf -> withContext(Dispatchers.IO) {
                val fondo = if (s.fondo == Salida.Fondo.Transparente) s.copy(fondo = Salida.Fondo.Blanco) else s         // el papel de un PDF ya es blanco
                EscritorPdf.escribir(destino, l.size, o.titulo) { i ->
                    runBlocking {
                        avance(i, l.size)
                        val b = pagina(o, l[i], fondo); val d = lugar(o, l[i], s, 72f)
                        val (w, h) = o.tamano(l[i])
                        val palabras = if (Salida.Que.Textos in s.sin) emptyList() else o.palabras(l[i]).map { t -> PalabraEnPagina(t.texto, (d.x + t.x0 * w * d.k) / d.ancho, (d.y + t.y0 * h * d.k) / d.alto, (d.x + t.x1 * w * d.k) / d.ancho, (d.y + t.y1 * h * d.k) / d.alto) }
                        val jpg = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, s.calidad, it) }.toByteArray()
                        val e = 72f / s.puntos
                        PaginaPdf(jpg, b.width * e, b.height * e, palabras).also { b.recycle() }
                    }
                }
            }
            Salida.Formato.Png, Salida.Formato.Jpg -> {
                val b = pagina(o, p, if (s.formato == Salida.Formato.Jpg && s.fondo == Salida.Fondo.Transparente) s.copy(fondo = Salida.Fondo.Blanco) else s)
                withContext(Dispatchers.IO) { b.compress(if (s.formato == Salida.Formato.Png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, s.calidad, destino); b.recycle() }
            }
            Salida.Formato.Svg -> { val d = lugar(o, p, s, 200f); val t = o.svg(p, s, d.ancho / PX_MM, d.alto / PX_MM, d.k, d.x, d.y); withContext(Dispatchers.IO) { destino.write(t.toByteArray()) } }
            Salida.Formato.Word -> { val t = l.map { o.texto(it) }; val d = lugar(o, l.first(), s, 200f); withContext(Dispatchers.IO) { EscritorWord.escribir(destino, t, o.titulo, d.ancho / PX_MM, d.alto / PX_MM, if (s.margen > 0) s.margen else 20f) } }
            Salida.Formato.Texto -> { val t = l.map { o.texto(it).trim() }.filter { it.isNotEmpty() }.joinToString("\n\n\n"); withContext(Dispatchers.IO) { destino.write(t.toByteArray()) } }
        }
    }

    /** Guarda en el teléfono y dice en dónde quedó. Varias imágenes van sueltas a la galería, o juntas en un ZIP. */
    suspend fun guardar(o: Original, s: Salida, zip: Boolean = false, avance: (Int, Int) -> Unit = { _, _ -> }): String {
        val nombre = nombreArchivo(o.titulo); val l = paginas(o, s)
        if (!s.formato.esImagen) { aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "$nombre.${s.formato.ext}", s.formato.mime, "Download/Typeflow") { escribir(o, s, it, avance = avance) }; return "${s.formato.nombre} guardado en Descargas/Typeflow" }
        fun archivo(p: Int) = "$nombre${if (o.cuantas > 1) "_" + (p + 1).toString().padStart(2, '0') else ""}.${s.formato.ext}"
        if (zip || (s.formato == Salida.Formato.Svg && l.size > 1)) {
            aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "$nombre.zip", "application/zip", "Download/Typeflow") { d ->
                val z = ZipOutputStream(d)
                l.forEachIndexed { i, p -> avance(i, l.size); z.putNextEntry(ZipEntry(archivo(p))); escribir(o, s, SinCerrar(z), p); z.closeEntry() }
                z.finish()
            }
            return "ZIP guardado en Descargas/Typeflow"
        }
        val aGaleria = s.formato != Salida.Formato.Svg
        l.forEachIndexed { i, p -> avance(i, l.size); aMediaStore(if (aGaleria) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI, archivo(p), s.formato.mime, if (aGaleria) "Pictures/Typeflow" else "Download/Typeflow") { escribir(o, s, it, p) } }
        return if (!aGaleria) "SVG guardado en Descargas/Typeflow" else if (l.size == 1) "Imagen guardada en Imágenes/Typeflow" else "${l.size} imágenes guardadas en Imágenes/Typeflow"
    }

    /** Lo mismo, listo para mandarlo a otra app. */
    suspend fun compartir(o: Original, s: Salida, avance: (Int, Int) -> Unit = { _, _ -> }): Intent {
        val nombre = nombreArchivo(o.titulo); val l = paginas(o, s)
        withContext(Dispatchers.IO) { temporales.listFiles()?.filter { it.isFile }?.forEach { it.delete() } }
        val archivos = if (!s.formato.esImagen) listOf(File(temporales, "$nombre.${s.formato.ext}").also { f -> f.outputStream().buffered().use { escribir(o, s, it, avance = avance) } })
        else l.mapIndexed { i, p -> avance(i, l.size); File(temporales, "$nombre${if (o.cuantas > 1) "_${p + 1}" else ""}.${s.formato.ext}").also { f -> f.outputStream().buffered().use { escribir(o, s, it, p) } } }
        return enviar(o.titulo, archivos.map { FileProvider.getUriForFile(context, context.packageName + ".archivos", it) }, s.formato.mime)
    }

    private fun enviar(titulo: String, uris: List<Uri>, mime: String): Intent {
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        i.type = mime
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(titulo, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        return Intent.createChooser(i, "Compartir «$titulo»")
    }

    // ------------------------------------------------------------ una tipografía, como archivo de fuente
    /** [prestados]: signos que la persona no ha escrito y salieron de la letra de «Completar con». [enlazada]: cursiva cuyas letras se tocan. */
    class Fuente(val archivo: File, val nombre: String, val signos: Int, val formas: Int, val prestados: List<String>, val enlazada: Boolean)

    /** Hace el archivo .ttf en el lugar de lo que se comparte. Si se cancela a la mitad, el motor deja de trabajar en el siguiente signo. */
    suspend fun crearFuente(tipografia: String, nombre: String, avance: (Int, Int) -> Unit): Fuente {
        withContext(Dispatchers.IO) { temporales.listFiles()?.filter { it.isFile }?.forEach { it.delete() } }
        val f = File(temporales, "${nombreArchivo(nombre)}.ttf")
        val tarea = currentCoroutineContext()[Job]
        val r = Motor.json("exportar_fuente", tipografia, nombre, f.absolutePath, AvancePorPaginas { i, de -> check(tarea?.isActive != false) { "Se canceló." }; avance(i, de) })
        return Fuente(f, nombre, r.getInt("signos"), r.getInt("formas"), r.getJSONArray("prestados").textos(), r.getBoolean("enlazada"))
    }

    suspend fun guardarFuente(x: Fuente): String {
        aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, x.archivo.name, "font/ttf", "Download/Typeflow") { s -> withContext(Dispatchers.IO) { x.archivo.inputStream().use { it.copyTo(s) } } }
        return "Fuente guardada en Descargas/Typeflow"
    }
    fun compartirFuente(x: Fuente): Intent = enviar(x.nombre, listOf(FileProvider.getUriForFile(context, context.packageName + ".archivos", x.archivo)), "font/ttf")

    // ------------------------------------------------------------ grabaciones
    suspend fun guardarAudio(a: Audio, f: File) = aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${nombreArchivo(a.nombre)}.${f.extension}", mimeDe(f), "Download/Typeflow") { s -> withContext(Dispatchers.IO) { f.inputStream().use { it.copyTo(s) } } }
    /** Se comparte el archivo mismo, sin hacer una copia. */
    fun compartirAudio(a: Audio, f: File): Intent = enviar(a.nombre, listOf(FileProvider.getUriForFile(context, context.packageName + ".archivos", f, "${nombreArchivo(a.nombre)}.${f.extension}")), mimeDe(f))
    private fun mimeDe(f: File) = if (f.extension == "aac") "audio/aac" else "audio/mp4"

    suspend fun guardarTexto(nombre: String, ext: String, texto: String) = aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${nombreArchivo(nombre)}.$ext", if (ext == "txt") "text/plain" else "application/x-subrip", "Download/Typeflow") { s -> withContext(Dispatchers.IO) { s.write(texto.toByteArray()) } }

    suspend fun guardarAudioYTexto(a: Audio, f: File, t: TextoConTiempos) {
        val n = nombreArchivo(a.nombre)
        aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "$n.zip", "application/zip", "Download/Typeflow") { s ->
            withContext(Dispatchers.IO) {
                val z = ZipOutputStream(s)
                z.setLevel(1)
                z.putNextEntry(ZipEntry("$n.${f.extension}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                z.putNextEntry(ZipEntry("$n.txt")); z.write(t.texto.toByteArray()); z.closeEntry()
                t.srt(a.duracion).let { if (it.isNotEmpty()) { z.putNextEntry(ZipEntry("$n.srt")); z.write(it.toByteArray()); z.closeEntry() } }
                z.finish()
            }
        }
    }

    private suspend fun aMediaStore(coleccion: Uri, nombre: String, mime: String, carpeta: String, escribir: suspend (OutputStream) -> Unit): Uri {
        val r = context.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nombre)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, carpeta)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(withContext(Dispatchers.IO) { r.insert(coleccion, v) }) { "El teléfono no permitió crear el archivo." }
        try {
            checkNotNull(r.openOutputStream(uri)) { "No se pudo abrir el archivo de destino." }.buffered(1 shl 16).use { escribir(it) }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            r.delete(uri, null, null)       // no se deja un archivo a medias en la galería
            throw e
        }
        return uri
    }

    /** Quien escribe una página dentro de un ZIP no debe cerrar el ZIP entero. */
    private class SinCerrar(private val s: OutputStream) : OutputStream() {
        override fun write(b: Int) = s.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = s.write(b, off, len)
        override fun flush() = s.flush()
    }

    companion object {
        fun que(e: Elemento) = when (e) { is Rasgo -> Salida.Que.Escritura; is Figura, is Linea -> Salida.Que.Figuras; is Foto -> Salida.Que.Imagenes; is Letrero -> Salida.Que.Textos; is MarcaDeAudio -> Salida.Que.Audios }
    }
}

/** «Tarea de física: Leyes» → «Tarea de fisica Leyes»: válido en cualquier sistema de archivos. */
internal fun nombreArchivo(titulo: String): String {
    val sinAcentos = java.text.Normalizer.normalize(titulo, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    return sinAcentos.replace(Regex("[^A-Za-z0-9 _-]"), " ").replace(Regex("\\s+"), " ").trim().take(48).trim().ifEmpty { "Typeflow" }
}
