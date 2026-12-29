package com.typeflow.app.audio

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.nio.ByteBuffer

/**
 * El formato en el que se va escribiendo una grabación: cuadros de AAC, cada uno con su encabezado. No necesita un cierre,
 * así que si el teléfono se apaga a la mitad se conserva todo lo que ya estaba escrito. Al terminar se pasa a M4A, que
 * cualquier reproductor entiende y permite saltar a un momento exacto.
 */
internal object Adts {
    private val FRECUENCIAS = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    const val MUESTRAS = 1024

    /** Los siete bytes que van antes de un cuadro de [n] bytes, AAC-LC de un canal. */
    fun encabezado(n: Int, hz: Int, sale: ByteArray = ByteArray(7)): ByteArray {
        val f = FRECUENCIAS.indexOf(hz); val t = n + 7
        sale[0] = 0xFF.toByte(); sale[1] = 0xF1.toByte()
        sale[2] = ((1 shl 6) or (f shl 2)).toByte()
        sale[3] = ((1 shl 6) or (t shr 11)).toByte()
        sale[4] = (t shr 3).toByte()
        sale[5] = (((t and 7) shl 5) or 0x1F).toByte()
        sale[6] = 0xFC.toByte()
        return sale
    }

    class Resumen(val cuadros: Int, val hz: Int) { val ms get() = cuadros * MUESTRAS * 1000L / hz }

    /** Recorre los cuadros completos de un archivo. Uno cortado al final se ignora. */
    fun leer(f: File, alCuadro: (ByteArray, Int) -> Unit = { _, _ -> }): Resumen? {
        var n = 0; var hz = 0
        DataInputStream(f.inputStream().buffered(1 shl 16)).use { s ->
            val e = ByteArray(7); val b = ByteArray(8192)
            try {
                while (true) {
                    s.readFully(e)
                    if (e[0] != 0xFF.toByte() || (e[1].toInt() and 0xF0) != 0xF0) break
                    val t = ((e[3].toInt() and 3) shl 11) or ((e[4].toInt() and 0xFF) shl 3) or ((e[5].toInt() and 0xE0) shr 5)
                    if (t <= 7 || t > b.size) break
                    if (n == 0) hz = FRECUENCIAS.getOrElse((e[2].toInt() shr 2) and 15) { return null }
                    s.readFully(b, 0, t - 7)
                    alCuadro(b, t - 7); n++
                }
            } catch (_: EOFException) { }
        }
        return if (n == 0) null else Resumen(n, hz)
    }

    /** Pasa la grabación a M4A sin volver a comprimirla. Devuelve su duración, o null si no había nada que se pudiera oír. */
    fun aM4a(aac: File, m4a: File): Long? {
        val r = leer(aac) ?: return null
        val t = File(m4a.path + ".tmp")
        val m = MediaMuxer(t.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val i = FRECUENCIAS.indexOf(r.hz)
            val pista = m.addTrack(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, r.hz, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, 2)
                setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(((2 shl 3) or (i shr 1)).toByte(), (((i and 1) shl 7) or (1 shl 3)).toByte())))
            })
            m.start()
            var k = 0L
            val info = MediaCodec.BufferInfo()
            leer(aac) { b, n -> info.set(0, n, k * MUESTRAS * 1_000_000L / r.hz, MediaCodec.BUFFER_FLAG_KEY_FRAME); m.writeSampleData(pista, ByteBuffer.wrap(b, 0, n), info); k++ }
            m.stop()
        } catch (e: Exception) { t.delete(); throw e } finally { runCatching { m.release() } }
        check(t.length() > 0 && t.renameTo(m4a)) { "No se pudo terminar de guardar la grabación." }
        return r.ms
    }
}
