package com.typeflow.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.typeflow.app.datos.Ajustes
import com.typeflow.app.datos.Base
import com.typeflow.app.datos.Escaneos
import com.typeflow.app.datos.Exportar
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Fondos
import com.typeflow.app.datos.Respaldo
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.foto.Escaner
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.motor.Generador
import com.typeflow.app.motor.Motor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class TypeflowApp : Application() {
    internal lateinit var nucleo: Nucleo
        private set

    override fun onCreate() {
        super.onCreate()
        nucleo = Nucleo(this)
    }
}

/** Herramienta de escritura disponible: un lápiz de grafito o una tinta. */
internal data class Tinta(val id: String, val nombre: String, val color: Int) {
    val esGrafito get() = id.startsWith("grafito:")
}

/** Todo lo que vive mientras la app está abierta: datos, motor y catálogos. */
internal class Nucleo(app: Application) {
    val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val raiz = File(app.filesDir, "typeflow")
    private val base = Base.abrir(app)
    /** Muestras ya pintadas. La carpeta lleva la fecha de instalación: con otra versión del motor se pintan de nuevo. */
    private val vistas = File(app.cacheDir, "vistas/" + app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime)

    val ajustes = Ajustes(app)
    val tipografias = Tipografias(raiz)
    val fondos = Fondos(raiz)
    val escaneos = Escaneos(base.escaneos())
    val trabajos = Trabajos(raiz, base.trabajos(), tipografias, fondos, ajustes)
    val exportar = Exportar(app, trabajos)
    val generador = Generador(alcance, trabajos, tipografias)
    val escaner = Escaner(alcance, escaneos)
    val respaldo = Respaldo(app, raiz, base, tipografias, fondos)

    private val _incluidas = MutableStateFlow(listOf("Ian", "Jorge"))
    val incluidas: StateFlow<List<String>> = _incluidas
    private val _tintas = MutableStateFlow(TINTAS)
    val tintas: StateFlow<List<Tinta>> = _tintas
    private val _error = MutableStateFlow<String?>(null)
    /** Falla al arrancar el motor: sin él no se puede escribir, así que se avisa en Inicio. */
    val errorMotor: StateFlow<String?> = _error

    /** Imágenes que cuesta pintar y se repiten: muestras de tipografía y miniaturas de fondos. */
    private val imagenes = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    init {
        // hojas sueltas y modelos de lectura local de versiones anteriores, que ya no se usan
        File(app.filesDir, "typeflow/output").deleteRecursively()
        File(app.filesDir, "typeflow/htr").deleteRecursively()
        Motor.iniciar(app)
        alcance.launch(Dispatchers.IO) { ordenarVistas() }
        alcance.launch { tipografias.cargar() }
        alcance.launch { fondos.cargar() }
        alcance.launch {
            runCatching {
                val c = Motor.json("catalogos_json")
                val f = c.getJSONArray("fondos")
                fondos.cargar((0 until f.length()).map { f.getJSONObject(it) }.map { Fondo(it.getString("id"), it.getString("nombre"), it.getJSONObject("fondo"), false) })
                val t = c.getJSONArray("tipografias")
                _incluidas.value = (0 until t.length()).map { t.getString(it) }
                _tintas.value = leerTintas(c)
            }.onFailure { _error.value = "No arrancó el motor de escritura. Cierra la app y vuelve a abrirla; si sigue igual, reinstálala." }
            trabajos.limpiar()
        }
    }

    private fun leerTintas(c: JSONObject): List<Tinta> = listOf("grafitos" to "tono", "tintas" to "color").flatMap { (lista, color) ->
        val a = c.getJSONArray(lista)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val k = o.getJSONArray(color)
            Tinta(o.getString("id"), o.getString("nombre"), android.graphics.Color.rgb(k.getInt(0), k.getInt(1), k.getInt(2)))
        }
    }

    fun tinta(id: String): Tinta = _tintas.value.firstOrNull { it.id == id } ?: _tintas.value.first()

    /** Imagen guardada en memoria, o pintada por el motor la primera vez. */
    suspend fun imagen(clave: String, pintar: suspend () -> Bitmap?): Bitmap? =
        imagenes.get(clave) ?: runCatching { pintar() }.getOrNull()?.also { imagenes.put(clave, it) }

    /** Como [imagen], pero queda también en el teléfono: la próxima vez que se abra la app sale sin esperar al motor. */
    suspend fun imagenGuardada(clave: String, pintar: suspend () -> Bitmap?): Bitmap? = imagen(clave) {
        val f = File(vistas, MessageDigest.getInstance("SHA-1").digest(clave.toByteArray()).joinToString("") { "%02x".format(it) } + ".png")
        withContext(Dispatchers.IO) { if (f.isFile) BitmapFactory.decodeFile(f.path) else null } ?: pintar()?.also { b ->
            alcance.launch(Dispatchers.IO) {
                runCatching {
                    vistas.mkdirs()
                    val t = File(f.path + ".tmp")
                    t.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    t.renameTo(f)
                }
            }
        }
    }

    private fun ordenarVistas() {
        vistas.parentFile?.listFiles { f -> f != vistas }?.forEach { it.deleteRecursively() }
        val l = vistas.listFiles().orEmpty()
        if (l.size > 260) l.sortedBy { it.lastModified() }.take(l.size - 180).forEach { it.delete() }
    }

    // ------------------------------------------------------------ modelos de letra para practicar
    private val guias = HashMap<String, Map<String, List<Trazo>>>()

    /** Modelos de un estilo («molde», «cursiva» o «mate»), por signo y en unidades de guía. */
    suspend fun guias(estilo: String): Map<String, List<Trazo>> = guias[estilo] ?: run {
        val o = Motor.json("guias_json", estilo)
        o.keys().asSequence().associateWith { ch ->
            val a = o.getJSONArray(ch)
            (0 until a.length()).map { puntos(a.getJSONArray(it)) }
        }.also { guias[estilo] = it }
    }

    private val palabras = HashMap<String, Pair<List<Trazo>, Float>>()

    /** Una palabra en cursiva modelo y lo que mide, para escribirla encima. */
    suspend fun guiaPalabra(palabra: String): Pair<List<Trazo>, Float> = palabras[palabra] ?: run {
        val o = Motor.json("guia_texto_json", palabra)
        val a = o.getJSONArray("trazos")
        ((0 until a.length()).map { puntos(a.getJSONArray(it)) } to o.getDouble("ancho").toFloat()).also { palabras[palabra] = it }
    }

    private fun puntos(a: org.json.JSONArray): Trazo {
        val n = a.length() / 2
        return Trazo(FloatArray(n * 4) { k -> when (k % 4) { 0 -> a.getDouble(k / 4 * 2).toFloat(); 1 -> a.getDouble(k / 4 * 2 + 1).toFloat(); 2 -> -1f; else -> 0f } })
    }

    companion object {
        /** Mientras el motor arranca, el selector ya muestra las opciones. */
        private val TINTAS = listOf(
            Tinta("grafito:HB", "HB", 0xFF505155.toInt()), Tinta("grafito:B", "B", 0xFF434448.toInt()),
            Tinta("grafito:2B", "2B", 0xFF36373B.toInt()), Tinta("grafito:4B", "4B", 0xFF28292C.toInt()),
            Tinta("grafito:mecanico", "Lápiz mecánico", 0xFF4A4B4F.toInt()), Tinta("tinta:negro", "Negro", 0xFF1B1B1F.toInt()),
            Tinta("tinta:azul", "Azul", 0xFF1D3498.toInt()), Tinta("tinta:rojo", "Rojo", 0xFFC12028.toInt())
        )
    }
}
