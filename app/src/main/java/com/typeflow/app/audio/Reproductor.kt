package com.typeflow.app.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import androidx.core.content.ContextCompat
import com.typeflow.app.datos.Audio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reproduce grabaciones, una a la vez. Vive fuera de las pantallas: se puede seguir escribiendo mientras suena. */
internal class Reproductor(private val contexto: Context, private val alcance: CoroutineScope, private val audios: Audios) {
    data class Estado(val audio: Long = 0, val nombre: String = "", val suena: Boolean = false, val ms: Long = 0, val total: Long = 0, val velocidad: Float = 1f, val volumen: Float = 1f)

    private val _estado = MutableStateFlow(Estado())
    val estado: StateFlow<Estado> = _estado
    var alFallar: (String) -> Unit = {}

    private var p: MediaPlayer? = null
    private var reloj: Job? = null
    /** Dónde se quedó cada una, para seguir oyéndola desde ahí. */
    private val quedo = HashMap<Long, Long>()
    private val sistema = contexto.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var volver = false
    private val voz = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val turno = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(voz).setOnAudioFocusChangeListener { c ->
        when (c) {
            AudioManager.AUDIOFOCUS_LOSS -> pausar()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (_estado.value.suena) { pausar(); volver = true }
            AudioManager.AUDIOFOCUS_GAIN -> if (volver) seguir()
        }
    }.build()
    /** Se desconectaron los audífonos: no debe empezar a oírse por la bocina en medio de la clase. */
    private val ruido = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = pausar() }
    private var oyendoRuido = false

    fun tocar(a: Audio, desde: Long? = null) {
        val e = _estado.value
        if (e.audio == a.id && p != null) { desde?.let { irA(it) }; seguir(); return }
        soltar()
        _estado.update { it.copy(audio = a.id, nombre = a.nombre, suena = false, ms = desde ?: quedo[a.id] ?: 0, total = a.duracion) }
        alcance.launch {
            val m = MediaPlayer()
            try {
                m.setAudioAttributes(voz)
                m.setDataSource(audios.archivo(a).path)
                withContext(Dispatchers.IO) { m.prepare() }
            } catch (x: Exception) {
                Log.e("TypeflowAudio", "No se pudo abrir", x); m.release()
                if (_estado.value.audio == a.id) _estado.value = Estado(velocidad = e.velocidad, volumen = e.volumen)
                alFallar("No se pudo abrir esa grabación. Puede que el archivo esté dañado.")
                return@launch
            }
            if (_estado.value.audio != a.id || p != null) { m.release(); return@launch }
            p = m
            m.setOnCompletionListener { parar(); quedo[a.id] = 0; _estado.update { it.copy(suena = false, ms = 0) }; m.seekTo(0) }
            val donde = _estado.value.ms.let { if (it > m.duration - 700) 0 else it }
            _estado.update { it.copy(total = m.duration.toLong(), ms = donde) }
            if (donde > 0) m.seekTo(donde, MediaPlayer.SEEK_CLOSEST)
            m.setVolume(e.volumen, e.volumen)
            seguir()
        }
    }

    fun alternar(a: Audio) { if (_estado.value.audio == a.id && _estado.value.suena) pausar() else tocar(a) }

    fun seguir() {
        val m = p ?: return
        volver = false
        if (sistema.requestAudioFocus(turno) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { alFallar("Otra app está usando el sonido."); return }
        val v = _estado.value.velocidad
        m.start()
        if (v != 1f || m.playbackParams.speed != v) runCatching { m.playbackParams = m.playbackParams.setSpeed(v) }
        if (!oyendoRuido) { ContextCompat.registerReceiver(contexto, ruido, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED); oyendoRuido = true }
        _estado.update { it.copy(suena = true) }
        ServicioAudio.acompanar(contexto)
        reloj?.cancel()
        reloj = alcance.launch { while (isActive) { runCatching { val x = m.currentPosition.toLong(); _estado.update { it.copy(ms = x) } }; delay(60) } }
    }

    fun pausar() {
        volver = false
        if (!_estado.value.suena) return
        runCatching { p?.pause() }
        parar()
        _estado.update { e -> quedo[e.audio] = e.ms; e.copy(suena = false) }
    }

    fun irA(ms: Long) {
        val e = _estado.value
        val x = ms.coerceIn(0, e.total)
        p?.seekTo(x, MediaPlayer.SEEK_CLOSEST)
        quedo[e.audio] = x
        _estado.update { it.copy(ms = x) }
    }
    fun saltar(d: Long) = irA(_estado.value.ms + d)
    /** Se calla y vuelve al principio; pausar, en cambio, se queda donde va. */
    fun detener() { pausar(); irA(0) }
    fun velocidad(v: Float) { _estado.update { it.copy(velocidad = v) }; if (_estado.value.suena) runCatching { p?.let { it.playbackParams = it.playbackParams.setSpeed(v) } } }
    fun volumen(v: Float) { _estado.update { it.copy(volumen = v) }; runCatching { p?.setVolume(v, v) } }

    private fun parar() {
        reloj?.cancel(); reloj = null
        if (oyendoRuido) { runCatching { contexto.unregisterReceiver(ruido) }; oyendoRuido = false }
        sistema.abandonAudioFocusRequest(turno)
    }

    /** Suelta el archivo. Antes de eliminar una grabación, por ejemplo. */
    fun soltar(id: Long = _estado.value.audio) {
        if (id != _estado.value.audio) return
        pausar(); parar()
        p?.release(); p = null
        _estado.update { Estado(velocidad = it.velocidad, volumen = it.volumen) }
    }
}
