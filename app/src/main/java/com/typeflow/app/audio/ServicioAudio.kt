package com.typeflow.app.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.typeflow.app.MainActivity
import com.typeflow.app.Nucleo
import com.typeflow.app.R
import com.typeflow.app.TypeflowApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Mantiene viva la app mientras graba, reproduce o transcribe, y lo dice en una notificación que siempre está a la vista:
 * nunca se graba sin que se note. En cuanto no hay nada de eso se quita.
 */
class ServicioAudio : Service() {
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val n: Nucleo get() = (application as TypeflowApp).nucleo
    private var tipo = -1

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            "pausar" -> n.grabadora.pausar()
            "seguir" -> n.grabadora.seguir()
            "terminar" -> n.grabadora.terminar()
            "callar" -> n.reproductor.pausar()
            "cancelar" -> { n.transcriptor.estado.value?.let { n.transcriptor.cancelar(it.audio) }; if (n.transcriptor.estado.value == null) n.paquetes.cancelar() }
        }
        mostrar(ahora() ?: Cosa(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, "TypeFlow", ""))
        if (ahora() == null) { quitar(); return START_NOT_STICKY }
        if (vigila == null) vigila = alcance.launch {
            combine(n.grabadora.estado, n.reproductor.estado, n.transcriptor.estado, n.paquetes.descarga) { _, _, _, _ -> ahora() }.collectLatest { c ->
                if (c == null) quitar() else mostrar(c)
            }
        }
        return START_NOT_STICKY
    }
    private var vigila: kotlinx.coroutines.Job? = null

    private data class Accion(val nombre: String, val clave: String)
    private data class Cosa(val tipo: Int, val titulo: String, val texto: String, val avance: Int = -1, val desde: Long = 0, val acciones: List<Accion> = emptyList())

    /** Lo que está pasando, por orden de importancia. */
    private fun ahora(): Cosa? {
        val g = n.grabadora.estado.value; val r = n.reproductor.estado.value; val t = n.transcriptor.estado.value; val d = n.paquetes.descarga.value
        return when {
            g.fase != Grabadora.Fase.Nada -> Cosa(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, when (g.fase) { Grabadora.Fase.Grabando -> "Grabando"; Grabadora.Fase.Pausada -> "Grabación en pausa, ${reloj(g.ms)}"; else -> "Guardando la grabación" }, if (g.callada) "Otra app está usando el micrófono: por ahora no se oye" else g.nombre,
                desde = if (g.fase == Grabadora.Fase.Grabando) System.currentTimeMillis() - g.ms else 0,
                acciones = if (!g.activa) emptyList() else listOf(if (g.fase == Grabadora.Fase.Pausada) Accion("Continuar", "seguir") else Accion("Pausar", "pausar"), Accion("Detener", "terminar"))
            )
            r.suena -> Cosa(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, r.nombre, "Reproduciendo", acciones = listOf(Accion("Pausar", "callar")))
            t != null -> Cosa(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, "Pasando a texto «${t.nombre}»", if (t.falta > 0) "Faltan unos ${falta(t.falta)}" else "Escuchando la grabación", (t.hecho * 100).toInt(), acciones = listOf(Accion("Detener", "cancelar")))
            d != null -> Cosa(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, "Descargando el paquete de voz", if (d.revisando) "Revisando que llegó bien" else "${d.hecho / 1_000_000} de ${d.total / 1_000_000} MB", if (d.total > 0) (d.hecho * 100 / d.total).toInt() else 0, acciones = listOf(Accion("Cancelar", "cancelar")))
            else -> null
        }
    }

    private var anterior: Cosa? = null
    private fun mostrar(c: Cosa) {
        // el reloj de la grabación avanza solo: no hace falta otra notificación en cada segundo
        val a = anterior
        if (a != null && a.copy(desde = 0) == c.copy(desde = 0) && tipo == c.tipo) return
        anterior = c
        val b = NotificationCompat.Builder(this, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(c.titulo).setContentText(c.texto).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        if (c.desde > 0) b.setUsesChronometer(true).setWhen(c.desde).setShowWhen(true) else b.setShowWhen(false)
        if (c.avance >= 0) b.setProgress(100, c.avance, false)
        c.acciones.forEach { b.addAction(0, it.nombre, PendingIntent.getService(this, it.clave.hashCode(), Intent(this, ServicioAudio::class.java).setAction(it.clave), PendingIntent.FLAG_IMMUTABLE)) }
        poner(b.build(), c.tipo)
    }

    private fun poner(x: Notification, nuevo: Int) {
        if (nuevo != tipo) { runCatching { ServiceCompat.startForeground(this, NUMERO, x, nuevo) }.onFailure { android.util.Log.w("TypeflowAudio", "Sin primer plano", it) }; tipo = nuevo }
        else (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NUMERO, x)
    }

    private fun quitar() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); tipo = -1; anterior = null; stopSelf() }

    override fun onCreate() {
        super.onCreate()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CANAL, "Grabación y audio", NotificationManager.IMPORTANCE_LOW).apply { description = "Se ve mientras se graba, se reproduce o se transcribe"; setShowBadge(false) })
    }
    /** Android limita las horas de este tipo de trabajo: se quita la notificación y se sigue mientras la app esté abierta. */
    override fun onTimeout(startId: Int, fgsType: Int) = quitar()
    override fun onDestroy() { alcance.cancel(); super.onDestroy() }

    companion object {
        private const val CANAL = "audio"
        private const val NUMERO = 7

        /** Se llama justo antes de empezar algo que debe seguir aunque se salga de la app. */
        fun acompanar(c: Context) { runCatching { ContextCompat.startForegroundService(c, Intent(c, ServicioAudio::class.java)) }.onFailure { android.util.Log.w("TypeflowAudio", "No se pudo mantener en segundo plano", it) } }
        internal fun falta(s: Int) = if (s < 90) "${(s + 9) / 10 * 10} segundos" else "${(s + 30) / 60} minutos"
    }
}
