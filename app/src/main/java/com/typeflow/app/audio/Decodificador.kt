package com.typeflow.app.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.Closeable
import java.io.File

/** Abre una grabación y entrega su sonido a 16 kHz y en un canal, por pedazos: nunca está entera en la memoria. */
internal class Decodificador(f: File, desdeMs: Long = 0) : Closeable {
    private val x = MediaExtractor()
    private val c: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var remuestreador: Remuestreador? = null
    private var canales = 1; private var hz = 0; private var flotante = false
    private var sinEntrada = false; private var acabado = false
    /** Momento exacto del que salió la primera muestra. */
    var inicio = -1L; private set

    init {
        x.setDataSource(f.path)
        val i = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: error("El archivo no tiene sonido.")
        x.selectTrack(i)
        val m = x.getTrackFormat(i)
        if (desdeMs > 0) x.seekTo(desdeMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        c = MediaCodec.createDecoderByType(m.getString(MediaFormat.KEY_MIME)!!)
        c.configure(m, null, null, 0)
        c.start()
        formato(m)
    }

    private fun formato(m: MediaFormat) {
        canales = m.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        flotante = m.containsKey(MediaFormat.KEY_PCM_ENCODING) && m.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        val nueva = m.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        if (nueva != hz) { hz = nueva; remuestreador = Remuestreador(hz) }
    }

    /** El siguiente pedazo, o null al terminar. Puede venir vacío. */
    fun leer(): FloatArray? {
        if (acabado) return null
        while (!sinEntrada) {
            val k = c.dequeueInputBuffer(0)
            if (k < 0) break
            val n = x.readSampleData(c.getInputBuffer(k)!!, 0)
            if (n < 0) { c.queueInputBuffer(k, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sinEntrada = true } else { c.queueInputBuffer(k, 0, n, x.sampleTime, 0); x.advance() }
        }
        val k = c.dequeueOutputBuffer(info, 10_000)
        if (k == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { formato(c.outputFormat); return VACIO }
        if (k < 0) return VACIO
        val fin = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        var y = VACIO
        if (info.size > 0) {
            if (inicio < 0) inicio = info.presentationTimeUs / 1000
            val b = c.getOutputBuffer(k)!!.apply { position(info.offset); limit(info.offset + info.size) }.slice().order(java.nio.ByteOrder.nativeOrder())
            val n = info.size / (if (flotante) 4 else 2) / canales
            val mono = FloatArray(n)
            if (flotante) { val s = b.asFloatBuffer(); for (i in 0 until n) { var v = 0f; repeat(canales) { v += s.get() }; mono[i] = v / canales } }
            else { val s = b.asShortBuffer(); for (i in 0 until n) { var v = 0; repeat(canales) { v += s.get() }; mono[i] = v / (32768f * canales) } }
            y = remuestreador!!.agregar(mono, n)
        }
        c.releaseOutputBuffer(k, false)
        if (fin) { acabado = true; return y + remuestreador!!.terminar() }
        return y
    }

    override fun close() { runCatching { c.stop() }; c.release(); x.release() }

    private companion object { val VACIO = FloatArray(0) }
}
