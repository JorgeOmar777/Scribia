package com.typeflow.app.audio

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.os.Process
import android.util.Log
import com.typeflow.app.datos.Audio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.max

/**
 * Pasa grabaciones a texto dentro del teléfono: ni el sonido ni el texto salen de él.
 *
 * Escucha pedazos de menos de medio minuto, cortados donde hubo silencio, y va guardando lo que entiende. Si se interrumpe,
 * continúa desde ahí. Nunca completa ni adivina: lo que no se entendió no se escribe, y las palabras dudosas se señalan.
 */
internal class Transcriptor(private val alcance: CoroutineScope, private val audios: Audios, private val paquetes: Paquetes) {
    /** [texto] es lo que se lleva entendido. [falta]: segundos que quedan, o -1 si todavía no se sabe. */
    data class Estado(val audio: Long, val nombre: String, val hecho: Float, val texto: TextoConTiempos, val falta: Int = -1)

    private val _estado = MutableStateFlow<Estado?>(null)
    val estado: StateFlow<Estado?> = _estado
    /** Las que esperan su turno, con su idioma. */
    private val _cola = MutableStateFlow<List<Pair<Long, String>>>(emptyList())
    val cola: StateFlow<List<Pair<Long, String>>> = _cola
    var alTerminar: (Audio, String) -> Unit = { _, _ -> }
    private var tarea: Job? = null

    /** Con [continuar] sigue desde donde se quedó; si no, empieza de nuevo. */
    fun empezar(a: Audio, idioma: String, continuar: Boolean = false) {
        if (_estado.value?.audio == a.id || _cola.value.any { it.first == a.id }) return
        audios.idioma = idioma
        _cola.value += a.id to (idioma + if (continuar) "+" else "")
        if (tarea?.isActive != true) tarea = alcance.launch { atender() }
    }

    fun cancelar(id: Long) {
        if (_cola.value.any { it.first == id }) { _cola.value = _cola.value.filter { it.first != id }; return }
        if (_estado.value?.audio == id) { val t = tarea; tarea = null; t?.cancel(); alcance.launch { t?.join(); if (_cola.value.isNotEmpty() && tarea?.isActive != true) tarea = alcance.launch { atender() } } }
    }

    private suspend fun atender() {
        var oido: Oido? = null
        try {
            while (_cola.value.isNotEmpty()) {
                val (id, como) = _cola.value.first()
                _cola.value = _cola.value.drop(1)
                val a = audios.uno(id) ?: continue
                val idioma = como.removeSuffix("+")
                val desde = if (como.endsWith("+")) TextoConTiempos.deJson(a.transcripcion) else TextoConTiempos.VACIO
                _estado.value = Estado(id, a.nombre, desde.hasta.toFloat() / a.duracion.coerceAtLeast(1), desde)
                audios.estado(id, Transcrita.HACIENDO)
                try {
                    if (oido?.idioma != idioma) { oido?.close(); oido = null; oido = withContext(Dispatchers.Default) { Oido(idioma, paquetes.modelo(idioma), paquetes.letras(idioma)) } }
                    val (t, e) = withContext(Dispatchers.Default) { escuchar(a, oido!!, desde) }
                    audios.transcripcion(id, t, e, idioma)
                    alTerminar(a, e)
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { dejarAMedias(id, idioma) }
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "No se pudo transcribir", e)
                    dejarAMedias(id, idioma)
                    alTerminar(a, "error")
                }
            }
        } finally { _estado.value = null; oido?.close() }
    }

    private suspend fun dejarAMedias(id: Long, idioma: String) {
        val t = _estado.value?.takeIf { it.audio == id }?.texto ?: TextoConTiempos.VACIO
        if (t.hasta > 0) audios.transcripcion(id, t, Transcrita.A_MEDIAS, idioma) else audios.estado(id, if (audios.uno(id)?.texto.isNullOrEmpty()) Transcrita.NO else Transcrita.A_MEDIAS)
    }

    private suspend fun escuchar(a: Audio, oido: Oido, desde: TextoConTiempos): Pair<TextoConTiempos, String> = withContext(Dispatchers.Default) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        var t = desde
        var voz = 0f; var palabras = 0; var dudosas = 0
        val total = a.duracion.coerceAtLeast(1)
        val empezo = System.nanoTime(); var trabajo = 0L
        var guardado = System.nanoTime()
        Decodificador(audios.archivo(a), desde.hasta).use { d ->
            var b = FloatArray(LARGO + Voz.HZ * 8); var n = 0
            var t0 = -1L; var fin = false
            while (isActive) {
                while (!fin && n < LARGO) {
                    val y = d.leer()
                    if (y == null) { fin = true; break }
                    if (t0 < 0 && d.inicio >= 0) t0 = d.inicio
                    if (n + y.size > b.size) b = b.copyOf(n + y.size + Voz.HZ)
                    y.copyInto(b, n); n += y.size
                }
                if (n < Voz.HZ / 5) break
                val corte = if (fin && n <= LARGO) n else Cortes.tranquilo(b, n)
                val h = Cortes.voz(b, corte)
                // en silencio no hay nada que leer; con ruido parejo de fondo sí se intenta
                val l = if (h > 0.15f || Cortes.volumen(b, corte) > 0.012f) oido.leer(b, corte, max(0, t0)) else emptyList()
                voz += h; palabras += l.size; dudosas += l.count { it.seguridad < TextoConTiempos.DUDA }
                val ms = corte * 1000L / Voz.HZ
                t0 = max(0, t0) + ms; trabajo += ms
                t = t.mas(l, t0)
                b.copyInto(b, 0, corte, n); n -= corte
                val rapidez = trabajo / ((System.nanoTime() - empezo) / 1e6)
                _estado.value = Estado(a.id, a.nombre, (t0.toFloat() / total).coerceIn(0f, 1f), t, if (trabajo > 40_000) ((total - t0).coerceAtLeast(0) / rapidez / 1000).toInt() + 1 else -1)
                // cada tanto queda en el disco: si el teléfono se apaga no hay que volver a empezar
                if (System.nanoTime() - guardado > 15_000_000_000L) { audios.transcripcion(a.id, t, Transcrita.HACIENDO, oido.idioma); guardado = System.nanoTime() }
                if (fin && n == 0) break
            }
        }
        if (!isActive) throw CancellationException()
        val e = when {
            t.texto.isBlank() -> Transcrita.NADA
            (palabras > 0 && dudosas > palabras * 0.35f) || (voz > 20 && palabras * 60 / voz < 28) -> Transcrita.DUDOSA
            else -> Transcrita.LISTA
        }
        TextoConTiempos(t.texto, t.lugares, t.tiempos, t.dudas, 0) to e
    }

    private companion object { const val TAG = "TypeflowVoz"; const val LARGO = Voz.HZ * 30 }
}

/** Dónde cortar un sonido largo y cuánto de él es voz. */
internal object Cortes {
    private const val PASO = Voz.HZ / 50

    /** El punto más callado entre los 12 y los 28 segundos: ahí no se parte una palabra. */
    fun tranquilo(b: FloatArray, n: Int): Int {
        val v = FloatArray(n / PASO); Voz.volumen(b, n, PASO, v)
        val a = 12 * 50; val z = minOf(28 * 50, v.size - 6)
        if (z <= a) return n
        var mejor = z; var menor = Float.MAX_VALUE
        for (i in a until z) { var s = 0f; for (j in -5..5) s += v[(i + j).coerceIn(0, v.lastIndex)]; s *= 1f + 0.25f * (z - i) / (z - a); if (s < menor) { menor = s; mejor = i } }
        return mejor * PASO + PASO / 2
    }

    fun volumen(b: FloatArray, n: Int): Float { val v = FloatArray(1); return if (n < 1 || Voz.volumen(b, n, n, v) == 0) 0f else v[0] }

    /** Segundos en los que se oye algo más que el ruido de fondo. */
    fun voz(b: FloatArray, n: Int): Float {
        val p = Voz.HZ / 10; val v = FloatArray(n / p); if (v.isEmpty()) return 0f
        Voz.volumen(b, n, p, v)
        val fondo = v.sorted()[v.size / 10]
        return v.count { it > maxOf(0.0025f, fondo * 2.2f) } / 10f
    }
}

/** El modelo de un idioma, abierto. Recibe sonido y entrega palabras con su momento. */
internal class Oido(val idioma: String, modelo: File, private val letras: List<String>) : Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val sesion: OrtSession
    private val senal: String
    private val largo: String

    init {
        check(modelo.isFile) { "Falta el paquete de ese idioma." }
        val nucleos = Runtime.getRuntime().availableProcessors()
        sesion = OrtSession.SessionOptions().use { o -> o.setIntraOpNumThreads((nucleos / 2).coerceIn(2, 4)); env.createSession(modelo.path, o) }
        val e = sesion.inputInfo.mapValues { (it.value.info as TensorInfo).type }
        senal = e.entries.first { it.value == OnnxJavaType.FLOAT }.key
        largo = e.entries.first { it.value != OnnxJavaType.FLOAT }.key
    }

    fun leer(b: FloatArray, n: Int, inicio: Long): List<TextoConTiempos.Palabra> {
        val t = Voz.cuadros(n)
        val m = ByteBuffer.allocateDirect(t * Voz.BANDAS * 4).order(ByteOrder.nativeOrder())
        check(Voz.mel(b, 0, n, m) == t) { "No se pudo leer el sonido." }
        OnnxTensor.createTensor(env, m.asFloatBuffer(), longArrayOf(1, Voz.BANDAS.toLong(), t.toLong())).use { x ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(t.toLong())), longArrayOf(1)).use { k ->
                sesion.run(mapOf(senal to x, largo to k)).use { r ->
                    val s = r.get(0) as OnnxTensor
                    val f = s.info.shape
                    return palabras(s.floatBuffer.let { q -> FloatArray(q.remaining()).also { q.get(it) } }, f[1].toInt(), f[2].toInt(), n, inicio)
                }
            }
        }
    }

    /** La regla de CTC: la letra más probable de cada instante, sin repetidas ni vacíos. */
    private fun palabras(y: FloatArray, cuadros: Int, v: Int, muestras: Int, inicio: Long): List<TextoConTiempos.Palabra> {
        val cada = 80L                                       // milisegundos por instante
        val sale = ArrayList<TextoConTiempos.Palabra>()
        val s = StringBuilder(); var a = 0L; var z = 0L; var suma = 0f; var k = 0
        fun cerrar() { if (s.isNotEmpty()) sale += TextoConTiempos.Palabra(s.toString(), inicio + a, inicio + z + cada, suma / k); s.clear(); suma = 0f; k = 0 }
        var antes = v - 1
        for (i in 0 until cuadros) {
            var m = 0; val o = i * v
            for (j in 1 until v) if (y[o + j] > y[o + m]) m = j
            if (m != antes && m != v - 1 && m != 0) {        // el cero es «desconocido»: no se escribe
                val l = letras.getOrElse(m) { "" }
                if (l.startsWith("▁")) { cerrar(); a = i * cada }
                else if (s.isEmpty()) a = i * cada
                s.append(l.removePrefix("▁")); z = i * cada; suma += exp(y[o + m]); k++
            }
            antes = m
        }
        cerrar()
        return TextoConTiempos.asentar(sale.filter { it.ms <= inicio + muestras * 1000L / Voz.HZ })
    }

    override fun close() = sesion.close()
}
