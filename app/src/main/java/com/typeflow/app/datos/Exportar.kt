package com.typeflow.app.datos

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.typeflow.app.motor.Motor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Guarda documentos en la galería o en Descargas y los prepara para compartir. */
internal class Exportar(private val context: Context, private val trabajos: Trabajos) {
    private val temporales get() = File(context.cacheDir, "exportar").apply { mkdirs() }

    /** Páginas en PNG sin pérdida, pintadas de nuevo desde la escena. */
    private suspend fun png(t: Trabajo, paginas: List<Int>, alta: Boolean): List<File> {
        val escala = if (alta) 1.5 else 1.0
        return paginas.map { p ->
            val f = File(temporales, "${nombreArchivo(t.titulo)}_${(p + 1).toString().padStart(2, '0')}.png")
            Motor.usar { it.callAttr("exportar_png", trabajos.escena(t).absolutePath, p, f.absolutePath, escala) }
            f
        }
    }

    suspend fun guardarPng(t: Trabajo, paginas: List<Int>, alta: Boolean): Int {
        val archivos = png(t, paginas, alta)
        return withContext(Dispatchers.IO) {
            archivos.onEach { f -> aMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, f.name, "image/png", "Pictures/Typeflow") { s -> f.inputStream().use { it.copyTo(s) } }; f.delete() }.size
        }
    }

    suspend fun guardarPdf(t: Trabajo) = withContext(Dispatchers.IO) {
        aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, nombreArchivo(t.titulo) + ".pdf", "application/pdf", "Download/Typeflow") { s ->
            EscritorPdf.escribir(s, trabajos.paginas(t), t.titulo)
        }
    }

    suspend fun guardarZip(t: Trabajo, alta: Boolean) {
        val archivos = png(t, (0 until t.paginas).toList(), alta)
        withContext(Dispatchers.IO) {
            aMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, nombreArchivo(t.titulo) + ".zip", "application/zip", "Download/Typeflow") { s ->
                ZipOutputStream(s).use { zip ->
                    archivos.forEach { f ->
                        zip.putNextEntry(ZipEntry(f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        f.delete()
                    }
                }
            }
        }
    }

    /** Intención lista para lanzar: el documento como PDF o como imágenes. */
    suspend fun compartir(t: Trabajo, comoPdf: Boolean, alta: Boolean): Intent {
        val archivos = if (comoPdf) withContext(Dispatchers.IO) {
            listOf(File(temporales, nombreArchivo(t.titulo) + ".pdf").also { f -> f.outputStream().use { EscritorPdf.escribir(it, trabajos.paginas(t), t.titulo) } })
        } else png(t, (0 until t.paginas).toList(), alta)
        val uris = ArrayList<Uri>(archivos.map { FileProvider.getUriForFile(context, context.packageName + ".archivos", it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = if (comoPdf) "application/pdf" else "image/png"
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(t.titulo, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
        return Intent.createChooser(i, "Compartir «${t.titulo}»")
    }

    private fun aMediaStore(coleccion: Uri, nombre: String, mime: String, carpeta: String, escribir: (OutputStream) -> Unit): Uri {
        val r = context.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nombre)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, carpeta)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(r.insert(coleccion, v)) { "El teléfono no permitió crear el archivo." }
        try {
            checkNotNull(r.openOutputStream(uri)) { "No se pudo abrir el archivo de destino." }.use(escribir)
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            r.delete(uri, null, null)       // no se deja un archivo a medias en la galería
            throw e
        }
        return uri
    }
}

/** «Tarea de física: Leyes» → «Tarea de fisica Leyes»: válido en cualquier sistema de archivos. */
internal fun nombreArchivo(titulo: String): String {
    val sinAcentos = java.text.Normalizer.normalize(titulo, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    return sinAcentos.replace(Regex("[^A-Za-z0-9 _-]"), " ").replace(Regex("\\s+"), " ").trim().take(48).trim().ifEmpty { "Typeflow" }
}
