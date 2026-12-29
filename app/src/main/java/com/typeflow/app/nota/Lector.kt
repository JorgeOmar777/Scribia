package com.typeflow.app.nota

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Quien lee la escritura a mano. La nota solo conoce esta puerta: detrás se puede poner otro lector sin tocar nada más. */
internal interface Lector {
    class Idioma(val id: String, val nombre: String)
    val idiomas: List<Idioma>
    /** Si ya se puede leer en ese idioma sin Internet. */
    suspend fun listo(idioma: String): Boolean
    /** Baja lo que hace falta para un idioma. Una sola vez. */
    suspend fun preparar(idioma: String)
    /** Lo que puede decir un renglón, de lo más a lo menos probable. [antes] es lo que venía escrito. */
    suspend fun leer(renglon: List<Rasgo>, antes: String, idioma: String): List<String>
}

/**
 * Lee con ML Kit, que trabaja en el teléfono: los trazos no se envían a ningún lado. Sabe cómo se movió la mano, no solo
 * cómo quedó el dibujo, y por eso entiende letra de molde y cursiva.
 */
internal class LectorEnTelefono : Lector {
    override val idiomas = listOf(Lector.Idioma("es", "Español"), Lector.Idioma("en", "Inglés"), Lector.Idioma("pt", "Portugués"), Lector.Idioma("fr", "Francés"), Lector.Idioma("de", "Alemán"), Lector.Idioma("it", "Italiano"))
    private val modelos by lazy { RemoteModelManager.getInstance() }
    private fun modelo(id: String) = DigitalInkRecognitionModel.builder(checkNotNull(DigitalInkRecognitionModelIdentifier.fromLanguageTag(id)) { "Ese idioma no se puede leer." }).build()

    override suspend fun listo(idioma: String) = modelos.isModelDownloaded(modelo(idioma)).esperar()
    override suspend fun preparar(idioma: String) { modelos.download(modelo(idioma), DownloadConditions.Builder().build()).esperar() }

    override suspend fun leer(renglon: List<Rasgo>, antes: String, idioma: String): List<String> {
        val z = Marco.de(renglon.map { it.marco }) ?: return emptyList()
        val tinta = Ink.builder()
        for (r in renglon) {
            val t = Ink.Stroke.builder()
            var x = Float.NaN; var y = 0f
            for (i in 0 until r.n) {
                val a = r.puntos[i * 4] - z.x0; val b = r.puntos[i * 4 + 1] - z.y0
                // los puntos vienen cada dos píxeles: con la mitad basta y se lee más rápido
                if (!x.isNaN() && i < r.n - 1 && kotlin.math.hypot(a - x, b - y) < 3f) continue
                t.addPoint(Ink.Point.create(a, b)); x = a; y = b
            }
            tinta.addStroke(t.build())
        }
        val contexto = RecognitionContext.builder().setPreContext(antes.takeLast(20)).setWritingArea(WritingArea(z.ancho.coerceAtLeast(1f), z.alto.coerceAtLeast(1f))).build()
        val c = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(modelo(idioma)).build())
        try { return c.recognize(tinta.build(), contexto).esperar().candidates.map { it.text }.filter { it.isNotBlank() }.distinct() } finally { c.close() }
    }
}

internal suspend fun <T> Task<T>.esperar(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}
