package com.typeflow.app.lienzo

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Reconocimiento de tinta digital en el dispositivo. El modelo español se descarga una sola vez;
 * los trazos no se envían a TypeFlow Worker ni a Gemini.
 */
internal class ReconocedorTinta : AutoCloseable {
    private val identifier = checkNotNull(
        DigitalInkRecognitionModelIdentifier.fromLanguageTag("es-MX")
    ) { "ML Kit no ofrece un modelo de escritura en español en este dispositivo." }
    private val model = DigitalInkRecognitionModel.builder(identifier).build()
    private val manager = RemoteModelManager.getInstance()
    private val recognizer: DigitalInkRecognizer = DigitalInkRecognition.getClient(
        DigitalInkRecognizerOptions.builder(model).build()
    )

    suspend fun reconocer(trazos: List<Trazo>): String {
        require(trazos.isNotEmpty()) { "Escribe algo antes de reconocerlo." }
        val descargado = manager.isModelDownloaded(model).esperar()
        if (!descargado) {
            manager.download(model, DownloadConditions.Builder().build()).esperarVacio()
        }
        val tinta = Ink.builder()
        val base = System.currentTimeMillis()
        trazos.forEachIndexed { indice, trazo ->
            if (trazo.n > 0) {
                val stroke = Ink.Stroke.builder()
                for (i in 0 until trazo.n) {
                    stroke.addPoint(
                        Ink.Point.create(
                            trazo.x(i),
                            trazo.y(i),
                            base + indice * 10_000L + trazo.ms(i).toLong()
                        )
                    )
                }
                tinta.addStroke(stroke.build())
            }
        }
        return recognizer.recognize(tinta.build()).esperar()
            .candidates.firstOrNull()?.text.orEmpty().trim()
    }

    override fun close() = recognizer.close()

    private suspend fun Task<Void>.esperarVacio() =
        suspendCancellableCoroutine<Unit> { continuation ->
            addOnCompleteListener { task ->
                if (!continuation.isActive) return@addOnCompleteListener
                if (task.isSuccessful) continuation.resume(Unit)
                else continuation.resumeWithException(task.exception ?: IllegalStateException("No se pudo descargar el modelo de escritura."))
            }
        }

    private suspend fun <T> Task<T>.esperar(): T =
        suspendCancellableCoroutine { continuation ->
            addOnCompleteListener { task ->
                if (!continuation.isActive) return@addOnCompleteListener
                if (task.isSuccessful) {
                    @Suppress("UNCHECKED_CAST")
                    continuation.resume(task.result as T)
                } else {
                    continuation.resumeWithException(
                        task.exception ?: IllegalStateException("No se pudo completar el reconocimiento.")
                    )
                }
            }
        }
}
