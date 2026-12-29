package com.typeflow.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import com.typeflow.app.audio.Audios
import com.typeflow.app.audio.Grabadora
import com.typeflow.app.audio.Paquetes
import com.typeflow.app.audio.Reproductor
import com.typeflow.app.audio.Transcriptor
import com.typeflow.app.datos.Ajustes
import com.typeflow.app.datos.Base
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Colores
import com.typeflow.app.datos.Escaneos
import com.typeflow.app.datos.Exportar
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Fondos
import com.typeflow.app.datos.Respaldo
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.foto.Escaner
import com.typeflow.app.lienzo.Nativo
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.motor.Generador
import com.typeflow.app.motor.Motor
import com.typeflow.app.nota.Lector
import com.typeflow.app.nota.LectorEnTelefono
import com.typeflow.app.nota.Copiado
import com.typeflow.app.nota.Fuentes
import com.typeflow.app.nota.Pintor
import com.typeflow.app.nota.Plantillas
import com.typeflow.app.nota.Rasgo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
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

/**
 * Herramienta de escritura: un lápiz de grafito o una tinta. [perfil] son los quince números con los que el
 * núcleo nativo describe la punta; está vacío hasta que el motor termina de arrancar.
 */
internal class Tinta(val id: String, val nombre: String, val color: Int, val perfil: FloatArray = FloatArray(0)) {
    val esGrafito get() = id.startsWith("grafito:")
    /** Medio ancho de la huella con grosor 1, en píxeles de la hoja. */
    val radio get() = perfil.getOrElse(1) { 2.6f }

    /** La misma punta con otro color; solo tiene sentido en las tintas. */
    fun conColor(id: String, nombre: String, color: Int) = Tinta(id, nombre, color, if (perfil.isEmpty()) perfil else perfil.copyOf().also {
        it[2] = Color.red(color).toFloat(); it[3] = Color.green(color).toFloat(); it[4] = Color.blue(color).toFloat()
    })
}

/** Todo lo que vive mientras la app está abierta: datos, motor y catálogos. */
internal class Nucleo(private val app: Application) {
    val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val raiz = File(app.filesDir, "typeflow")
    private val base = Base.abrir(app)
    /** Para lo que solo hace falta un momento. Android puede vaciarla cuando quiera. */
    val temporal = File(app.cacheDir, "temporal").apply { mkdirs() }
    /** Muestras ya pintadas. La carpeta lleva la fecha de instalación: con otra versión del motor se pintan de nuevo. */
    private val vistas = File(app.cacheDir, "vistas/" + app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime)

    val ajustes = Ajustes(app)
    val tipografias = Tipografias(raiz)
    val fondos = Fondos(raiz)
    val escaneos = Escaneos(base.escaneos())
    val trabajos = Trabajos(raiz, base.trabajos(), tipografias, fondos, ajustes)
    val biblioteca = Biblioteca(base, trabajos, File(raiz, "audios"))
    val colores = Colores(base.colores(), alcance)
    val plantillas = Plantillas(raiz)
    val audios = Audios(raiz, base.audios(), base.trabajos(), ajustes)
    val grabadora = Grabadora(app, alcance, audios)
    val reproductor = Reproductor(app, alcance, audios)
    val paquetes = Paquetes(app, raiz, alcance)
    val transcriptor = Transcriptor(alcance, audios, paquetes)
    val exportar = Exportar(app, trabajos, ::tintaLista, ::tinta) { pintor(it) }
    /** Lee escritura a mano en el teléfono. */
    val lector: Lector by lazy { LectorEnTelefono() }
    val generador = Generador(alcance, trabajos, tipografias)
    val escaner = Escaner(alcance, escaneos)
    val respaldo = Respaldo(app, raiz, base, tipografias, fondos)
    private var letras: com.typeflow.app.foto.LetrasDeFotos? = null
    /** Las fotos que se están revisando para una tipografía. Al empezar con otra se suelta la anterior. */
    fun letrasDeFotos(perfil: String): com.typeflow.app.foto.LetrasDeFotos = letras?.takeIf { it.perfil == perfil } ?: run {
        letras?.limpiar()
        com.typeflow.app.foto.LetrasDeFotos(perfil, alcance, File(app.cacheDir, "letras_" + perfil)).also { letras = it }
    }

    private val _incluidas = MutableStateFlow(listOf("Ian", "Jorge"))
    val incluidas: StateFlow<List<String>> = _incluidas
    private val _tintas = MutableStateFlow(TINTAS)
    val tintas: StateFlow<List<Tinta>> = _tintas
    private val _error = MutableStateFlow<String?>(null)
    /** Falla al arrancar el motor: sin él no se puede escribir, así que se avisa en Inicio. */
    val errorMotor: StateFlow<String?> = _error

    private val _recuperadas = MutableStateFlow(0)
    /** Grabaciones que se rescataron al abrir. La pantalla lo avisa una vez. */
    val recuperadas: StateFlow<Int> = _recuperadas
    fun avisadas() { _recuperadas.value = 0 }

    /** Hace sonar una grabación por su número: la que se tocó en una hoja. */
    fun reproducir(id: Long, alFaltar: () -> Unit = {}) { alcance.launch { val a = audios.uno(id)?.takeIf { it.borrado == 0L }; if (a == null) alFaltar() else reproductor.alternar(a) } }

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
        alcance.launch { plantillas.cargar() }
        alcance.launch {
            runCatching {
                val c = Motor.json("catalogos_json")
                val f = c.getJSONArray("fondos")
                fondos.cargar((0 until f.length()).map { f.getJSONObject(it) }.map { Fondo(it.getString("id"), it.getString("nombre"), it.getJSONObject("fondo"), false) })
                val t = c.getJSONArray("tipografias")
                _incluidas.value = (0 until t.length()).map { t.getString(it) }
                _tintas.value = leerTintas(c)
            }.onFailure { _error.value = "No arrancó el motor de escritura. Cierra la app y vuelve a abrirla; si sigue igual, reinstálala." }
            runCatching { biblioteca.caducar() }
            trabajos.limpiar()
            runCatching { portadasAlDia() }
        }
        alcance.launch {
            // lo que se estaba grabando o transcribiendo si la app se cerró de golpe
            runCatching { grabadora.recuperar() }.getOrNull()?.let { if (it.isNotEmpty()) _recuperadas.value = it.size }
            runCatching { audios.ordenar(); audios.limpiar() }
        }
    }

    /** Si la app se cerró de golpe, lo escrito en una nota está a salvo pero su dibujo en la biblioteca se quedó atrás. */
    private suspend fun portadasAlDia() = withContext(Dispatchers.Default) {
        for (t in trabajos.notasCerradas()) runCatching {
            val c = com.typeflow.app.nota.CarpetaNota(trabajos.carpeta(t))
            c.portadaAtrasada()?.let { h ->
                tintaLista()
                c.ponerMiniatura(h.id, pintor(c.imagenes).miniatura(h, 420))
                c.miniatura(h.id).copyTo(c.portada, overwrite = true)
                trabajos.redibujado(t.id)
            }
        }
    }

    private fun leerTintas(c: JSONObject): List<Tinta> = listOf("grafitos", "tintas").flatMap { lista ->
        val a = c.getJSONArray(lista)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val k = o.getJSONArray("color")
            val p = o.getJSONArray("perfil")
            Tinta(o.getString("id"), o.getString("nombre"), Color.rgb(k.getInt(0), k.getInt(1), k.getInt(2)), FloatArray(p.length()) { j -> p.getDouble(j).toFloat() })
        }
    }

    /**
     * La herramienta de un identificador, también si es un color elegido por la persona («tinta:#1D8F6E») o un
     * resaltador («marcador:#FFE14D»), que solo existe en Free Notes.
     */
    fun tinta(id: String): Tinta {
        _tintas.value.firstOrNull { it.id == id }?.let { return it }
        val rgb = id.substringAfter('#', "").toIntOrNull(16)?.or(0xFF000000.toInt()) ?: return _tintas.value.first { it.id == "grafito:HB" }
        if (id.startsWith("marcador:")) return Tinta(id, "Resaltador", rgb, floatArrayOf(2f, 13f, Color.red(rgb).toFloat(), Color.green(rgb).toFloat(), Color.blue(rgb).toFloat(), 0.02f, 9f, 0.86f, 1f, 1f, 0f, 0f, 0f, 0f, 0f))
        return _tintas.value.first { it.id == "tinta:azul" }.conColor(id, id.substringAfter(':'), rgb)
    }

    /** Espera a que el motor haya entregado las puntas y el papel: antes no se puede pintar un trazo. */
    suspend fun tintaLista() {
        tintas.first { it.first().perfil.isNotEmpty() }
        if (!Nativo.listo()) Motor.usar { it.callAttr("calentar") }
        Rasgo.radioDe = { tinta(it).radio }
    }

    private val fuentes by lazy { Fuentes(ResourcesCompat.getFont(app, R.font.fira_sans_regular)!!, ResourcesCompat.getFont(app, R.font.fira_sans_semibold)!!) }
    fun pintor(imagenes: File) = Pintor(imagenes, fuentes) { tinta(it).perfil }
    /** Lo copiado en Free Notes, para pegarlo en cualquier hoja. */
    var copiado: Copiado? = null

    /** Imagen guardada en memoria, o pintada por el motor la primera vez. */
    suspend fun imagen(clave: String, pintar: suspend () -> Bitmap?): Bitmap? =
        imagenes.get(clave) ?: runCatching { pintar() }.getOrNull()?.also { imagenes.put(clave, it) }

    /** Una imagen que ya está en la memoria, sin esperar a nada. */
    fun yaVista(clave: String): Bitmap? = imagenes.get(clave)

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
        /** Mientras el motor arranca, los selectores ya muestran las opciones. */
        private val TINTAS = listOf(
            "2H" to 0xFF747579, "H" to 0xFF626367, "HB" to 0xFF505155, "B" to 0xFF434448, "2B" to 0xFF36373B, "3B" to 0xFF2F3033, "4B" to 0xFF28292C, "5B" to 0xFF222326, "6B" to 0xFF1C1D20
        ).map { (k, c) -> Tinta("grafito:$k", k, c.toInt()) } + Tinta("grafito:mecanico", "Lápiz mecánico", 0xFF4A4B4F.toInt()) + listOf(
            Triple("negro", "Negro", 0xFF1B1B1F), Triple("azul", "Azul", 0xFF1D3498), Triple("rojo", "Rojo", 0xFFC12028)
        ).map { (k, nombre, c) -> Tinta("tinta:$k", nombre, c.toInt()) }
    }
}
