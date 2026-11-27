package com.scribia.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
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

internal object HtrModelRepository {
    private const val FPINK_BASE_URL = "https://raw.githubusercontent.com/MaxDac/fpink/9f208853705f3f2c4fef5f94f2875fa50cc1bb1f/recognition/models/src/main/assets/recognition"


    private data class Asset(
        val fileName: String,
        val relativePath: String,
        val sha256Prefix: String,
        val minimumBytes: Long,
        val maximumBytes: Long,
        val baseUrl: String
    )

    private val assets = listOf(
        Asset("ppocrv6_small_detector.onnx", "ppocrv6/PP-OCRv6_small_det.onnx", "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e", 9_880_512L, 9_880_512L, FPINK_BASE_URL),
        Asset("kraken_recognition.onnx", "kraken/ppocrv6-medium-recognition.onnx", "12cfdbffa5e7243519120f177f26c716b924d9865e201b0fa459a0163979c95e", 64_204_317L, 64_204_317L, FPINK_BASE_URL),
        Asset("kraken_alphabet.txt", "kraken/ppocrv6-medium-alphabet.txt", "0b7c71199be609f1ceedb20d0e2bc136ad8f2a0beee4bb80e6903b444b0560f9", 5_615L, 5_615L, FPINK_BASE_URL)
    )

    suspend fun ensureDownloaded(context: Context, onProgress: (String) -> Unit): ScribiaHtrModels {
        return withContext(Dispatchers.IO) {
            val modelDir = File(context.filesDir, "scribia/htr/fpink-ppocrv6-small-kraken-v2")
            if (!modelDir.exists() && !modelDir.mkdirs()) error("No se pudo crear la carpeta para los modelos.")
            val ready = assets.associate { asset -> asset.fileName to ensureFile(modelDir, asset, onProgress) }

            // Remove the previous experimental model caches only after the replacement is
            // fully downloaded and verified, so an interrupted update never breaks scanning.
            listOf("kraken-ppocrv6-medium-01b574f", "wycliffe-6309f00").forEach { oldVersion ->
                File(context.filesDir, "scribia/htr/$oldVersion").deleteRecursively()
            }

            ScribiaHtrModels(
                detector = ready.getValue("ppocrv6_small_detector.onnx"),
                recognizer = ready.getValue("kraken_recognition.onnx"),
                charset = ready.getValue("kraken_alphabet.txt")
            )
        }
    }

    private fun ensureFile(dir: File, asset: Asset, onProgress: (String) -> Unit): File {
        val target = File(dir, asset.fileName)
        if (target.isFile && target.length() in asset.minimumBytes..asset.maximumBytes &&
            sha256(target).startsWith(asset.sha256Prefix)
        ) return target

        target.delete()
        val partial = File(dir, asset.fileName + ".part")
        partial.delete()
        val connection = (URL("${asset.baseUrl}/${asset.relativePath}?download=true").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 25_000
            readTimeout = 180_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Scribia-Android")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("No se pudo descargar el modelo ${asset.fileName} (HTTP $status).")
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
                            val totalMb = if (total > 0) " / ${(total / (1024 * 1024)).coerceAtLeast(1)} MB" else " MB"
                            onProgress("Descargando modelos manuscritos: $receivedMb$totalMb")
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
                throw IllegalStateException("La verificación del modelo ${asset.fileName} no coincide.")
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            onProgress("Modelos manuscritos listos. Preparando reconocimiento…")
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
        return digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }
}

internal class ScribiaOfflineHtr(context: Context, models: ScribiaHtrModels) : Closeable {
    private val sessionManager: ORTSessionManager
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: KrakenRecognitionEngine

    init {
        check(OpenCVUtils.init(context)) { "No se pudo iniciar el motor de imágenes del teléfono." }
        sessionManager = ORTSessionManager(
            context = context.applicationContext,
            config = EngineConfig(numThreads = 3)
        )
        sessionManager.loadModelsFromFiles(models.detector.absolutePath, models.recognizer.absolutePath)

        val characters = models.charset.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }
        check(characters.size == 1_622) { "El alfabeto Kraken descargado no coincide con el modelo." }

        val config = PaddleOCRConfig(
            detImgMode = "BGR",
            detLimitSideLen = 1280,
            detLimitType = "resize_long",
            detMaxSideLimit = 1280,
            detThresh = 0.2f,
            detBoxThresh = 0.45f,
            detUnclipRatio = 1.4f,
            detMaxCandidates = 3000,
            detUseDilation = false,
            detScoreMode = "slow",
            detBoxType = "quad",
            recScoreThresh = 0.0f,
            recBatchSize = 1
        )
        detectionEngine = DetectionEngine(sessionManager, config)
        recognitionEngine = KrakenRecognitionEngine(sessionManager, characters)
    }

    fun recognize(bitmap: Bitmap): String {
        val source = BitmapUtils.bitmapToBGRMat(bitmap)
        try {
            val detection = detectionEngine.detect(source)
            if (detection.boxes.isEmpty()) return ""
            val orderedBoxes = BoxSorter.sortInReadingOrder(detection.boxes)
            val lines = ArrayList<String>(orderedBoxes.size)
            for (box in orderedBoxes) {
                val crop = QuadTextCrop.crop(source, box)
                try {
                    val line = java.text.Normalizer.normalize(
                        recognitionEngine.recognize(crop),
                        java.text.Normalizer.Form.NFC
                    ).trim()
                    if (line.isNotBlank()) lines.add(line)
                } finally {
                    crop.release()
                }
            }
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
        ExifInterface(photo).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.preScale(-1f, 1f); matrix.postRotate(270f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.preScale(-1f, 1f); matrix.postRotate(90f) }
    }
    if (matrix.isIdentity()) return decoded
    return try {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    } finally {
        decoded.recycle()
    }
}
