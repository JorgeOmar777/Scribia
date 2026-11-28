package com.scribia.app

import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

/**
 * Debug-only trace of one OCR scan, saved as a ZIP so the stage that loses a line can be seen:
 *
 *  - `original.jpg`: the photo as the scanner received it (downscaled).
 *  - `regiones.jpg`: detected regions in green with their reading order, regions split from a
 *    merged box in orange, and candidates discarded by the detector in red with the reason.
 *  - `mapa_probabilidad.png`: the detector's raw text-probability map (bright = text).
 *  - `recortes/NN.jpg`: the exact crop sent to the recognizer for each line.
 *  - `reporte.txt`: coordinates, raw text and confidence per line, raw text and final text.
 *
 * It only runs in debuggable builds (the test APK), never uploads anything and writes to the
 * Downloads/ScribiaOCR folder of the phone.
 */
internal class ScribiaOcrDiagnostics(private val context: Context) {
    companion object {
        private const val TAG = "ScribiaOcrDiagnostics"
        private const val MAX_PHOTO_SIDE = 2200

        fun isEnabled(context: Context): Boolean =
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    private class Line(
        val order: Int,
        val box: OCRBox,
        val split: Boolean,
        val raw: String,
        val confidence: Float,
        val retried: Boolean,
    )

    private val files = LinkedHashMap<String, ByteArray>()
    private val lines = ArrayList<Line>()
    private val rejected = ArrayList<RejectedBox>()
    private val notes = ArrayList<String>()
    private var photo: Bitmap? = null
    private var scale = 1f
    private var photoW = 0
    private var photoH = 0

    fun begin(bitmap: Bitmap) {
        photoW = bitmap.width
        photoH = bitmap.height
        scale = MAX_PHOTO_SIDE.toFloat() / max(bitmap.width, bitmap.height)
        if (scale > 1f) scale = 1f
        val copy = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true
            )
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, true)
        }
        photo = copy
        files["original.jpg"] = jpeg(copy, 88)
        notes.add("Foto: ${bitmap.width}x${bitmap.height} px (las imágenes del ZIP están a escala ${"%.2f".format(scale)}).")
    }

    fun probabilityMap(values: FloatArray, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || values.size < width * height) return
        val pixels = IntArray(width * height) { i ->
            val v = (values[i].coerceIn(0f, 1f) * 255f).toInt()
            Color.rgb(v, v, v)
        }
        val bmp = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        files["mapa_probabilidad.png"] = ByteArrayOutputStream().also {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        bmp.recycle()
        notes.add("Mapa del detector: ${width}x$height.")
    }

    fun detection(accepted: List<OCRBox>, discarded: List<RejectedBox>, detectMs: Long) {
        rejected.clear()
        rejected.addAll(discarded)
        notes.add(
            "Detector: ${accepted.size} regiones aceptadas, ${discarded.size} candidatos descartados " +
                "(${discarded.count { it.reason == "puntaje" }} por puntaje bajo, " +
                "${discarded.count { it.reason == "tamaño" }} por tamaño). Tiempo: $detectMs ms."
        )
    }

    fun note(text: String) {
        notes.add(text)
    }

    fun line(order: Int, box: OCRBox, split: Boolean, crop: Bitmap?, raw: String, confidence: Float, retried: Boolean) {
        lines.add(Line(order, box, split, raw, confidence, retried))
        if (crop != null) {
            val shown = if (crop.width > 1800) {
                Bitmap.createScaledBitmap(crop, 1800, max(1, crop.height * 1800 / crop.width), true)
            } else {
                crop
            }
            files["recortes/%02d.jpg".format(order + 1)] = jpeg(shown, 85)
            if (shown !== crop) shown.recycle()
        }
    }

    /** Writes the ZIP. Returns a human-readable location, or null if it could not be saved. */
    fun finish(rawText: String, finalText: String): String? {
        return try {
            drawRegions()
            files["reporte.txt"] = buildReport(rawText, finalText).toByteArray(Charsets.UTF_8)
            save(zip())
        } catch (failure: Throwable) {
            Log.w(TAG, "No se pudo guardar el diagnóstico OCR.", failure)
            null
        } finally {
            photo?.recycle()
            photo = null
        }
    }

    private fun drawRegions() {
        val source = photo ?: return
        val base = if (source.isMutable) source else source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(base)
        val stroke = max(2f, base.width / 700f)
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = max(18f, base.width / 55f); style = Paint.Style.FILL
        }

        fun path(box: List<android.graphics.PointF>) = Path().apply {
            moveTo(box[0].x * scale, box[0].y * scale)
            for (i in 1 until box.size) lineTo(box[i].x * scale, box[i].y * scale)
            close()
        }

        for (r in rejected) {
            outline.color = Color.argb(200, 230, 40, 40)
            outline.strokeWidth = max(1f, stroke / 2f)
            canvas.drawPath(path(r.points), outline)
            text.color = Color.argb(220, 230, 40, 40)
            text.textSize = max(14f, base.width / 90f)
            canvas.drawText(
                if (r.reason == "puntaje") "p%.2f".format(r.score) else "t",
                r.points[0].x * scale, r.points[0].y * scale, text
            )
        }
        outline.strokeWidth = stroke
        text.textSize = max(18f, base.width / 55f)
        for (line in lines) {
            val color = if (line.split) Color.rgb(255, 140, 0) else Color.rgb(20, 170, 60)
            outline.color = if (line.raw.isBlank()) Color.MAGENTA else color
            canvas.drawPath(path(line.box.points), outline)
            text.color = outline.color
            canvas.drawText("${line.order + 1}", line.box.points[0].x * scale, line.box.points[0].y * scale - 4f, text)
        }
        files["regiones.jpg"] = jpeg(base, 88)
    }

    private fun buildReport(rawText: String, finalText: String): String {
        val sb = StringBuilder()
        sb.appendLine("Scribia — diagnóstico OCR (${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())})")
        sb.appendLine("Foto original: ${photoW}x$photoH px")
        sb.appendLine()
        notes.forEach { sb.appendLine(it) }
        sb.appendLine()
        sb.appendLine("Leyenda de regiones.jpg: verde = región detectada; naranja = región separada de una caja que")
        sb.appendLine("abarcaba varios renglones; magenta = región sin texto reconocido; rojo = candidato descartado")
        sb.appendLine("(pX.XX = puntaje del detector por debajo del umbral, t = demasiado pequeño).")
        sb.appendLine()
        sb.appendLine("=== Renglones en orden de lectura (coordenadas en la foto original) ===")
        for (line in lines) {
            val p = line.box.points
            sb.appendLine(
                "%02d%s conf=%.2f%s  [(%d,%d) (%d,%d) (%d,%d) (%d,%d)]".format(
                    line.order + 1, if (line.split) " (separada)" else "", line.confidence,
                    if (line.retried) " (reintento con margen)" else "",
                    p[0].x.toInt(), p[0].y.toInt(), p[1].x.toInt(), p[1].y.toInt(),
                    p[2].x.toInt(), p[2].y.toInt(), p[3].x.toInt(), p[3].y.toInt()
                )
            )
            sb.appendLine("    crudo: ${line.raw.ifBlank { "<vacío>" }}")
        }
        sb.appendLine()
        sb.appendLine("=== Candidatos descartados por el detector ===")
        if (rejected.isEmpty()) sb.appendLine("(ninguno)")
        for (r in rejected) {
            val xs = r.points.map { it.x }
            val ys = r.points.map { it.y }
            sb.appendLine(
                "%s puntaje=%.2f  x=%d..%d y=%d..%d".format(
                    r.reason, r.score, xs.min().toInt(), xs.max().toInt(), ys.min().toInt(), ys.max().toInt()
                )
            )
        }
        sb.appendLine()
        sb.appendLine("=== Texto bruto (antes del corrector) ===")
        sb.appendLine(rawText)
        sb.appendLine()
        sb.appendLine("=== Texto final (después del corrector) ===")
        sb.appendLine(finalText)
        sb.appendLine()
        val rawLines = rawText.lines().count { it.isNotBlank() }
        val finalLines = finalText.lines().count { it.isNotBlank() }
        sb.appendLine("Renglones: ${lines.size} regiones leídas, $rawLines con texto bruto, $finalLines tras corregir.")
        return sb.toString()
    }

    private fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    private fun zip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun save(data: ByteArray): String? {
        val name = "scribia_ocr_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".zip"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ScribiaOCR")
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            resolver.openOutputStream(uri)?.use { it.write(data) }
            return "Descargas/ScribiaOCR/$name"
        }
        // Fallback: app-specific storage (no permission needed).
        val dir = File(context.getExternalFilesDir(null), "ocr-debug").apply { mkdirs() }
        File(dir, name).writeBytes(data)
        return "Android/data/${context.packageName}/files/ocr-debug/$name"
    }
}
