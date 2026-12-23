package com.scribia.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ScribiaHtrModels(
    val detector: File,
    val recognizer: File,
    val charset: File
)

/**
 * Downloads one matched detector/recognizer/charset bundle.
 * The short HF revision is pinned to the model-weight commit, not the moving main branch.
 */
internal object HtrModelRepository {
    private const val MODEL_BASE_URL =
        "https://huggingface.co/wycliffeassociates/docscanner-ocr/resolve/6309f00"

    private data class Asset(
        val fileName: String,
        val relativePath: String,
        val sha256Prefix: String,
        val minimumBytes: Long,
        val maximumBytes: Long
    )

    private val assets = listOf(
        Asset(
            fileName = "det_model.onnx",
            relativePath = "detector/det_model.onnx",
            sha256Prefix = "0c5eeee2f49f63ef01626bf3cd149bab5d2e51b820a096abf916ff11771d51e5",
            minimumBytes = 4_700_000L,
            maximumBytes = 5_500_000L
        ),
        Asset(
            fileName = "rec_model.onnx",
            relativePath = "ppocrv6/rec_model.onnx",
            sha256Prefix = "4078550da8485aaef1aac6fcb7078ff829150b3297b4ec0bee004127558ea887",
            minimumBytes = 75_000_000L,
            maximumBytes = 90_000_000L
        ),
        Asset(
            fileName = "charset.json",
            relativePath = "ppocrv6/charset.json",
            sha256Prefix = "46f80089",
            minimumBytes = 120_000L,
            maximumBytes = 150_000L
        )
    )

    suspend fun ensureDownloaded(context: Context, onProgress: (String) -> Unit): ScribiaHtrModels {
        return withContext(Dispatchers.IO) {
            val modelDir = File(context.filesDir, "scribia/htr/docscanner-ppocrv6-latin-6309f00")
            if (!modelDir.exists() && !modelDir.mkdirs()) {
                error("No se pudo crear la carpeta para los modelos de escritura.")
            }

            val ready = assets.associate { asset ->
                asset.fileName to ensureFile(modelDir, asset, onProgress)
            }

            // Keep the old cache until all three replacement files have been downloaded and verified.
            listOf(
                "fpink-ppocrv6-small-kraken-v2",
                "kraken-ppocrv6-medium-01b574f",
                "wycliffe-6309f00"
            ).forEach { oldVersion ->
                File(context.filesDir, "scribia/htr/$oldVersion").deleteRecursively()
            }

            ScribiaHtrModels(
                detector = ready.getValue("det_model.onnx"),
                recognizer = ready.getValue("rec_model.onnx"),
                charset = ready.getValue("charset.json")
            )
        }
    }

    private fun ensureFile(dir: File, asset: Asset, onProgress: (String) -> Unit): File {
        val target = File(dir, asset.fileName)
        if (
            target.isFile &&
            target.length() in asset.minimumBytes..asset.maximumBytes &&
            sha256(target).startsWith(asset.sha256Prefix)
        ) return target

        target.delete()
        val partial = File(dir, asset.fileName + ".part")
        partial.delete()
        val connection = (URL("$MODEL_BASE_URL/${asset.relativePath}?download=true")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 25_000
            readTimeout = 240_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Scribia-Android")
        }

        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException(
                    "No se pudo descargar ${asset.fileName} (HTTP $status). Revisa tu conexión e inténtalo otra vez."
                )
            }

            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastUpdate = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(FileOutputStream(partial)).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count

                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate > 700L) {
                            val receivedMb = downloaded / (1024 * 1024)
                            val totalMb = if (total > 0) {
                                " / ${(total / (1024 * 1024)).coerceAtLeast(1)} MB"
                            } else {
                                " MB"
                            }
                            onProgress("Descargando modelos de escritura: $receivedMb$totalMb")
                            lastUpdate = now
                        }
                    }
                    output.flush()
                }
            }

            if (partial.length() !in asset.minimumBytes..asset.maximumBytes) {
                throw IllegalStateException("El archivo ${asset.fileName} llegó incompleto.")
            }
            if (!sha256(partial).startsWith(asset.sha256Prefix)) {
                throw IllegalStateException("La verificación de ${asset.fileName} no coincide; vuelve a intentarlo.")
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }

            onProgress("Modelos de escritura listos. Preparando el reconocimiento…")
            return target
        } catch (exception: Exception) {
            partial.delete()
            throw exception
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }
}

internal class ScribiaOfflineHtr(context: Context, models: ScribiaHtrModels) : Closeable {
    private companion object {
        const val TAG = "ScribiaOfflineHtr"

        /** A region this many times taller than a typical line is checked for merged lines. */
        const val MERGED_REGION_FACTOR = 1.7

        /** A detected box with less than this share over the sheet is printed matter, not notes. */
        const val MIN_PAPER_COVERAGE = 0.25f

        /** Long side (px) of the thumbnail used to find the sheet in the photo. */
        const val PAPER_THUMBNAIL_SIDE = 200
    }

    private val sessionManager: ORTSessionManager
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: RecognitionEngine

    /** Re-decides every word with the Spanish dictionary; null when it could not be built. */
    private val lexiconReader: ScribiaLexiconReader?

    /** True when [recognize] already applies the dictionary, so no further spelling pass is needed. */
    val usesLexiconReader: Boolean get() = lexiconReader != null

    init {
        check(OpenCVUtils.init(context)) {
            val detail = OpenCVUtils.initializationError
                ?: "La biblioteca nativa no está disponible para este dispositivo."
            "No se pudo iniciar el motor de imágenes de Scribia. Detalle: $detail"
        }

        val manager = ORTSessionManager(
            context = context.applicationContext,
            config = EngineConfig(numThreads = 3)
        )
        try {
            manager.loadModelsFromFiles(models.detector.absolutePath, models.recognizer.absolutePath)

            val charsetJson = JSONArray(models.charset.readText(Charsets.UTF_8))
            val characters = List(charsetJson.length()) { index ->
                charsetJson.getString(index)
            } + " "

            check(characters.size > 1_000) {
                "El alfabeto del reconocedor no coincide con el modelo descargado."
            }

            val config = PaddleOCRConfig(
                detImgMode = "BGR",
                // Preserve finer handwriting strokes on full-page notebook photos.
                // A larger detection canvas reduces the chance that small lines vanish
                // during the detector's initial resize.
                detLimitSideLen = 1536,
                detLimitType = "resize_long",
                detMaxSideLimit = 1536,
                // Keep faint pencil/pen strokes while allowing the recognizer to score
                // each detected crop; avoid dilation because it can merge close lines.
                detThresh = 0.20f,
                detBoxThresh = 0.45f,
                detUnclipRatio = 1.7f,
                detMaxCandidates = 5000,
                detUseDilation = false,
                detScoreMode = "slow",
                detBoxType = "quad",
                recScoreThresh = 0.0f,
                recBatchSize = 1
            )

            sessionManager = manager
            detectionEngine = DetectionEngine(manager, config)
            recognitionEngine = RecognitionEngine(manager, characters)
            lexiconReader = buildLexiconReader(context, recognitionEngine)
        } catch (failure: Throwable) {
            manager.release()
            throw failure
        }
    }

    private class LineBox(val box: OCRBox, val split: Boolean)

    private class CropReading(val text: String, val confidence: Float, val frames: CtcFrames?)

    /** The dictionary is optional: without it the plain reading is still returned. */
    private fun buildLexiconReader(context: Context, engine: RecognitionEngine): ScribiaLexiconReader? =
        runCatching {
            val names = engine.classChars ?: return@runCatching null
            val model = SpanishContextOcrCorrector.sharedModel(context)
            ScribiaLexiconReader(ScribiaLexicon.forModel(model), names)
        }.onFailure {
            Log.w(TAG, "No se pudo preparar el lector con diccionario; se usa la lectura directa.", it)
        }.getOrNull()

    /**
     * Finds where the sheet is in the photo (a notebook is never the whole picture: there is the
     * table, a plastic sleeve, a printed card...) and drops the detected text that is not on it.
     */
    private fun dropBoxesOffPaper(
        bitmap: Bitmap,
        boxes: List<OCRBox>,
        diagnostics: ScribiaOcrDiagnostics?
    ): List<OCRBox> {
        if (boxes.isEmpty()) return boxes
        val region = detectPaper(bitmap) ?: return boxes
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val kept = boxes.filter { box ->
            val xs = FloatArray(box.points.size) { (box.points[it].x / width).coerceIn(0f, 1f) }
            val ys = FloatArray(box.points.size) { (box.points[it].y / height).coerceIn(0f, 1f) }
            region.coverage(xs, ys) >= MIN_PAPER_COVERAGE
        }
        diagnostics?.note(
            "Hoja encontrada (%.0f%% de la foto). Zonas de texto fuera de la hoja descartadas: %d.".format(
                region.paperFraction * 100f, boxes.size - kept.size
            )
        )
        // If the sheet estimate swallowed everything, trust the detector instead.
        return if (kept.isEmpty()) boxes else kept
    }

    private fun detectPaper(bitmap: Bitmap): ScribiaPaperRegion? = runCatching {
        var current = bitmap
        // Halving averages 2x2 pixels each time; a single huge downscale would just alias the ruling.
        while (maxOf(current.width, current.height) > PAPER_THUMBNAIL_SIDE * 2) {
            val next = Bitmap.createScaledBitmap(current, maxOf(1, current.width / 2), maxOf(1, current.height / 2), true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        val longSide = maxOf(current.width, current.height)
        if (longSide > PAPER_THUMBNAIL_SIDE) {
            val scale = PAPER_THUMBNAIL_SIDE.toFloat() / longSide
            val next = Bitmap.createScaledBitmap(
                current,
                maxOf(1, (current.width * scale).toInt()),
                maxOf(1, (current.height * scale).toInt()),
                true
            )
            if (current !== bitmap) current.recycle()
            current = next
        }
        try {
            val pixels = IntArray(current.width * current.height)
            current.getPixels(pixels, 0, current.width, 0, 0, current.width, current.height)
            ScribiaPaperRegion.detect(pixels, current.width, current.height)
        } finally {
            if (current !== bitmap) current.recycle()
        }
    }.onFailure {
        Log.w(TAG, "No se pudo localizar la hoja en la foto; se leerá todo el texto detectado.", it)
    }.getOrNull()

    /**
     * Reads every text line of the photo.
     *
     * Stages (each one is traced by [diagnostics] when given): detect regions, cut regions
     * that swallowed several lines, sort into reading order, crop, recognize. A region whose
     * first reading is empty is retried once with some margin instead of being dropped silently.
     */
    fun recognize(bitmap: Bitmap, diagnostics: ScribiaOcrDiagnostics? = null): String {
        require(bitmap.width > 0 && bitmap.height > 0) {
            "La fotografía está vacía o no se pudo abrir."
        }

        val source = BitmapUtils.bitmapToBGRMat(bitmap)
        try {
            diagnostics?.begin(bitmap)
            val rejected = if (diagnostics != null) ArrayList<RejectedBox>() else null
            val detection = detectionEngine.detect(
                source,
                rejected,
                diagnostics?.let { d ->
                    val sink: (FloatArray, Int, Int) -> Unit = { values, w, h -> d.probabilityMap(values, w, h) }
                    sink
                }
            )
            diagnostics?.detection(detection.boxes, rejected.orEmpty(), detection.timeMs)
            if (detection.boxes.isEmpty()) return ""

            val sheetBoxes = dropBoxesOffPaper(bitmap, detection.boxes, diagnostics)
            val lineBoxes = splitMergedBoxes(source, sheetBoxes, diagnostics)
            val quads = lineBoxes.map { lb -> lb.box.points.map { LinePoint(it.x, it.y) } }
            val rows = ScribiaLineLayout.readingRows(quads)
            val skew = ScribiaLineLayout.estimateSkew(quads)
            val typicalLineHeight = ScribiaLineLayout.typicalLineThickness(quads)
            diagnostics?.note(
                "Inclinación estimada de la hoja: %.1f°. Renglones reconstruidos: %d.".format(
                    Math.toDegrees(skew), rows.size
                )
            )

            // Estimate the normal vertical rhythm between handwritten rows. A much larger gap
            // usually means the writer left a blank row or started a new paragraph.
            val cosine = kotlin.math.cos(skew)
            val sine = kotlin.math.sin(skew)
            val rowCenters = rows.map { row ->
                row.map { index ->
                    quads[index].sumOf { point ->
                        (-point.x * sine + point.y * cosine).toDouble()
                    } / 4.0
                }.average()
            }
            val rowGaps = rowCenters.zipWithNext { a, b -> b - a }.filter { it > 0.0 }
            val normalRowPitch = rowGaps.sorted().let { gaps ->
                if (gaps.isEmpty()) 0.0 else gaps[gaps.size / 2]
            }

            // How far each physical row runs along the writing direction. A row that reaches the right
            // margin without a full stop continues its sentence on the next row.
            val rowWidths = rows.map { row ->
                var lowest = Double.MAX_VALUE
                var highest = -Double.MAX_VALUE
                for (index in row) {
                    for (point in quads[index]) {
                        val along = (point.x * cosine + point.y * sine).toDouble()
                        if (along < lowest) lowest = along
                        if (along > highest) highest = along
                    }
                }
                if (highest > lowest) highest - lowest else 0.0
            }
            val longestRow = rowWidths.maxOrNull() ?: 0.0
            val fullRowFraction = ScribiaLexiconReader.Settings().fullRowFraction

            val reader = lexiconReader
            reader?.beginPage()
            val lines = ArrayList<String>(rows.size)
            var position = 0
            var lastAcceptedRow = -1
            for ((rowIndex, row) in rows.withIndex()) {
                var paragraphBreak = false
                if (lastAcceptedRow >= 0 && normalRowPitch > 0.0) {
                    val verticalGap = rowCenters[rowIndex] - rowCenters[lastAcceptedRow]
                    val paragraphGap = maxOf(normalRowPitch * 1.65, typicalLineHeight * 2.2)
                    paragraphBreak = verticalGap > paragraphGap
                }
                if (reader != null) {
                    if (paragraphBreak) reader.paragraphBreak()
                    val previousWasFull = lastAcceptedRow >= 0 && !paragraphBreak &&
                        rowWidths[lastAcceptedRow] >= fullRowFraction * longestRow
                    reader.beginRow(previousWasFull)
                }

                val fragments = ArrayList<Pair<Int, String>>()
                for (index in row) {
                    val lineBox = lineBoxes[index]
                    val crop = QuadTextCrop.crop(source, lineBox.box)
                    try {
                        var reading = recognizeCrop(crop)
                        var retried = false
                        if (reading.text.isBlank()) {
                            retried = true
                            val margin = (crop.rows() * 0.25).toInt().coerceAtLeast(2)
                            val padded = Mat()
                            try {
                                Core.copyMakeBorder(
                                    crop, padded, margin, margin, margin, margin, Core.BORDER_REPLICATE
                                )
                                reading = recognizeCrop(padded)
                            } finally {
                                padded.release()
                            }
                        }
                        // With the dictionary reader the final words are decided from the network's
                        // per-frame probabilities, not from the single most likely letter.
                        val frames = reading.frames
                        val text = if (reader != null && frames != null) {
                            reader.readSegment(frames)
                        } else {
                            reading.text
                        }
                        if (diagnostics != null) {
                            val cropBitmap = runCatching { BitmapUtils.bgrMatToBitmap(crop) }.getOrNull()
                            diagnostics.line(position, lineBox.box, lineBox.split, cropBitmap, text, reading.confidence, retried)
                            cropBitmap?.recycle()
                        }
                        if (text.isNotBlank()) fragments.add(index to text)
                    } finally {
                        crop.release()
                    }
                    position++
                }

                val reconstructed = assembleHandwrittenRow(
                    fragments = fragments,
                    quads = quads,
                    skewRadians = skew,
                    typicalLineHeight = typicalLineHeight
                )
                val summary = reader?.endRow()
                if (summary != null && summary.discard) {
                    diagnostics?.note(
                        "Renglón %d descartado: parece una mancha o ruido, no texto (confianza %.2f).".format(
                            rowIndex + 1, summary.confidence
                        )
                    )
                    continue
                }
                if (reconstructed.isNotBlank()) {
                    if (paragraphBreak && lines.isNotEmpty()) lines.add("")
                    lines.add(reconstructed)
                    lastAcceptedRow = rowIndex
                }
            }

            // A physical handwritten row becomes one digital line, not one line per detector box.
            // Paragraph gaps are retained as blank lines.
            return lines.joinToString("\n")
        } finally {
            source.release()
        }
    }

    private fun recognizeCrop(crop: Mat): CropReading {
        val result = recognitionEngine.recognize(listOf(crop))
        val first = result.texts.firstOrNull() ?: return CropReading("", 0f, null)
        val normalized = java.text.Normalizer.normalize(first.first, java.text.Normalizer.Form.NFC).trim()
        return CropReading(normalized, first.second, result.frames.firstOrNull())
    }

    /**
     * Reassembles fragments that belong to the same photographed row. A space is inserted only
     * when the original polygons leave a meaningful horizontal gap, so a detector split inside
     * one handwritten word does not automatically become two digital words.
     */
    private fun assembleHandwrittenRow(
        fragments: List<Pair<Int, String>>,
        quads: List<List<LinePoint>>,
        skewRadians: Double,
        typicalLineHeight: Double
    ): String {
        if (fragments.isEmpty()) return ""
        val result = StringBuilder()
        var previousIndex: Int? = null

        for ((index, rawText) in fragments) {
            val piece = rawText.trim()
            if (piece.isEmpty()) continue

            val previousCharacter = result.lastOrNull()
            val nextCharacter = piece.firstOrNull()
            val previousBox = previousIndex
            if (
                previousBox != null &&
                previousCharacter != null && nextCharacter != null &&
                (previousCharacter.isLetterOrDigit()) && nextCharacter.isLetterOrDigit()
            ) {
                val gap = ScribiaLineLayout.horizontalGap(
                    quads[previousBox], quads[index], skewRadians
                )
                if (ScribiaLineLayout.isWordBoundary(gap, typicalLineHeight)) result.append(' ')
            } else if (
                result.isNotEmpty() && previousCharacter != null &&
                !previousCharacter.isWhitespace() &&
                nextCharacter != null && nextCharacter.isLetterOrDigit()
            ) {
                result.append(' ')
            }

            result.append(piece)
            previousIndex = index
        }
        return result.toString().trim()
    }

    /**
     * A region much taller than a normal line probably swallowed several lines (neighbouring
     * lines fuse when the detector is sensitive to faint strokes). Those regions are cut at the
     * empty gaps between the lines; ordinary regions are never touched.
     */
    private fun splitMergedBoxes(
        source: Mat,
        boxes: List<OCRBox>,
        diagnostics: ScribiaOcrDiagnostics?
    ): List<LineBox> {
        val quads = boxes.map { box -> box.points.map { LinePoint(it.x, it.y) } }
        val typical = ScribiaLineLayout.typicalLineThickness(quads)
        if (typical <= 0.0) return boxes.map { LineBox(it, false) }

        val result = ArrayList<LineBox>(boxes.size)
        var splitRegions = 0
        boxes.forEachIndexed { i, box ->
            val quad = quads[i]
            val thickness = ScribiaLineLayout.thickness(quad)
            val length = ScribiaLineLayout.length(quad)
            if (thickness < typical * MERGED_REGION_FACTOR || length < thickness) {
                result.add(LineBox(box, false))
                return@forEachIndexed
            }

            val crop = QuadTextCrop.crop(source, box, allowVerticalRotation = false)
            val cropHeight = crop.rows()
            val bands = try {
                ScribiaLineLayout.splitBands(inkProfile(crop), typical, crop.cols())
            } finally {
                crop.release()
            }
            if (bands.size < 2) {
                result.add(LineBox(box, false))
            } else {
                splitRegions++
                bands.forEach { band ->
                    val pts = ScribiaLineLayout.bandQuad(quad, band, cropHeight)
                        .map { android.graphics.PointF(it.x, it.y) }
                    result.add(LineBox(OCRBox(pts), true))
                }
            }
        }
        diagnostics?.note(
            "Altura típica de renglón: %.0f px. Regiones de varios renglones separadas: %d.".format(typical, splitRegions)
        )
        return result
    }

    /**
     * Ink pixels per row of a rectified crop. Long horizontal strokes (the ruled lines of the
     * notebook) are removed first, otherwise they would fill the gap between two text lines.
     */
    private fun inkProfile(crop: Mat): DoubleArray {
        val gray = Mat()
        val binary = Mat()
        val ruling = Mat()
        val sums = Mat()
        try {
            Imgproc.cvtColor(crop, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(3.0, 3.0), 0.0)
            val block = maxOf(15, (minOf(gray.rows(), gray.cols()) / 2) or 1)
            Imgproc.adaptiveThreshold(
                gray, binary, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, block, 10.0
            )
            val kernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_RECT, Size(maxOf(25, gray.cols() / 4).toDouble(), 1.0)
            )
            try {
                Imgproc.morphologyEx(binary, ruling, Imgproc.MORPH_OPEN, kernel)
            } finally {
                kernel.release()
            }
            Core.subtract(binary, ruling, binary)
            Core.reduce(binary, sums, 1, Core.REDUCE_SUM, CvType.CV_32S)
            val raw = IntArray(sums.rows())
            sums.get(0, 0, raw)
            return DoubleArray(raw.size) { raw[it] / 255.0 }
        } finally {
            gray.release()
            binary.release()
            ruling.release()
            sums.release()
        }
    }

    override fun close() {
        sessionManager.release()
    }
}

/**
 * Opens a camera photo upright and no larger than [maxSide] px on its longest side.
 *
 * Phone sensors of 50-200 MP produce photos that need 200 MB or more once decoded; opening them
 * in full ran the app out of memory (and the crop screen cannot even draw a bitmap that large).
 * The file is decoded with a power-of-two sample size first and then scaled exactly.
 */
internal fun decodeUprightBitmap(photo: File, maxSide: Int = SCRIBIA_MAX_PHOTO_SIDE): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(photo.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        error("No se pudo leer la fotografía. Intenta tomarla otra vez.")
    }

    var sample = photoSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
    var decoded: Bitmap? = null
    var attempts = 0
    while (decoded == null) {
        try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decoded = BitmapFactory.decodeFile(photo.absolutePath, options)
                ?: error("No se pudo decodificar la fotografía.")
        } catch (outOfMemory: OutOfMemoryError) {
            attempts++
            if (attempts >= 3) {
                throw IllegalStateException(
                    "La foto es demasiado grande para la memoria de este teléfono. Prueba con otra foto.",
                    outOfMemory
                )
            }
            sample *= 2
        }
    }

    var working: Bitmap = checkNotNull(decoded)
    val (targetWidth, targetHeight) = photoTargetSize(working.width, working.height, maxSide)
    if (targetWidth != working.width || targetHeight != working.height) {
        val scaled = Bitmap.createScaledBitmap(working, targetWidth, targetHeight, true)
        if (scaled !== working) working.recycle()
        working = scaled
    }

    val orientation = runCatching {
        ExifInterface(photo).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.preScale(-1f, 1f)
            matrix.postRotate(270f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.preScale(-1f, 1f)
            matrix.postRotate(90f)
        }
    }

    if (matrix.isIdentity()) return working
    return try {
        Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
    } finally {
        working.recycle()
    }
}
