package com.typeflow.app.motor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.chaquo.python.PyException
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.typeflow.app.lienzo.Nativo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Única puerta al motor de escritura (Python). Corre en su propio hilo, así que la pantalla nunca
 * espera por él, y las peticiones salen en orden. Nada de lo que pasa por aquí usa internet.
 */
internal object Motor {
    private const val TAG = "TypeflowMotor"
    private val hilo = Executors.newSingleThreadExecutor { Thread(null, it, "motor-escritura", 8L * 1024 * 1024) }.asCoroutineDispatcher()
    private lateinit var contexto: Context
    private var modulo: PyObject? = null

    /** Arranca Python en segundo plano; la primera hoja ya lo encuentra listo. */
    fun iniciar(context: Context) {
        contexto = context.applicationContext
        CoroutineScope(SupervisorJob() + hilo).launch {
            runCatching { api().callAttr("calentar") }.onFailure { Log.e(TAG, "No arrancó el motor", it) }
        }
    }

    private fun api(): PyObject = modulo ?: run {
        if (!Python.isStarted()) Python.start(AndroidPlatform(contexto))
        // el motor pinta con el mismo núcleo nativo que los lienzos: aquí recibe sus funciones
        Python.getInstance().getModule("typeflow_api").also { it.callAttr("conectar", Nativo.direcciones()); modulo = it }
    }

    suspend fun <T> usar(bloque: (PyObject) -> T): T = withContext(hilo) { bloque(api()) }

    suspend fun texto(funcion: String, vararg args: Any?): String = usar { it.callAttr(funcion, *args).toString() }
    suspend fun llamar(funcion: String, vararg args: Any?) = usar { it.callAttr(funcion, *args); Unit }
    suspend fun json(funcion: String, vararg args: Any?): JSONObject = usar { JSONObject(it.callAttr(funcion, *args).toString()) }

    suspend fun bytes(funcion: String, vararg args: Any?): ByteArray = usar { it.callAttr(funcion, *args).toJava(ByteArray::class.java) }

    /** Imagen que el motor devuelve ya comprimida (PNG o JPEG); null si no hay nada que mostrar. */
    suspend fun imagen(funcion: String, vararg args: Any?): Bitmap? {
        val b = bytes(funcion, *args)
        return if (b.isEmpty()) null else BitmapFactory.decodeByteArray(b, 0, b.size)
    }

    /** Píxeles sin comprimir de una zona de la hoja abierta en el editor. */
    suspend fun zona(pagina: Int, z: Zona): Bitmap? {
        if (z.ancho <= 0 || z.alto <= 0) return null
        val b = bytes("editor_pixeles", pagina, z.x0, z.y0, z.x1, z.y1)
        if (b.size != z.ancho * z.alto * 4) return null
        return Bitmap.createBitmap(z.ancho, z.alto, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(ByteBuffer.wrap(b)) }
    }
}

internal data class Zona(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val ancho get() = x1 - x0
    val alto get() = y1 - y0

    companion object {
        fun deJson(o: JSONObject, clave: String = "zona"): Zona? = o.optJSONArray(clave)?.let {
            Zona(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3))
        }
    }
}

/** El motor avisa por aquí cuántas páginas lleva. Lo llama Python: los nombres no deben cambiar. */
interface Avance {
    fun alAvanzar(pagina: Int, total: Int)
}

/** Mensaje para la persona: los errores del motor llegan como «ValueError: texto». */
internal fun mensajeDe(e: Throwable, siNoHay: String): String {
    val m = e.message?.trim().orEmpty()
    if (e is PyException) {
        val limpio = m.substringAfter(": ", m).lineSequence().firstOrNull().orEmpty().trim()
        val propio = m.startsWith("ValueError") || m.startsWith("FileNotFoundError") || m.startsWith("RuntimeError")
        return if (propio && limpio.isNotEmpty()) limpio else siNoHay
    }
    return if (m.isNotEmpty() && e is IllegalStateException) m else siNoHay
}

internal fun JSONArray?.textos(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
