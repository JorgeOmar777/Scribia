package com.scribia.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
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
    private val sessionManager: ORTSessionManager
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: RecognitionEngine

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
        } catch (failure: Throwable) {
            manager.release()
            throw failure
        }
    }

    fun recognize(bitmap: Bitmap): String {
        require(bitmap.width > 0 && bitmap.height > 0) {
            "La fotografía está vacía o no se pudo abrir."
        }

        val source = BitmapUtils.bitmapToBGRMat(bitmap)
        try {
            val detection = detectionEngine.detect(source)
            if (detection.boxes.isEmpty()) return ""

            val orderedBoxes = BoxSorter.sortInReadingOrder(detection.boxes)
            val lines = ArrayList<String>(orderedBoxes.size)

            for (box in orderedBoxes) {
                val crop = QuadTextCrop.crop(source, box)
                try {
                    val recognized = recognitionEngine.recognize(listOf(crop))
                        .texts.firstOrNull()?.first.orEmpty()
                    val line = java.text.Normalizer.normalize(
                        recognized,
                        java.text.Normalizer.Form.NFC
                    ).trim()
                    if (line.isNotBlank()) lines.add(line)
                } finally {
                    crop.release()
                }
            }

            // Return raw OCR here. The camera flow applies the Spanish autocorrector
            // explicitly after all detected lines have been assembled. 
            return lines.joinToString("\n")
        } finally {
            source.release()
        }
    }

    override fun close() {
        sessionManager.release()
    }
}

internal fun decodeUprightBitmap(photo: File): Bitmap {
    val decoded = BitmapFactory.decodeFile(photo.absolutePath)
        ?: error("No se pudo decodificar la fotografía.")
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

    if (matrix.isIdentity()) return decoded
    return try {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    } finally {
        decoded.recycle()
    }
}
