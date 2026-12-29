package com.typeflow.app.foto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.typeflow.app.TYPEFLOW_MAX_PHOTO_SIDE
import com.typeflow.app.cropPixels
import com.typeflow.app.photoSampleSize
import com.typeflow.app.photoTargetSize
import java.io.File
import java.io.InputStream

/** Abrir, enderezar y recortar fotografías sin llenar la memoria del teléfono. */
internal object Fotos {
    fun abrir(archivo: File, lado: Int = TYPEFLOW_MAX_PHOTO_SIDE): Bitmap = decodificar(lado) { archivo.inputStream() }

    fun abrir(context: Context, uri: Uri, lado: Int = TYPEFLOW_MAX_PHOTO_SIDE): Bitmap =
        decodificar(lado) { requireNotNull(context.contentResolver.openInputStream(uri)) { "No se pudo abrir esa imagen." } }

    /**
     * Decodifica a un tamaño manejable y aplica la orientación EXIF. Una foto de 50 a 200 megapíxeles
     * abierta completa cerraba la app.
     */
    private fun decodificar(lado: Int, abrir: () -> InputStream): Bitmap {
        val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        abrir().use { BitmapFactory.decodeStream(it, null, medidas) }
        require(medidas.outWidth > 0 && medidas.outHeight > 0) { "Ese archivo no contiene una imagen válida." }
        val opciones = BitmapFactory.Options().apply {
            inSampleSize = photoSampleSize(medidas.outWidth, medidas.outHeight, lado)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val b = requireNotNull(abrir().use { BitmapFactory.decodeStream(it, null, opciones) }) { "No se pudo leer la fotografía." }
        val orientacion = runCatching { abrir().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val derecha = enderezar(b, orientacion)
        val (w, h) = photoTargetSize(derecha.width, derecha.height, lado)
        if (w == derecha.width && h == derecha.height) return derecha
        return Bitmap.createScaledBitmap(derecha, w, h, true).also { if (it !== derecha) derecha.recycle() }
    }

    private fun enderezar(b: Bitmap, orientacion: Int): Bitmap {
        val m = Matrix()
        when (orientacion) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
        }
        if (m.isIdentity) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).also { if (it !== b) b.recycle() }
    }

    fun girar(b: Bitmap): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { setRotate(90f) }, true)

    /** La parte marcada con cuatro esquinas, puesta derecha como si se hubiera tomado de frente. */
    fun enderezar(b: Bitmap, c: Cuadro): Bitmap {
        val p = c.p.map { it.x * b.width to it.y * b.height }
        fun lado(i: Int, j: Int) = kotlin.math.hypot(p[i].first - p[j].first, p[i].second - p[j].second)
        val w = maxOf(lado(0, 1), lado(3, 2)).toInt(); val h = maxOf(lado(0, 3), lado(1, 2)).toInt()
        require(w >= 48 && h >= 48) { "El recuadro es demasiado pequeño. Elige un área más amplia." }
        val m = Matrix().apply { setPolyToPoly(floatArrayOf(p[0].first, p[0].second, p[1].first, p[1].second, p[2].first, p[2].second, p[3].first, p[3].second), 0, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4) }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawBitmap(b, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
    }

    /** La misma foto si el marco la abarca completa; si no, una copia recortada. */
    fun recortar(b: Bitmap, marco: Marco, margen: Float = 0.012f): Bitmap {
        val r = cropPixels(b.width, b.height, marco.x0, marco.y0, marco.x1, marco.y1, margen)
        require(r.width >= 48 && r.height >= 48) { "El recuadro es demasiado pequeño. Elige un área más amplia." }
        if (r.isWholeImage(b.width, b.height)) return b
        return Bitmap.createBitmap(b, r.left, r.top, r.width, r.height)
    }
}

/** Mensaje en español para la persona; el detalle técnico completo queda en Logcat. */
internal fun describirFalla(e: Throwable, siNoHay: String): String = if (estaSaturado(e)) "Gemini está saturado en este momento. La foto sigue aquí: espera un minuto y vuelve a pulsar Leer." else when (e) {
    is OutOfMemoryError -> "Se acabó la memoria del teléfono al leer la foto. Cierra otras apps, elige un área más pequeña e inténtalo otra vez."
    is java.net.UnknownHostException, is java.net.ConnectException -> "No hay conexión a internet. Leer la foto es lo único que la necesita; inténtalo cuando tengas señal."
    is java.net.SocketTimeoutException -> "La respuesta tardó demasiado. La foto sigue aquí: revisa tu conexión o espera un minuto y vuelve a pulsar Leer."
    is IllegalArgumentException, is IllegalStateException -> e.message?.takeIf { it.isNotBlank() } ?: siNoHay
    else -> siNoHay
}

/** El servicio contesta así, en inglés, cuando tiene demasiadas peticiones. No es un problema de la foto. */
internal fun estaSaturado(e: Throwable): Boolean =
    e is IllegalStateException && Regex("high demand|overloaded|try again later|unavailable", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())

/** Fallas que suelen pasarse solas en segundos: saturación, o una respuesta que se quedó en el camino. */
internal fun convieneInsistir(e: Throwable): Boolean =
    estaSaturado(e) || (e is java.net.SocketTimeoutException && !e.message.orEmpty().startsWith("failed to connect"))
