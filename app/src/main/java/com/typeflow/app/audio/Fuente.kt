package com.typeflow.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper

/** De dónde sale el sonido que se graba. En la app siempre es el micrófono; las pruebas ponen uno conocido. */
internal interface Fuente {
    val hz: Int
    fun empezar()
    /** Llena [b] y dice cuántas muestras hubo; negativo si ya no se puede seguir. */
    fun leer(b: ShortArray): Int
    fun parar()
    fun cerrar()
}

/** El micrófono. Quien la crea ya comprobó que hay permiso. */
@SuppressLint("MissingPermission")
internal class Microfono(contexto: Context, private val alCallar: (Boolean) -> Unit) : Fuente {
    override val hz = 44100
    private val r: AudioRecord
    private val audio = contexto.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    // Android le da silencio a quien graba mientras otra app (una llamada) usa el micrófono: hay que decirlo
    private val aviso = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(l: List<AudioRecordingConfiguration>) { l.firstOrNull { it.clientAudioSessionId == r.audioSessionId }?.let { alCallar(it.isClientSilenced) } }
    }

    init {
        val minimo = AudioRecord.getMinBufferSize(hz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimo > 0) { "Este teléfono no deja usar el micrófono." }
        r = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(hz).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minimo * 4, hz)).build()
        check(r.state == AudioRecord.STATE_INITIALIZED) { r.release(); "No se pudo abrir el micrófono. Puede que otra app lo esté usando." }
        audio.registerAudioRecordingCallback(aviso, Handler(Looper.getMainLooper()))
    }

    override fun empezar() { r.startRecording(); check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Otra app está usando el micrófono." } }
    override fun leer(b: ShortArray) = r.read(b, 0, b.size)
    override fun parar() { runCatching { r.stop() } }
    override fun cerrar() { runCatching { audio.unregisterAudioRecordingCallback(aviso) }; r.release() }
}
