package com.typeflow.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Process
import android.util.Log
import com.typeflow.app.datos.Audio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Graba lo que oye el micrófono. Solo empieza y termina cuando la persona lo pide.
 *
 * El sonido se comprime y se escribe en el disco conforme llega, así que una clase de tres horas ocupa la misma memoria que
 * un minuto, y si la app se cierra de golpe se recupera al volver a abrirla.
 */
internal class Grabadora(private val contexto: Context, private val alcance: CoroutineScope, private val audios: Audios) {
    enum class Fase { Nada, Grabando, Pausada, Guardando }

    data class Estado(val fase: Fase = Fase.Nada, val ms: Long = 0, val nombre: String = "", val trabajoId: Long = 0, val hoja: String = "", /** Otra app tiene el micrófono: por ahora no se oye nada. */ val callada: Boolean = false) {
        val activa get() = fase == Fase.Grabando || fase == Fase.Pausada
    }

    private val _estado = MutableStateFlow(Estado())
    val estado: StateFlow<Estado> = _estado
    /** Volumen de los últimos momentos, para dibujar la onda en vivo. El último es el más reciente. */
    private val _onda = MutableStateFlow(FloatArray(0))
    val onda: StateFlow<FloatArray> = _onda
    /** Lo que hay que contarle a la persona: se guardó, o por qué se detuvo. */
    class Suceso(val texto: String, val audio: Audio?)
    private val _sucesos = MutableSharedFlow<Suceso>(extraBufferCapacity = 4)
    val sucesos: SharedFlow<Suceso> = _sucesos

    private val pendientes = File(audios.carpeta, "grabando")
    private val candado = Object()
    private var pausa = false
    private var fin = false
    private var hilo: Thread? = null

    fun empezar(nombre: String, trabajoId: Long = 0, hoja: String = "", fuente: Fuente? = null) {
        if (_estado.value.fase != Fase.Nada) return
        check(audios.libre() > MINIMO) { "Casi no queda espacio en el teléfono: libera un poco antes de grabar." }
        val f = fuente ?: Microfono(contexto) { si -> _estado.update { it.copy(callada = si && it.activa) } }
        pendientes.mkdirs()
        val id = UUID.randomUUID().toString().take(12)
        enCurso = id
        File(pendientes, "$id.json").writeText(JSONObject().put("nombre", nombre).put("creado", System.currentTimeMillis()).put("trabajoId", trabajoId).put("hoja", hoja).toString())
        try { f.empezar() } catch (e: Throwable) { f.cerrar(); borrar(id); throw e }
        pausa = false; fin = false
        _onda.value = FloatArray(0)
        _estado.value = Estado(Fase.Grabando, 0, nombre, trabajoId, hoja)
        hilo = thread(name = "grabadora") { grabar(f, id) }
    }

    fun pausar() = synchronized(candado) { if (_estado.value.fase == Fase.Grabando) { pausa = true; _estado.update { it.copy(fase = Fase.Pausada, callada = false) } } }
    fun seguir() = synchronized(candado) { if (_estado.value.fase == Fase.Pausada) { pausa = false; _estado.update { it.copy(fase = Fase.Grabando) }; candado.notifyAll() } }
    fun terminar() = synchronized(candado) { if (_estado.value.activa) { fin = true; _estado.update { it.copy(fase = Fase.Guardando, callada = false) }; candado.notifyAll() } }

    private fun grabar(f: Fuente, id: String) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var motivo: String? = null
        try {
            FileOutputStream(File(pendientes, "$id.aac")).use { archivo ->
                FileOutputStream(File(pendientes, "$id.onda")).buffered().use { onda ->
                    val c = Compresor(f.hz, archivo)
                    try { motivo = ciclo(f, c, onda); c.terminar() } finally { c.cerrar() }
                }
                archivo.fd.sync()
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Se interrumpió la grabación", e)
            motivo = "La grabación se detuvo: ${e.message ?: "el micrófono dejó de responder"}"
        } finally { f.parar(); f.cerrar() }
        _estado.update { it.copy(fase = Fase.Guardando) }
        alcance.launch {
            val a = runCatching { guardar(id) }.onFailure { Log.e(TAG, "No se guardó la grabación", it) }.getOrNull()
            _estado.value = Estado()
            _sucesos.tryEmit(Suceso(motivo ?: if (a == null) "No se grabó nada" else "Grabación guardada", a))
        }
    }

    /** Devuelve por qué se detuvo, si no lo pidió la persona. */
    private fun ciclo(f: Fuente, c: Compresor, onda: java.io.OutputStream): String? {
        val b = ShortArray(f.hz / Onda.POR_SEGUNDO)
        var muestras = 0L; var ultimo = 0L; var revisar = 0
        val vista = ArrayDeque<Float>()
        while (true) {
            synchronized(candado) {
                if (pausa && !fin) {
                    f.parar(); c.empujar(); onda.flush()
                    while (pausa && !fin) candado.wait()
                    if (!fin) f.empezar()
                }
                if (fin) return null
            }
            var n = 0
            while (n < b.size) {
                val parte = if (n == 0) b else ShortArray(b.size - n)
                val k = f.leer(parte)
                if (k < 0) return "El micrófono dejó de responder. Se guardó hasta ahí."
                if (k == 0) break
                if (n > 0) parte.copyInto(b, n, 0, k)
                n += k
            }
            if (n == 0) continue
            c.meter(b, n)
            muestras += n
            var pico = 0; for (i in 0 until n) pico = maxOf(pico, abs(b[i].toInt()))
            onda.write(Onda.byte(pico / 32768f).toInt())
            vista.addLast(kotlin.math.sqrt(pico / 32768f)); while (vista.size > VISTA) vista.removeFirst()
            _onda.value = vista.toFloatArray()
            val ms = muestras * 1000 / f.hz
            if (ms - ultimo >= 100) { ultimo = ms; _estado.update { it.copy(ms = ms) } }
            if (++revisar % (Onda.POR_SEGUNDO * 5) == 0) { onda.flush(); if (audios.libre() < MINIMO / 2) return "Se detuvo porque casi no queda espacio. Se guardó hasta ahí." }
        }
    }

    /** Pasa a su formato final lo que se grabó y lo registra. */
    private suspend fun guardar(id: String, recuperada: Boolean = false): Audio? = withContext(Dispatchers.IO) {
        val aac = File(pendientes, "$id.aac")
        val o = runCatching { JSONObject(File(pendientes, "$id.json").readText()) }.getOrDefault(JSONObject())
        if (!aac.isFile || Adts.leer(aac) == null) { borrar(id); return@withContext null }
        val libre = audios.libre() > aac.length() + 8_000_000L
        // si no cabe otra copia se queda como está: también se puede reproducir
        val (archivo, ms) = if (libre) File(audios.carpeta, "$id.m4a").let { it.name to Adts.aM4a(aac, it)!! } else File(audios.carpeta, "$id.aac").let { val d = Adts.leer(aac)!!.ms; check(aac.renameTo(it)); it.name to d }
        File(pendientes, "$id.onda").let { if (it.isFile) it.copyTo(audios.onda(archivo), overwrite = true) }
        val nombre = o.optString("nombre").ifEmpty { "Grabación" }
        val a = audios.agregar(Audio(nombre = if (recuperada) "$nombre (recuperada)" else nombre, archivo = archivo, duracion = ms, creado = o.optLong("creado", System.currentTimeMillis()), modificado = System.currentTimeMillis(), trabajoId = o.optLong("trabajoId"), hoja = o.optString("hoja"), idioma = audios.idioma))
        borrar(id)
        a
    }

    private fun borrar(id: String) { listOf("aac", "json", "onda").forEach { File(pendientes, "$id.$it").delete() }; if (enCurso == id) enCurso = null }

    /** La que se está grabando ahora: no es una que haya que rescatar. */
    @Volatile private var enCurso: String? = null

    /** Rescata lo que se estaba grabando cuando la app se cerró de golpe. */
    suspend fun recuperar(): List<Audio> {
        val ids = withContext(Dispatchers.IO) { pendientes.listFiles { f -> f.extension == "aac" }?.map { it.nameWithoutExtension }.orEmpty() }.filter { it != enCurso }
        return ids.mapNotNull { runCatching { guardar(it, recuperada = true) }.onFailure { e -> Log.e(TAG, "No se pudo recuperar una grabación", e) }.getOrNull() }
    }

    /** AAC de un canal, con cada cuadro escrito en cuanto sale. */
    private class Compresor(private val hz: Int, private val salida: FileOutputStream) {
        private val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, hz, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 96_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
        private val info = MediaCodec.BufferInfo()
        private val cabeza = ByteArray(7)
        private var trozo = ByteArray(4096)
        private var muestras = 0L

        fun meter(b: ShortArray, n: Int) {
            var i = 0
            while (i < n) {
                val k = c.dequeueInputBuffer(10_000)
                if (k < 0) { empujar(); continue }
                val e = c.getInputBuffer(k)!!.apply { clear() }.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                val m = minOf(e.remaining(), n - i)
                e.put(b, i, m)
                c.queueInputBuffer(k, 0, m * 2, muestras * 1_000_000 / hz, 0)
                muestras += m; i += m
            }
            empujar()
        }

        /** Saca lo que ya esté comprimido. */
        fun empujar(esperar: Long = 0): Boolean {
            while (true) {
                val k = c.dequeueOutputBuffer(info, esperar)
                if (k < 0) { if (k == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue else return false }
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val b = c.getOutputBuffer(k)!!
                    if (trozo.size < info.size + 7) trozo = ByteArray(info.size + 7)
                    Adts.encabezado(info.size, hz, cabeza).copyInto(trozo)
                    b.position(info.offset); b.get(trozo, 7, info.size)
                    salida.write(trozo, 0, info.size + 7)
                }
                c.releaseOutputBuffer(k, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
            }
        }

        fun terminar() {
            var k: Int; var veces = 0
            do { k = c.dequeueInputBuffer(20_000); if (k < 0) empujar() } while (k < 0 && ++veces < 100)
            if (k >= 0) c.queueInputBuffer(k, 0, 0, muestras * 1_000_000 / hz, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            veces = 0
            while (!empujar(20_000) && ++veces < 100) Unit
        }
        fun cerrar() { runCatching { c.stop() }; c.release() }
    }

    companion object {
        private const val TAG = "TypeflowAudio"
        private const val MINIMO = 60_000_000L
        const val VISTA = 96
    }
}
