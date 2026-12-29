package com.typeflow.app.nota

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.motor.textos
import com.typeflow.app.ui.Avisador
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Lo último que se copió en una nota. Vive mientras la app está abierta y sirve también para pegar en otra. */
internal class Copiado(val elementos: List<Elemento>, val imagenes: File)

/**
 * Una nota abierta: lo que tiene, lo que se le puede hacer y su guardado.
 *
 * Cada cambio produce una nota nueva y guarda la anterior para deshacer. Se guarda sola medio segundo después de
 * dejar de escribir, y cada pocos segundos si no se deja de escribir.
 */
internal class SesionNota(private val n: Nucleo, val id: Long, private val avisar: Avisador) {
    enum class Guardado { Listo, Pendiente, Guardando, Falla }

    var trabajo by mutableStateOf<Trabajo?>(null); private set
    var nota by mutableStateOf<Nota?>(null); private set
    var indice by mutableIntStateOf(0); private set
    var seleccion by mutableStateOf<Set<Long>>(emptySet()); private set
    var guardado by mutableStateOf(Guardado.Listo); private set
    var falla by mutableStateOf<String?>(null); private set
    var capaActiva by mutableIntStateOf(1); private set
    var puedeDeshacer by mutableStateOf(false); private set
    var puedeRehacer by mutableStateOf(false); private set
    /** Figura que se podría poner en lugar de lo recién dibujado. */
    var propuesta by mutableStateOf<Oferta?>(null); private set
    var ocupado by mutableStateOf<String?>(null); private set

    lateinit var carpeta: CarpetaNota; private set
    lateinit var pintor: Pintor; private set
    val hoja: Hoja? get() = nota?.hojas?.getOrNull(indice)
    val elegidos: List<Elemento> get() = hoja?.elementos?.filter { it.id in seleccion }.orEmpty()

    private var siguiente = 1L
    fun nuevoId(): Long = siguiente++
    private var tuvoAlgo = false
    private var cerrada = false

    // ------------------------------------------------------------ abrir
    suspend fun abrir() {
        try {
            val t = checkNotNull(n.trabajos.uno(id)) { "Esta nota ya no existe." }
            trabajo = t
            n.tintaLista()
            carpeta = CarpetaNota(n.trabajos.carpeta(t))
            pintor = n.pintor(carpeta.imagenes)
            val x = withContext(Dispatchers.IO) { if (carpeta.existe) carpeta.leer().also { carpeta.limpiar(it) } else null }
                ?: if (n.trabajos.escena(t).isFile) convertir(t) else Nota(listOf(Hoja(CarpetaNota.nuevoId(), n.ajustes.papelNota, grano = Random.nextInt(1, 1_000_000))))
            siguiente = (x.hojas.flatMap { h -> h.elementos.flatMap { listOf(it.id, it.grupo) } }.maxOrNull() ?: 0L) + 1
            tuvoAlgo = !x.vacia
            nota = x
            capaActiva = x.hojas[0].capas.last().id
            if (carpeta.danadas > 0) avisar("Una hoja estaba dañada y se recuperó su versión anterior")
            n.trabajos.abierto(id)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
            Log.e(TAG, "No se abrió la nota", e)
            falla = mensajeDe(e, "No se pudo abrir la nota.")
        }
    }

    /** Una nota de versiones anteriores: mismas hojas y mismos trazos. El archivo de antes se conserva. */
    private suspend fun convertir(t: Trabajo): Nota {
        ocupado = "Preparando la nota"
        try {
            return Nota(CarpetaNota.convertir(n.trabajos.escena(t).absolutePath, carpeta.imagenes)).also { x -> withContext(Dispatchers.IO) { carpeta.guardar(x) } }
        } finally { ocupado = null }
    }

    // ------------------------------------------------------------ cambiar, deshacer
    private class Paso(val nota: Nota, val indice: Int, val seleccion: Set<Long>, val capa: Int)
    private val atras = ArrayDeque<Paso>()
    private val adelante = ArrayDeque<Paso>()
    private var grupo: Any? = null

    /** Un paso más. Los cambios seguidos con el mismo [g] (un gesto, un deslizador) se deshacen juntos. */
    fun cambiar(nueva: Nota, g: Any? = null, elegir: Set<Long>? = null, irA: Int = indice) {
        val antes = nota ?: return
        if (nueva !== antes) {
            if (g == null || g != grupo) { atras.addLast(Paso(antes, indice, seleccion, capaActiva)); if (atras.size > 120) atras.removeFirst() }
            grupo = g
            adelante.clear()
            nota = nueva
            if (!nueva.vacia) tuvoAlgo = true
            programar()
        }
        indice = irA.coerceIn(0, nueva.hojas.lastIndex)
        elegir?.let { seleccion = it } ?: run { val ids = hoja?.elementos?.map { it.id }?.toSet().orEmpty(); if (!ids.containsAll(seleccion)) seleccion = seleccion intersect ids }
        acomodarCapa()
        marcar()
    }
    private fun enHoja(g: Any? = null, elegir: Set<Long>? = null, f: (Hoja) -> Hoja) { val x = nota ?: return; val h = hoja ?: return; val k = f(h); if (k !== h) cambiar(x.con(k), g, elegir) else elegir?.let { seleccion = it } }

    private fun acomodarCapa() { hoja?.let { h -> if (h.capas.none { it.id == capaActiva }) capaActiva = h.capas.last().id } }
    private fun marcar() { puedeDeshacer = atras.isNotEmpty(); puedeRehacer = adelante.isNotEmpty() }

    fun deshacer() = saltar(atras, adelante)
    fun rehacer() = saltar(adelante, atras)
    private fun saltar(de: ArrayDeque<Paso>, a: ArrayDeque<Paso>) {
        val x = nota ?: return
        val p = de.removeLastOrNull() ?: return
        a.addLast(Paso(x, indice, seleccion, capaActiva))
        propuesta = null; grupo = null
        nota = p.nota
        // se muestra la hoja donde estuvo el cambio
        val distinta = p.nota.hojas.indexOfFirst { h -> x.hoja(h.id) !== h }
        indice = (if (distinta >= 0) distinta else p.indice).coerceIn(0, p.nota.hojas.lastIndex)
        val ids = hoja!!.elementos.map { it.id }.toSet()
        seleccion = p.seleccion intersect ids
        capaActiva = p.capa
        acomodarCapa(); marcar(); programar()
    }

    // ------------------------------------------------------------ guardar
    private val candado = Mutex()
    private var tarea: Job? = null
    private var desde = 0L

    private fun programar() {
        if (cerrada) return
        val ahora = System.currentTimeMillis()
        if (guardado != Guardado.Pendiente) desde = ahora
        guardado = Guardado.Pendiente
        tarea?.cancel()
        // aunque no se deje de escribir, cada cuatro segundos queda una versión en el disco
        tarea = n.alcance.launch { delay(if (ahora - desde > 4000) 0 else 550); guardar() }
    }

    /** Escribe lo que falte y espera a que termine. */
    suspend fun guardar() = candado.withLock {
        val x = nota ?: return@withLock
        // una nota que nunca tuvo nada, ni un nombre, no llega a existir en el disco
        if (!tuvoAlgo && !carpeta.existe && x.hojas.size == 1 && trabajo?.let { !it.esLibreta && it.titulo == Trabajos.SIN_TITULO } == true && !conAudio()) { guardado = Guardado.Listo; return@withLock }
        guardado = Guardado.Guardando
        try {
            val hubo = withContext(Dispatchers.IO) { carpeta.guardar(x) }
            if (hubo) n.trabajos.anotar(id, x.hojas.size, x.texto)
            guardado = if (nota === x) Guardado.Listo else Guardado.Pendiente
        } catch (e: Throwable) {
            Log.e(TAG, "No se guardó la nota", e)
            guardado = Guardado.Falla
            avisar("No se pudo guardar. Revisa si queda espacio en el teléfono.")
        }
    }

    /** Tiene grabaciones, o se está haciendo una ahora mismo: entonces no está vacía aunque no se haya escrito nada. */
    private suspend fun conAudio() = n.audios.cuantas(id) > 0 || n.grabadora.estado.value.let { it.fase != com.typeflow.app.audio.Grabadora.Fase.Nada && it.trabajoId == id }

    private val conMiniatura = HashMap<String, Hoja>()
    /** Rehace las miniaturas de las hojas que cambiaron. */
    suspend fun miniaturas() {
        val x = nota ?: return
        if (!carpeta.existe) return
        var portada = false
        for ((i, h) in x.hojas.withIndex()) {
            val f = carpeta.miniatura(h.id)
            if (conMiniatura[h.id] === h || (h.id !in conMiniatura && f.isFile && f.lastModified() > File(carpeta.raiz, CarpetaNota.INDICE).lastModified())) { conMiniatura[h.id] = h; continue }
            withContext(Dispatchers.Default) { escribirJpg(miniatura(h, 420), f) }
            conMiniatura[h.id] = h
            if (i == 0) portada = true
        }
        if (portada || !File(carpeta.raiz, "miniatura.jpg").isFile) {
            withContext(Dispatchers.IO) { carpeta.miniatura(x.hojas[0].id).takeIf { it.isFile }?.copyTo(File(carpeta.raiz, "miniatura.jpg"), overwrite = true) }
            n.trabajos.anotar(id, x.hojas.size, x.texto)
        }
    }
    fun miniatura(h: Hoja, ancho: Int): Bitmap { val k = ancho / h.papel.ancho; return Bitmap.createBitmap(ancho, (h.papel.alto * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { pintor.pintar(it, h, k) } }
    private fun escribirJpg(b: Bitmap, f: File) { val t = File(f.path + ".tmp"); t.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }; t.renameTo(f) }

    /** Al salir: guarda y pone al día las miniaturas. Una nota en la que no quedó nada no se queda en la biblioteca. */
    fun salir(sigueAbierta: Boolean) {
        tarea?.cancel()
        cerrada = true
        n.alcance.launch {
            if (nota == null) return@launch
            val x = nota!!
            val t = n.trabajos.uno(id) ?: return@launch
            if (x.vacia && x.hojas.size == 1 && !sigueAbierta && t.titulo == Trabajos.SIN_TITULO && !t.esLibreta && t.borrado == 0L && !conAudio()) {
                if (!tuvoAlgo) { n.trabajos.eliminar(id); return@launch }
                guardar(); miniaturas()
                n.biblioteca.aPapelera(listOf(com.typeflow.app.datos.Cosa.DeTrabajo(t)))
                avisar.con("La nota quedó vacía y se fue a la papelera", null, "Conservar") { n.alcance.launch { n.biblioteca.restaurar(com.typeflow.app.datos.Biblioteca.Eliminado.DeTrabajo(t)) } }
                return@launch
            }
            guardar(); runCatching { miniaturas() }
        }
    }

    // ------------------------------------------------------------ escribir y borrar
    private var ultimaRecta: Pair<Long, Formas.Recta>? = null

    /** Guarda un trazo. Devuelve su número, o null si la capa no admite cambios. */
    fun escribir(puntos: FloatArray, semilla: Int, util: String, grosor: Float, formas: Boolean): Long? {
        val h = hoja ?: return null
        val capa = h.capa(capaActiva) ?: return null
        if (capa.bloqueada || !capa.visible) { avisar(if (capa.bloqueada) "La capa «${capa.nombre}» está bloqueada" else "La capa «${capa.nombre}» está oculta"); return null }
        val r = Rasgo(nuevoId(), capaActiva, util, grosor, semilla, puntos)
        enHoja { it.copy(elementos = it.elementos + r) }
        propuesta = null
        if (formas && !util.startsWith("marcador:")) {
            val junto = ultimaRecta?.let { (idPalo, palo) -> Formas.conPunta(palo, puntos)?.let { Oferta(setOf(idPalo, r.id), it) } }
            val f = junto ?: Formas.reconocer(puntos)?.let { Oferta(setOf(r.id), it) }
            ultimaRecta = (f?.forma as? Formas.Recta)?.takeIf { !it.flecha }?.let { r.id to it }
            propuesta = f?.let { conector(h, it) }
        }
        return r.id
    }

    /** Lo que se ofrece hacer con un trazo. [de] y [a]: los objetos que uniría, si es un conector. */
    class Oferta(val ids: Set<Long>, val forma: Formas.Propuesta, val de: Long = 0, val a: Long = 0) {
        val nombre get() = if (de != 0L && a != 0L) "conector" else forma.nombre
    }

    /** Una recta que va de un objeto a otro se ofrece como conector. */
    private fun conector(h: Hoja, o: Oferta): Oferta {
        val r = o.forma as? Formas.Recta ?: return o
        val cosas = h.elementos.filterIsInstance<Objeto>().filter { h.visible(it) }
        val de = cosas.lastOrNull { it.toca(r.x0, r.y0, 34f) }; val a = cosas.lastOrNull { it.toca(r.x1, r.y1, 34f) }
        return if (de != null && a != null && de.id != a.id) Oferta(o.ids, r, de.id, a.id) else o
    }

    fun aceptarPropuesta() {
        val o = propuesta ?: return
        propuesta = null; ultimaRecta = null
        enHoja { h ->
            val r = h.elementos.firstOrNull { it.id in o.ids } as? Rasgo ?: return@enHoja h
            val color = n.tinta(r.util).color; val grueso = max(3f, n.tinta(r.util).radio * 2f * r.grosor)
            val e: Elemento = when (val f = o.forma) {
                is Formas.Recta -> Linea(nuevoId(), r.capa, f.x0, f.y0, f.x1, f.y1, color, grueso, puntaFin = f.flecha, desde = o.de, hasta = o.a).let { l -> if (l.esConector) Conexiones.acomodar(l, h.elementos.first { it.id == o.de }, h.elementos.first { it.id == o.a }) else l }
                is Formas.Cerrada -> Figura(nuevoId(), r.capa, f.clase, f.x, f.y, f.ancho, f.alto, f.giro, color, grueso)
            }
            val i = h.elementos.indexOf(r)
            h.copy(elementos = h.elementos.filter { it.id !in o.ids }.toMutableList().apply { add(i.coerceAtMost(size), e) })
        }
    }
    fun rechazarPropuesta() { propuesta = null }

    fun borrar(ids: Set<Long>, g: Any) = enHoja(g) { h -> h.cambiar(ids.associateWith { null }) }
    fun borrarParte(ax: Float, ay: Float, bx: Float, by: Float, radio: Float, g: Any) = enHoja(g) { h ->
        var hubo = false
        val l = h.elementos.flatMap { e -> if (e is Rasgo && h.editable(e)) Goma.partir(e, ax, ay, bx, by, radio) { nuevoId() }?.also { hubo = true } ?: listOf(e) else listOf(e) }
        if (hubo) h.copy(elementos = l) else h
    }

    // ------------------------------------------------------------ lo elegido
    fun elegir(ids: Set<Long>) { seleccion = ids }
    fun elegirTodo() { hoja?.let { h -> seleccion = h.elementos.filter { h.editable(it) }.map { it.id }.toSet() } }
    fun mover(cambios: Map<Long, Elemento>) = enHoja { it.cambiar(cambios.mapValues { (_, e) -> if (e is Letrero) pintor.medir(e) else e }) }
    fun eliminarElegidos() = enHoja(elegir = emptySet()) { it.cambiar(seleccion.associateWith { null }) }

    /** Cambia de una vez lo elegido. Con [g], los cambios seguidos cuentan como uno. */
    fun editar(g: Any? = null, f: (Elemento) -> Elemento) = enHoja(g) { h -> h.cambiar(h.elementos.filter { it.id in seleccion }.associate { it.id to f(it) }) }

    fun copiar() { elegidos.takeIf { it.isNotEmpty() }?.let { n.copiado = Copiado(it, carpeta.imagenes); avisar(if (it.size == 1) "Copiado" else "${it.size} elementos copiados") } }
    fun cortar() { copiar(); eliminarElegidos() }
    fun duplicar() { val l = elegidos; if (l.isNotEmpty()) agregar(l, 36f, 36f) }

    /** Pega lo copiado en una nota o, si no hay, el texto o la imagen que haya en el portapapeles del teléfono. */
    suspend fun pegar(donde: Pair<Float, Float>, contexto: Context) {
        val c = n.copiado
        if (c != null) {
            val m = Marco.de(c.elementos.map { it.marco }) ?: return
            if (c.imagenes != carpeta.imagenes) withContext(Dispatchers.IO) { carpeta.imagenes.mkdirs(); c.elementos.filterIsInstance<Foto>().forEach { f -> val d = File(carpeta.imagenes, f.archivo); if (!d.isFile) File(c.imagenes, f.archivo).copyTo(d) } }
            // en la misma hoja, un poco corrido; en otra, donde estaba si cabe
            if (c.elementos.any { e -> hoja?.elementos?.any { it === e } == true }) agregar(c.elementos, 36f, 36f) else agregar(c.elementos, donde.first - m.cx, donde.second - m.cy)
            return
        }
        val clip = (contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }
        val item = clip?.getItemAt(0)
        when {
            item == null -> avisar("No hay nada copiado")
            item.uri != null && clip.description.hasMimeType("image/*") -> ponerFoto(contexto, item.uri, donde)
            clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || item.text != null -> ponerTexto(Letrero(0, 0, item.coerceToText(contexto).toString(), 0f, 0f, min(900f, (hoja?.papel?.ancho ?: 1700f) * 0.6f), 60f), donde)
            else -> avisar("Lo copiado no se puede poner en una nota")
        }
    }

    private fun agregar(l: List<Elemento>, dx: Float, dy: Float) {
        val numeros = l.associate { it.id to nuevoId() }
        val grupos = l.filter { it.grupo != 0L }.map { it.grupo }.distinct().associateWith { nuevoId() }
        val h = hoja ?: return
        val nuevos = l.map { e ->
            val x = e.mover(Afin.mover(dx, dy)).copia(id = numeros.getValue(e.id), capa = if (h.capa(e.capa)?.let { it.visible && !it.bloqueada } == true) e.capa else capaActiva, grupo = grupos[e.grupo] ?: 0)
            if (x is Linea && x.esConector) x.copy(desde = numeros[x.desde] ?: 0, hasta = numeros[x.hasta] ?: 0) else x
        }
        enHoja(elegir = nuevos.map { it.id }.toSet()) { it.copy(elementos = it.elementos + nuevos) }
    }

    fun alFrente() = enHoja { h -> val (a, b) = h.elementos.partition { it.id in seleccion }; h.copy(elementos = b + a) }
    fun alFondo() = enHoja { h -> val (a, b) = h.elementos.partition { it.id in seleccion }; h.copy(elementos = a + b) }
    fun agrupar() { val g = nuevoId(); editar { it.copia(grupo = g) } }
    fun desagrupar() = editar { it.copia(grupo = 0) }
    fun alinear(a: Alinear) { val m = a.mover(elegidos); if (m.isNotEmpty()) enHoja { h -> h.cambiar(h.elementos.filter { it.id in m }.associate { it.id to it.mover(m.getValue(it.id)) }) } }
    fun girar(grados: Float) { val m = Marco.de(elegidos.map { it.marco }) ?: return; editar { it.mover(Afin.girar(grados, m.cx, m.cy)) } }

    // ------------------------------------------------------------ insertar
    /** Agrega algo y lo deja elegido, listo para moverlo. */
    fun poner(e: Elemento) = enHoja(elegir = setOf(e.id)) { it.copy(elementos = it.elementos + e) }

    suspend fun ponerFoto(contexto: Context, uri: Uri, donde: Pair<Float, Float>) = ponerFoto(donde) {
        val ext = contexto.contentResolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "jpg"
        checkNotNull(contexto.contentResolver.openInputStream(uri)) { "No se pudo abrir esa imagen." } to ext
    }
    suspend fun ponerFoto(f: File, donde: Pair<Float, Float>) = ponerFoto(donde) { f.inputStream() to f.extension.ifEmpty { "jpg" } }

    /** La imagen se guarda tal cual, con toda su resolución. Si ya estaba en la nota se reutiliza el archivo. */
    private suspend fun ponerFoto(donde: Pair<Float, Float>, abrir: () -> Pair<InputStream, String>) {
        ocupado = "Agregando la imagen"
        try {
            val f = withContext(Dispatchers.IO) { val (s, ext) = abrir(); s.use { guardarImagen(it, ext) } }
            val (w, a) = checkNotNull(Pintor.Datos.de(f)) { "Ese archivo no es una imagen que se pueda abrir." }.visible
            val p = hoja?.papel ?: return
            val k = min(min(p.ancho * 0.62f / w, p.alto * 0.45f / a), 2.2f)
            poner(Foto(nuevoId(), capaActiva, f.name, donde.first - w * k / 2, donde.second - a * k / 2, w * k, a * k).dentroDe(p))
        } catch (e: Exception) { Log.e(TAG, "No entró la imagen", e); avisar(mensajeDe(e, "No se pudo agregar esa imagen.")) } finally { ocupado = null }
    }
    private fun guardarImagen(s: InputStream, ext: String): File {
        carpeta.imagenes.mkdirs()
        val t = File(carpeta.imagenes, "entrando.tmp")
        val d = MessageDigest.getInstance("SHA-1")
        t.outputStream().use { o -> val b = ByteArray(65536); while (true) { val k = s.read(b); if (k < 0) break; d.update(b, 0, k); o.write(b, 0, k) } }
        val f = File(carpeta.imagenes, d.digest().take(10).joinToString("") { "%02x".format(it) } + "." + ext.lowercase())
        if (f.isFile) t.delete() else check(t.renameTo(f)) { "No se pudo guardar la imagen." }
        return f
    }
    private fun Objeto.dentroDe(p: Papel): Objeto = con(x = x.coerceIn(0f, max(0f, p.ancho - ancho)), y = y.coerceIn(0f, max(0f, p.alto - alto)))

    /** Pone o cambia un texto. Con letra manuscrita, primero lo escribe el motor. Vacío: se quita. */
    suspend fun ponerTexto(l: Letrero, donde: Pair<Float, Float>? = null, elegir: Boolean = true) {
        if (l.texto.isBlank()) { if (l.id != 0L) enHoja(elegir = emptySet()) { it.cambiar(mapOf(l.id to null)) }; return }
        val base = if (donde != null) l.copy(x = donde.first, y = donde.second) else l
        // un texto nuevo se apoya en los renglones de la hoja, si los tiene; uno que ya estaba se queda donde lo pusieron
        val puesto = if (l.id == 0L) apoyado(base) else if (base.renglon > 0) apoyado(base, mover = false) else base
        val listo = if (l.manuscrito) escrito(puesto, l.id == 0L) ?: return else pintor.medir(puesto)
        val h = hoja ?: return
        if (l.id != 0L && h.elementos.any { it.id == l.id }) enHoja(elegir = if (elegir) setOf(l.id) else null) { it.cambiar(mapOf(l.id to listo)) }
        else { val id = nuevoId(); val x = listo.copy(id = id, capa = capaActiva).let { if (donde != null) it.dentroDe(h.papel) as Letrero else it }; enHoja(elegir = if (elegir) setOf(id) else null) { it.copy(elementos = it.elementos + x) } }
    }

    /**
     * En una hoja rayada, la separación entre renglones es la del papel (o el doble, si la letra es grande) y el primero
     * se asienta en la raya más cercana. En las demás hojas el texto queda libre.
     */
    fun apoyado(l: Letrero, mover: Boolean = true): Letrero {
        val p = hoja?.papel ?: return l
        if (p.patron != Patron.Rayas || p.imagen.isNotEmpty() || l.giro != 0f || l.calculo) return l.copy(renglon = 0f)
        val x = l.copy(renglon = p.paso * kotlin.math.ceil(l.tamano * 1.08f / p.paso).coerceAtLeast(1f))
        if (!mover || l.manuscrito) return x
        val base = pintor.composicion(x).getLineBaseline(0)
        return x.copy(y = p.superior + kotlin.math.round((l.y + base - p.superior) / p.paso) * p.paso - base - 4f)
    }

    /** Un texto largo, repartido en las hojas que hagan falta: en la actual si está vacía, y si no en hojas nuevas a continuación. */
    fun ponerTextoLargo(texto: String) {
        val x = nota ?: return; val h = hoja ?: return
        if (texto.isBlank()) return
        val p = h.papel; val oscuro = Pintor.oscuro(p.color)
        val l = apoyado(Letrero(0, capaActiva, texto.trim(), p.izquierdo + 26f, p.superior, (p.ancho - p.izquierdo - p.derecho - 46f).coerceAtLeast(300f), 60f, tamano = 40f, color = if (oscuro) 0xFFF3F4F6.toInt() else 0xFF24272D.toInt()))
        val c = pintor.composicion(l); val cabe = p.alto - p.inferior - l.y
        val partes = ArrayList<String>(); var i = 0
        while (i < c.lineCount) {
            var j = i
            while (j + 1 < c.lineCount && c.getLineBottom(j + 1) - c.getLineTop(i) <= cabe) j++
            l.texto.substring(c.getLineStart(i), c.getLineEnd(j)).trim('\n').takeIf { it.isNotBlank() }?.let { partes += it }
            i = j + 1
        }
        fun con(base: Hoja, t: String) = base.copy(elementos = base.elementos + pintor.medir(l.copy(id = nuevoId(), capa = if (base === h) capaActiva else base.capas.last().id, texto = t)))
        val libre = h.elementos.isEmpty()
        val puestas = partes.mapIndexed { k, t -> con(if (k == 0 && libre) h else nueva(p).copy(capas = h.capas), t) }
        val a = if (libre) indice else indice + 1
        cambiar(Nota(x.hojas.take(a) + puestas + x.hojas.drop(if (libre) a + 1 else a)), irA = a, elegir = emptySet())
        avisar(if (partes.size == 1) "El texto quedó en la hoja" else "El texto ocupó ${partes.size} hojas")
    }

    /**
     * Cambia escritura a mano por el texto que dice. Los renglones que llegan a la orilla son un mismo párrafo; los que
     * no, terminan ahí. Con [conservar] el texto se pone debajo y lo escrito se queda.
     */
    fun aTexto(renglones: List<Pair<List<Rasgo>, String>>, conservar: Boolean) {
        val h = hoja ?: return
        val z = Marco.de(renglones.flatMap { (r, _) -> r.map { it.marco } }) ?: return
        val marcos = renglones.map { (r, _) -> Marco.de(r.map { it.marco })!! }
        val texto = StringBuilder(renglones[0].second)
        for (i in 1 until renglones.size) texto.append(if (marcos[i - 1].x1 > z.x0 + z.ancho * 0.8f && marcos[i].x0 < z.x0 + z.ancho * 0.12f) ' ' else '\n').append(renglones[i].second)
        // la letra del texto se parece en tamaño a la que había: lo que hay de renglón a renglón, o el alto de uno solo
        val paso = if (marcos.size > 1) (marcos.last().cy - marcos.first().cy) / (marcos.size - 1) else marcos[0].alto * 1.35f
        val tamano = (paso / 1.42f).coerceIn(26f, 110f)
        val util = renglones[0].first[0].util
        val color = if (util.startsWith("marcador:")) 0xFF24272D.toInt() else n.tinta(util).let { if (it.esGrafito) 0xFF3A3D44.toInt() else it.color }
        val l = Letrero(0, capaActiva, texto.toString(), z.x0, if (conservar) z.y1 + 24f else z.y0, max(z.ancho * 1.12f, 320f).coerceAtMost(h.papel.ancho - z.x0 - 20f).coerceAtLeast(200f), z.alto, tamano = tamano, color = color)
        val listo = pintor.medir(apoyado(l))
        if (conservar) poner(listo.copy(id = nuevoId())) else reemplazar(renglones.flatMap { (r, _) -> r.map { it.id } }.toSet(), listo)
    }

    /** Una imagen de algunos elementos, sobre el color de su hoja. */
    suspend fun recorte(ids: Set<Long>, ancho: Int): Bitmap? = withContext(Dispatchers.Default) {
        val h = hoja ?: return@withContext null
        val z = Marco.de(h.elementos.filter { it.id in ids }.map { it.marco })?.mas(14f) ?: return@withContext null
        val k = min(ancho / z.ancho, 1.6f)
        Bitmap.createBitmap((z.ancho * k).toInt().coerceAtLeast(1), (z.alto * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { pintor.pintar(it, h, k, -z.x0 * k, -z.y0 * k, papel = false, solo = ids) }
    }

    /** El texto escrito a mano por el motor, con su letra y su punta. Con [asentar], su primer renglón cae en una raya de la hoja. */
    suspend fun escrito(l: Letrero, asentar: Boolean = false): Letrero? = try {
        val ref = com.typeflow.app.datos.RefTipografia.de(l.fuente)
        val o = Motor.json("letrero_json", com.typeflow.app.pantallas.refAJson(n, ref), l.texto, l.util.ifEmpty { "grafito:HB" }, l.ancho, l.tamano / 42f, l.calculo, l.renglon)
        val r = o.getJSONArray("rasgos")
        o.optJSONArray("faltan").textos().takeIf { it.isNotEmpty() }?.let { avisar("Esa letra no tiene: ${it.joinToString(" ")}") }
        val base = o.getDouble("base").toFloat(); val p = hoja?.papel
        val y = if (asentar && l.renglon > 0 && p != null) p.superior + kotlin.math.round((l.y + base - p.superior) / p.paso) * p.paso - base else l.y
        l.copy(y = y, ancho = max(l.ancho.takeIf { !l.calculo } ?: 0f, o.getDouble("ancho").toFloat()), alto = o.getDouble("alto").toFloat(), rasgos = List(r.length()) { i ->
            val x = r.getJSONObject(i)
            Rasgo(0, 0, l.util.ifEmpty { "grafito:HB" }, x.optDouble("grosor", 1.0).toFloat(), x.getInt("sem"), Archivo.puntos(x.getJSONArray("p")))
        })
    } catch (e: Exception) { Log.e(TAG, "No se escribió el texto", e); avisar(mensajeDe(e, "No se pudo escribir ese texto.")); null }

    /** Pone un texto en lugar de unos trazos, en un solo paso. */
    fun reemplazar(ids: Set<Long>, l: Letrero) { val id = nuevoId(); enHoja(elegir = setOf(id)) { h -> val i = h.elementos.indexOfFirst { it.id in ids }.coerceAtLeast(0); h.copy(elementos = h.elementos.filter { it.id !in ids }.toMutableList().apply { add(min(i, size), l.copia(id = id, capa = capaActiva)) }) } }

    // ------------------------------------------------------------ hojas
    fun irA(i: Int) { val x = nota ?: return; if (i in x.hojas.indices && i != indice) { indice = i; seleccion = emptySet(); propuesta = null; grupo = null; acomodarCapa() } }
    private fun nueva(p: Papel) = Hoja(CarpetaNota.nuevoId(), p, grano = Random.nextInt(1, 1_000_000))

    /** Hoja nueva después de la actual, del mismo papel. */
    fun agregarHoja(h: Hoja? = null) { val x = nota ?: return; val i = indice + 1; tuvoAlgo = true; cambiar(Nota(x.hojas.take(i) + (h ?: nueva(hoja!!.papel)) + x.hojas.drop(i)), irA = i, elegir = emptySet()) }
    fun duplicarHoja(i: Int) { val x = nota ?: return; val h = x.hojas[i]; cambiar(Nota(x.hojas.take(i + 1) + h.copy(id = CarpetaNota.nuevoId()) + x.hojas.drop(i + 1)), irA = i + 1, elegir = emptySet()) }
    fun quitarHoja(i: Int) { val x = nota ?: return; if (x.hojas.size == 1) { enHoja(elegir = emptySet()) { it.copy(elementos = emptyList()) }; return }; cambiar(Nota(x.hojas.filterIndexed { j, _ -> j != i }), irA = if (indice > i || indice == x.hojas.lastIndex) indice - 1 else indice, elegir = emptySet()) }
    fun moverHoja(de: Int, a: Int) { val x = nota ?: return; if (a !in x.hojas.indices || de == a) return; val actual = hoja?.id; val l = x.hojas.toMutableList(); l.add(a, l.removeAt(de)); cambiar(Nota(l), irA = l.indexOfFirst { it.id == actual }) }

    /** Cambia el papel de esta hoja o de todas. Se recuerda para la siguiente nota. */
    fun papel(p: Papel, todas: Boolean, g: Any? = null) {
        val x = nota ?: return
        n.ajustes.papelNota = p.copy(imagen = "")
        cambiar(if (todas) Nota(x.hojas.map { it.copy(papel = p) }) else x.con(hoja!!.copy(papel = p)), g)
    }
    suspend fun fondoDeFoto(f: File): String = withContext(Dispatchers.IO) { f.inputStream().use { guardarImagen(it, f.extension.ifEmpty { "jpg" }) }.name }

    /** Aplica una plantilla: en la hoja actual si está vacía, o en una nueva. */
    fun plantilla(h: Hoja) {
        val x = nota ?: return
        val i = siguiente
        val base = h.copy(id = CarpetaNota.nuevoId(), grano = Random.nextInt(1, 1_000_000), elementos = h.elementos.map { e ->
            val x = e.copia(id = e.id + i, grupo = if (e.grupo == 0L) 0L else e.grupo + i)
            if (x is Linea && x.esConector) x.copy(desde = if (x.desde == 0L) 0L else x.desde + i, hasta = if (x.hasta == 0L) 0L else x.hasta + i) else if (x is Letrero) pintor.medir(x) else x
        })
        siguiente = (base.elementos.maxOfOrNull { max(it.id, it.grupo) } ?: i) + 1
        tuvoAlgo = true
        if (hoja?.vacia == true) cambiar(Nota(x.hojas.map { if (it.id == hoja!!.id) base.copy(id = it.id) else it }), elegir = emptySet()) else agregarHoja(base)
        capaActiva = base.capas.lastOrNull { !it.bloqueada }?.id ?: base.capas.last().id
    }

    // ------------------------------------------------------------ capas y guías
    fun usarCapa(id: Int) { capaActiva = id }
    fun agregarCapa(nombre: String) { val h = hoja ?: return; val id = h.capas.maxOf { it.id } + 1; enHoja { it.copy(capas = it.capas + Capa(id, nombre)) }; capaActiva = id }
    fun cambiarCapa(c: Capa) { enHoja { h -> h.copy(capas = h.capas.map { if (it.id == c.id) c else it }) }; hoja?.let { h -> if (!c.visible || c.bloqueada) seleccion = seleccion.filter { i -> h.elementos.firstOrNull { it.id == i }?.capa != c.id }.toSet() } }
    fun moverCapa(id: Int, haciaArriba: Boolean) = enHoja { h -> val i = h.capas.indexOfFirst { it.id == id }; val j = if (haciaArriba) i + 1 else i - 1; if (j !in h.capas.indices) h else h.copy(capas = h.capas.toMutableList().apply { add(j, removeAt(i)) }) }
    fun quitarCapa(id: Int) = enHoja(elegir = emptySet()) { h -> if (h.capas.size == 1) h else h.copy(capas = h.capas.filter { it.id != id }, elementos = h.elementos.filter { it.capa != id }) }
    fun elegirCapa(id: Int) { hoja?.let { h -> seleccion = h.elementos.filter { it.capa == id && h.editable(it) }.map { it.id }.toSet() } }
    fun llevarACapa(id: Int) { editar { it.copia(capa = id) }; hoja?.capa(id)?.let { avisar("Pasó a la capa «${it.nombre}»") } }

    fun agregarGuia(g: Guia) = enHoja { it.copy(guias = it.guias + g) }
    fun moverGuia(i: Int, en: Float?) = enHoja { h -> if (i !in h.guias.indices) h else h.copy(guias = if (en == null) h.guias.filterIndexed { j, _ -> j != i } else h.guias.mapIndexed { j, g -> if (j == i) g.copy(en = en) else g }) }
    fun quitarGuias() = enHoja { it.copy(guias = emptyList()) }

    // ------------------------------------------------------------ la nota en la biblioteca
    suspend fun renombrar(t: String) { n.trabajos.renombrar(id, t); trabajo = n.trabajos.uno(id) }

    companion object { private const val TAG = "TypeflowNotas" }
}
