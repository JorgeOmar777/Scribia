package com.typeflow.app.pantallas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Guardado
import com.typeflow.app.datos.Margenes
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.lienzo.LienzoTeclado
import com.typeflow.app.lienzo.VistaHoja
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.Zona
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.motor.textos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal object Nivel {
    const val RENGLON = "renglon"
    const val PALABRA = "palabra"
    const val LETRA = "letra"
}

internal data class Seleccion(val nivel: String, val r: Int, val w: Int = 0, val l: Int = 0)

internal class LetraE(val i: Int, val c: String, val q: FloatArray, val tinta: String)
internal class PalabraE(val i: Int, val t: String, val q: FloatArray, val letras: List<LetraE>)
internal class RenglonE(val i: Int, val t: String, val q: FloatArray, val clase: String, val encimado: Boolean, val palabras: List<PalabraE>)

/** Lo que hay en una hoja, tal como lo describe el motor. */
internal class EstadoHoja(
    val pagina: Int, val paginas: Int, val ancho: Int, val alto: Int, val tinta: String, val modo: String, val renglones: List<RenglonE>,
    val deshacer: Boolean, val rehacer: Boolean, val movidos: Boolean, val cambios: Boolean
) {
    fun renglon(s: Seleccion) = renglones.firstOrNull { it.i == s.r }
    fun palabra(s: Seleccion) = renglon(s)?.palabras?.firstOrNull { it.i == s.w }
    fun letra(s: Seleccion) = palabra(s)?.letras?.firstOrNull { it.i == s.l }

    fun marco(s: Seleccion): FloatArray? = when (s.nivel) {
        Nivel.RENGLON -> renglon(s)?.q
        Nivel.PALABRA -> palabra(s)?.q
        else -> letra(s)?.q
    }

    fun texto(s: Seleccion): String = when (s.nivel) {
        Nivel.RENGLON -> renglon(s)?.t
        Nivel.PALABRA -> palabra(s)?.t
        else -> letra(s)?.c
    }.orEmpty()

    fun existe(s: Seleccion) = marco(s) != null

    /** Lo que mide de alto una letra común en ese renglón, en píxeles de la hoja. */
    fun altoDeLetra(s: Seleccion): Float =
        renglon(s)?.palabras?.flatMap { it.letras }?.map { it.q[5] - it.q[1] }?.sorted()?.let { it.getOrNull(it.size / 2) } ?: 0f

    /** Lo que hay bajo el dedo en ese nivel; si no cayó justo encima, lo más cercano hasta [holgura]. */
    fun en(x: Float, y: Float, nivel: String, holgura: Float): Seleccion? {
        var mejor: Seleccion? = null
        var menor = Float.MAX_VALUE
        fun probar(q: FloatArray, s: Seleccion) {
            val x0 = minOf(q[0], q[6]); val x1 = maxOf(q[2], q[4]); val y0 = minOf(q[1], q[3]); val y1 = maxOf(q[5], q[7])
            val dx = maxOf(x0 - x, x - x1, 0f); val dy = maxOf(y0 - y, y - y1, 0f)
            if (dx > holgura || dy > holgura) return
            // dentro de varios marcos gana el más chico; fuera de todos, el más próximo
            val d = if (dx == 0f && dy == 0f) (x1 - x0) * (y1 - y0) * 1e-7f else 1f + dx * dx + dy * dy
            if (d < menor) { menor = d; mejor = s }
        }
        for (r in renglones) when (nivel) {
            Nivel.RENGLON -> probar(r.q, Seleccion(nivel, r.i))
            Nivel.PALABRA -> r.palabras.forEach { probar(it.q, Seleccion(nivel, r.i, it.i)) }
            else -> r.palabras.forEach { p -> p.letras.forEach { probar(it.q, Seleccion(nivel, r.i, p.i, it.i)) } }
        }
        return mejor
    }

    /** Renglón y lugar donde entraría una palabra en ese punto, o null si ahí no hay escritura. */
    fun hueco(x: Float, y: Float): Pair<Int, Int>? {
        val r = renglones.filter { it.clase == "texto" }.firstOrNull { r ->
            val y0 = minOf(r.q[1], r.q[3]); val y1 = maxOf(r.q[5], r.q[7])
            y in y0..y1 && x >= r.q[0] - 30 && x <= r.q[2] + 60
        } ?: return null
        val pos = r.palabras.count { (it.q[0] + it.q[2]) / 2 < x }
        return r.i to (r.palabras.getOrNull(pos)?.i ?: (r.palabras.lastOrNull()?.i?.plus(1) ?: 0))
    }

    companion object {
        fun de(o: JSONObject): EstadoHoja {
            val a = o.getJSONArray("renglones")
            return EstadoHoja(
                o.getInt("pagina"), o.getInt("paginas"), o.getInt("ancho"), o.getInt("alto"), o.getString("tinta"), o.optString("modo"),
                (0 until a.length()).map { renglon(a.getJSONObject(it)) }, o.getBoolean("deshacer"), o.getBoolean("rehacer"), o.optBoolean("movidos"), o.optBoolean("cambios")
            )
        }

        private fun renglon(o: JSONObject): RenglonE {
            val p = o.getJSONArray("p")
            return RenglonE(o.getInt("i"), o.getString("t"), marco(o), o.getString("k"), o.optBoolean("e"), (0 until p.length()).map { palabra(p.getJSONObject(it)) })
        }

        private fun palabra(o: JSONObject): PalabraE {
            val l = o.getJSONArray("l")
            return PalabraE(o.getInt("i"), o.getString("t"), marco(o), (0 until l.length()).map { k -> l.getJSONObject(k).let { LetraE(it.getInt("i"), it.getString("c"), marco(it), it.optString("t")) } })
        }

        private fun marco(o: JSONObject): FloatArray { val q: JSONArray = o.getJSONArray("q"); return FloatArray(8) { q.getDouble(it).toFloat() } }
    }
}

/** Dónde está el cursor del teclado, qué hay seleccionado y con qué se escribe. Las medidas son píxeles de la hoja. */
internal class Escritura(
    val pagina: Int, val paginas: Int,
    /** Arriba y abajo del cursor: x0, y0, x1, y1. */
    val cursor: FloatArray,
    /** Los tramos seleccionados: página y sus cuatro esquinas. */
    val seleccion: List<Pair<Int, FloatArray>>,
    /** La tipografía con la que se sigue escribiendo; vacío es la del documento. */
    val letra: String, val tamano: Float, val tinta: String, val deshacer: Boolean, val rehacer: Boolean,
    /** Lo que sigue empieza una frase. */
    val frase: Boolean, val vacio: Boolean,
    /** Cambia cada vez que el documento pasa a otra hoja o a otros márgenes. */
    val hoja: Int
) {
    companion object {
        fun de(o: JSONObject): Escritura {
            val s = o.getJSONArray("sel")
            return Escritura(
                o.getInt("p"), o.getInt("paginas"), floatArrayOf(o.getDouble("x0").toFloat(), o.getDouble("y0").toFloat(), o.getDouble("x1").toFloat(), o.getDouble("y1").toFloat()),
                (0 until s.length()).map { i -> s.getJSONArray(i).let { a -> a.getInt(0) to FloatArray(8) { k -> a.getDouble(k + 1).toFloat() } } },
                o.getString("tip"), o.getDouble("tam").toFloat(), o.getString("tinta"), o.getBoolean("deshacer"), o.getBoolean("rehacer"), o.getBoolean("frase"), o.getBoolean("vacio"), o.optInt("hoja")
            )
        }
    }
}

/** Un documento abierto en el editor. Cada cambio vuelve a pintar solo el pedazo de hoja que tocó, y se guarda solo. */
internal class SesionEditor(private val n: Nucleo, val trabajo: Trabajo, private val alcance: CoroutineScope, private val avisar: (String) -> Unit) {
    var estado by mutableStateOf<EstadoHoja?>(null)
        private set
    var imagen by mutableStateOf<Bitmap?>(null)
        private set
    var nivel by mutableStateOf(Nivel.PALABRA)
        private set
    var sel by mutableStateOf<Seleccion?>(null)
        private set
    var pieza by mutableStateOf<LienzoEditor.Pieza?>(null)
        private set
    var ocupado by mutableStateOf(true)
        private set
    var falla by mutableStateOf<String?>(null)
        private set
    var guardado by mutableStateOf(Guardado.Listo)
        private set
    /** Hay algo escrito en esta sesión que se puede descartar. */
    var cambios by mutableStateOf(false)
        private set
    /** El teclado está abierto. */
    var escritura by mutableStateOf<Escritura?>(null)
        private set
    /** Dónde se escribe en la hoja: izquierda, derecha y separación entre renglones. */
    var util by mutableStateOf<FloatArray?>(null)
        private set
    /** Mientras se ajustan los márgenes: por dónde pasan (izquierda, arriba, derecha, abajo), en píxeles de la hoja. */
    var guias by mutableStateOf<FloatArray?>(null)
    var vista: LienzoEditor? = null
    /** Cómo se estaba viendo la hoja: al abrir o guardar el teclado sigue igual. */
    var encuadre: android.graphics.Matrix? = null
    var hoja: LienzoTeclado? = null
    val deshacer get() = escritura?.deshacer ?: estado?.deshacer ?: false
    val rehacer get() = escritura?.rehacer ?: estado?.rehacer ?: false
    val pagina get() = escritura?.pagina ?: estado?.pagina ?: 0
    /** La página que está en la pantalla, que con el teclado abierto puede no ser la del cursor. */
    val viendo get() = estado?.pagina ?: 0
    val paginas get() = escritura?.paginas ?: estado?.paginas ?: 1

    private val hojas = LinkedHashMap<Int, Bitmap>()
    /** Páginas cuyo archivo en el teléfono todavía no tiene lo que se ve en pantalla. */
    private val sinGuardar = HashSet<Int>()
    private var preparando: Job? = null
    private var numero = 0
    private val candado = Mutex()
    private var enFila = 0
    private var espera: Job? = null
    private var contada = false
    private val ordenes = ArrayList<JSONArray>()
    /** Lo último que se escribió con el teclado. */
    var ultimaTecla = ""
        private set
    /** Se está formando un texto largo que se pegó: tarda lo suficiente para avisar. */
    var pegando by mutableStateOf(false)
        private set
    private var tecleando = false
    private val parche = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }

    init { n.trabajos.alAbrir(trabajo.id) }

    suspend fun abrir(pagina: Int, teclado: Boolean = false) {
        try {
            val o = Motor.json("editor_abrir", n.trabajos.escena(trabajo).absolutePath)
            numero = o.optInt("sesion")
            o.optJSONArray("atrasadas")?.let { a -> for (i in 0 until a.length()) sinGuardar += a.getInt(i); if (a.length() > 0) cambio(false) }
            if (teclado) candado.withLock { recibir(Motor.json("teclado_abrir")) } else ir(pagina.coerceIn(0, o.getInt("paginas") - 1))
        } catch (e: Throwable) {
            android.util.Log.e("TypeflowEditor", "No se pudo abrir", e)
            falla = mensajeDe(e, "No se pudo abrir la hoja para editarla.")
        } finally { ocupado = false }
    }

    fun cerrar() { n.trabajos.alCerrar(trabajo.id); val s = numero; n.alcance.launch { runCatching { Motor.usar { it.callAttr("editor_cerrar", s) } } } }

    private suspend fun ir(p: Int) {
        elegir(null)
        val e = EstadoHoja.de(Motor.json("editor_estado", p))
        imagen = hojas[p] ?: cargar(p, e)
        estado = e
    }

    private suspend fun cargar(p: Int, e: EstadoHoja): Bitmap {
        val guardada = if (p in sinGuardar) null else withContext(Dispatchers.IO) {
            n.trabajos.paginas(trabajo.copy(paginas = e.paginas)).getOrNull(p)?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 }) }
        }?.takeIf { it.width == e.ancho && it.height == e.alto && it.isMutable }
        val b = guardada ?: checkNotNull(Motor.zona(p, Zona(0, 0, e.ancho, e.alto))) { "No se pudo pintar la página." }
        // cada hoja ocupa unos 15 MB: basta con tener a mano las últimas tres
        while (hojas.size >= 3) hojas.remove(hojas.keys.first())
        hojas[p] = b
        return b
    }

    fun irA(p: Int) = lanzar { ir(p) }

    private var mirando: Job? = null
    /** Lo que se ve muy de cerca se vuelve a pintar a esa medida cuando la hoja se queda quieta. */
    fun deCerca(v: VistaHoja, r: android.graphics.RectF, ancho: Int) {
        mirando?.cancel()
        mirando = alcance.launch {
            // sin soltar el turno hasta ponerlo en la hoja: si entrara una tecla en medio, lo nuevo quedaría tapado por lo de antes
            candado.withLock {
                val p = estado?.pagina ?: return@withLock
                if (v !== vista && v !== hoja) return@withLock
                if (ordenes.isNotEmpty()) { v.pedirDeCerca(); return@withLock }
                val b = runCatching { Motor.imagen("editor_de_cerca", p, r.left.toDouble(), r.top.toDouble(), r.right.toDouble(), r.bottom.toDouble(), ancho) }.getOrNull() ?: return@withLock
                if (estado?.pagina == p) v.ponerDeCerca(b, r)
            }
        }
    }

    fun cambiarNivel(v: String) {
        if (v == nivel) return
        val s = sel
        nivel = v
        // al subir o bajar de nivel se conserva el lugar: de la letra a su palabra, de la palabra a su primera letra
        elegir(s?.let { Seleccion(v, it.r, it.w, estado?.palabra(it)?.letras?.firstOrNull()?.i ?: 0) }?.takeIf { estado?.existe(it) == true })
    }

    fun elegir(s: Seleccion?) {
        sel = s
        pieza = null
        preparando?.cancel()
        if (s == null) return
        val e = estado ?: return
        val p = e.pagina
        // una letra es demasiado chica para tocarla con la hoja completa a la vista: se acerca sola
        e.marco(s)?.let { q -> vista?.enfocar(q, if (s.nivel == Nivel.LETRA) e.altoDeLetra(s) else 0f, 26f) }
        preparando = alcance.launch {
            runCatching {
                val z = Zona.deJson(Motor.json("editor_zona_json", p, s.nivel, s.r, s.w, s.l)) ?: return@launch
                val silueta = Motor.imagen("editor_silueta", p, s.nivel, s.r, s.w, s.l) ?: return@launch
                val b = Motor.bytes("editor_hueco", p, s.nivel, s.r, s.w, s.l)
                if (b.size != z.ancho * z.alto * 4) return@launch
                val hueco = Bitmap.createBitmap(z.ancho, z.alto, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(b)) }
                if (sel == s) pieza = LienzoEditor.Pieza(z, silueta, hueco)
            }
        }
    }

    /** Vuelve a pintar un pedazo de una hoja que está a la vista o a mano. */
    private suspend fun repintar(p: Int, z: Zona) {
        sinGuardar += p
        val b = hojas[p] ?: return
        Motor.zona(p, z)?.let {
            Canvas(b).drawBitmap(it, z.x0.toFloat(), z.y0.toFloat(), parche)
            if (p == viendo) hoja?.parcharDeCerca(it, z.x0, z.y0)
        }
    }

    /** Pide un cambio al motor, pinta lo que cambió y decide qué queda seleccionado. */
    fun operar(funcion: String, vararg args: Any?, queda: (JSONObject, EstadoHoja) -> Seleccion? = { _, _ -> sel }) = lanzar {
        val o = Motor.json(funcion, *args)
        val e = EstadoHoja.de(o.getJSONObject("estado"))
        olvidarSobrantes(e.paginas)
        // deshacer algo que se hizo con el teclado puede cambiar varias hojas: las que no se ven se pintan al llegar a ellas
        o.optJSONArray("otras")?.let { a -> for (i in 0 until a.length()) { hojas.remove(a.getInt(i)); sinGuardar += a.getInt(i) } }
        // y la hoja misma puede haber regresado a otro tamaño
        hojas[e.pagina]?.let { if (it.width != e.ancho || it.height != e.alto) { hojas.remove(e.pagina); sinGuardar += e.pagina } }
        if (e.pagina != estado?.pagina || e.pagina !in hojas) imagen = hojas[e.pagina] ?: cargar(e.pagina, e)
        Zona.deJson(o)?.let { z -> repintar(e.pagina, z) }
        estado = e
        elegir(queda(o, e)?.takeIf { e.existe(it) })
        vista?.olvidarDeCerca()
        if (e.cambios) cambio()
        val faltan = o.optJSONArray("faltan").textos()
        if (faltan.isNotEmpty()) avisar("Tu letra no tiene: ${faltan.joinToString(" ")}")
        else if (o.optBoolean("desborda")) avisar("El renglón ya no cabe completo en la hoja. Acórtalo, achícalo o muévelo.")
    }

    fun mover(dx: Float, dy: Float, siguientes: Boolean = false, empujon: Boolean = false) {
        val s = sel ?: return
        operar("editor_mover", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l, dx, dy, siguientes, empujon)
    }

    fun reemplazar(texto: String) { sel?.let { s -> operar("editor_reemplazar", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l, texto) } }
    fun eliminar() { sel?.let { s -> operar("editor_eliminar", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l) { _, _ -> null } } }
    fun colorear(tinta: String) { sel?.let { s -> operar("editor_color", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l, tinta) } }
    /** Lo elegido se vuelve a escribir con otras versiones de sus letras. Lo demás no se toca. */
    fun regenerar() { sel?.let { s -> operar("editor_regenerar", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l) } }
    fun escalar(k: Float) { sel?.let { s -> operar("editor_escalar", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l, k) } }

    fun insertar(x: Float, y: Float, texto: String, calculo: Boolean) = operar("editor_insertar", estado?.pagina ?: 0, x, y, texto, calculo, "") { o, e ->
        val i = o.optInt("nuevo", -1)
        if (i < 0) null else { nivel = Nivel.RENGLON; Seleccion(Nivel.RENGLON, i).takeIf { e.existe(it) } }
    }

    fun insertarEn(r: Int, pos: Int, texto: String) = operar("editor_insertar_en", estado?.pagina ?: 0, r, pos, texto) { _, _ -> if (nivel == Nivel.RENGLON) Seleccion(nivel, r) else { nivel = Nivel.PALABRA; Seleccion(Nivel.PALABRA, r, pos) } }

    fun deshacer() { if (escritura != null) teclear("deshacer") else operar("editor_deshacer", estado?.pagina ?: 0) }
    fun rehacer() { if (escritura != null) teclear("rehacer") else operar("editor_rehacer", estado?.pagina ?: 0) }
    fun restablecer() = operar("editor_restablecer", estado?.pagina ?: 0)

    fun agregarHoja() = lanzar {
        val e = EstadoHoja.de(Motor.json("editor_pagina_nueva"))
        sinGuardar += e.pagina
        ir(e.pagina)
        cambio()
    }

    // ------------------------------------------------------------ teclado
    /** Abre el teclado con el cursor en ese punto de la hoja o, sin punto, después de lo último que se escribió. */
    fun abrirTeclado(x: Float = -1f, y: Float = -1f) = lanzar { elegir(null); recibir(Motor.json("teclado_abrir", pagina, x, y)) }

    /** Guarda el teclado y regresa a las otras herramientas sobre la misma hoja. */
    fun cerrarTeclado() = lanzar { soltarTeclado() }

    private suspend fun soltarTeclado() {
        val e = escritura ?: return
        Motor.usar { it.callAttr("teclado_cerrar") }
        ir(e.pagina)
        escritura = null
    }

    /**
     * Una orden del teclado: escribir, borrar, mover el cursor... Lo que se teclea mientras se pinta lo anterior se junta
     * y sale en el siguiente cuadro, así que escribir rápido nunca deja atrás a la hoja.
     */
    fun teclear(nombre: String, vararg args: Any?) {
        if (escritura == null) return
        val o = JSONArray().put(nombre).also { a -> args.forEach { a.put(it) } }
        // al arrastrar solo importa el último lugar del dedo
        if (nombre == "tocar") ordenes.lastOrNull()?.takeIf { it.getString(0) == "tocar" && it.optBoolean(4) == o.optBoolean(4) }?.let { ordenes.remove(it) }
        // al mover un control deslizante, también: cada orden dice cómo queda la hoja completa
        if (nombre == "hoja") ordenes.lastOrNull()?.takeIf { it.getString(0) == "hoja" }?.let { ordenes.remove(it) }
        if (nombre == "escribir") ultimaTecla = args[0] as String
        ordenes += o
        if (tecleando) return
        tecleando = true
        alcance.launch {
            try {
                while (ordenes.isNotEmpty()) candado.withLock {
                    val lote = JSONArray().also { l -> ordenes.forEach { l.put(it) } }
                    pegando = ordenes.any { it.getString(0) == "escribir" && it.getString(1).length > 400 }
                    val soloHoja = ordenes.all { it.getString(0) == "hoja" }
                    ordenes.clear()
                    recibir(Motor.json("teclado_hacer", lote.toString()), soloHoja)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                android.util.Log.e("TypeflowEditor", "Falló una tecla", e)
                ordenes.clear()
                avisar(mensajeDe(e, "No se pudo hacer ese cambio."))
            } finally { tecleando = false; pegando = false }
        }
    }

    /** Hay teclas que la hoja todavía no enseña: lo que se sabe del cursor es de antes de ellas. */
    val enCamino get() = tecleando || ordenes.isNotEmpty()

    /** El dedo puso el cursor, o lleva uno de los extremos de la selección. */
    fun tocar(x: Float, y: Float, extender: Boolean) = teclear("tocar", viendo, x.toDouble(), y.toDouble(), extender)

    /** Pinta lo que cambió. [aqui]: se sigue viendo la misma página aunque el cursor esté en otra, como al ajustar los márgenes. */
    private suspend fun recibir(o: JSONObject, aqui: Boolean = false) {
        val e = Escritura.de(o)
        olvidarSobrantes(e.paginas)
        val pagina = if (aqui && viendo < e.paginas) viendo else e.pagina
        val otraHoja = escritura?.let { it.hoja != e.hoja } == true
        val zonas = o.getJSONArray("zonas")
        for (i in 0 until zonas.length()) zonas.getJSONArray(i).let { z ->
            val p = z.getInt(0); val zona = Zona(z.getInt(1), z.getInt(2), z.getInt(3), z.getInt(4))
            // al cambiar el papel cambian todas las páginas: las que no se ven, o ya miden otra cosa, se pintan al llegar a ellas
            if (otraHoja && (p != pagina || hojas[p]?.let { it.width != zona.ancho || it.height != zona.alto } == true)) { sinGuardar += p; hojas.remove(p) } else repintar(p, zona)
        }
        if (estado?.pagina != pagina || estado?.paginas != e.paginas || pagina !in hojas) ir(pagina)
        o.optJSONArray("util")?.let { u -> FloatArray(3) { u.getDouble(it).toFloat() } }?.let { u -> if (util?.contentEquals(u) != true) util = u }
        escritura = e
        hoja?.invalidate()
        if (zonas.length() > 0) cambio()
        val faltan = o.optJSONArray("faltan").textos()
        if (faltan.isNotEmpty()) avisar("Esta letra no tiene: ${faltan.joinToString(" ")}")
    }

    /** Si el documento perdió hojas, las que se tenían a mano ya no son de nadie. */
    private fun olvidarSobrantes(paginas: Int) { hojas.keys.removeAll { it >= paginas }; sinGuardar.removeAll { it >= paginas } }

    /** Cómo se llama la letra con la que se está escribiendo. Vacío es la del documento. */
    fun nombreDeLetra(k: String): String = when {
        k.isEmpty() -> n.trabajos.letraDe(trabajo)
        k.startsWith("incluida:") -> Tipografias.nombreIncluida(k.removePrefix("incluida:"))
        else -> n.tipografias.buscar(k)?.nombre ?: "Otra letra"
    }

    suspend fun copiarSeleccion(): String = Motor.texto("teclado_copiar")

    /** Cambia la letra con la que se escribe, la de lo seleccionado o la de todo el documento. */
    fun ponerLetra(r: RefTipografia?, todo: Boolean) = alcance.launch {
        try { teclear("estilo", if (r == null) JSONObject().put("letra", "") else n.trabajos.letraParaEscribir(trabajo, r), todo) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { avisar(mensajeDe(e, "No se pudo usar esa tipografía.")) }
    }

    /** Con qué ajustes está el documento, y cómo es la hoja que tiene. */
    suspend fun ajustesDeLaHoja(): Pair<Estilo, JSONObject> {
        val o = Motor.json("teclado_hoja")
        val m = o.getJSONObject("margenes")
        fun mm(k: String, quita: Double = 0.0) = ((m.getDouble(k) - quita) / Trabajos.PX_MM).toFloat()
        return (o.optJSONObject("estilo")?.let { Estilo.deJson(it.toString()) } ?: n.trabajos.estiloDe(trabajo)).copy(
            margenes = if (o.getBoolean("propios")) Margenes(mm("izq"), mm("der"), mm("primera", 50.0), mm("inf")) else null,
            espaciado = o.getDouble("letras").toFloat(), espaciadoPalabras = o.getDouble("palabras").toFloat()
        ) to o.getJSONObject("fondo")
    }

    /** Otra hoja, otro tamaño u otros márgenes para lo que ya está escrito. Cada orden dice cómo queda todo. */
    fun ponerHoja(e: Estilo, hoja: JSONObject) = teclear(
        "hoja", JSONObject().put("fondo", hoja).put("margenes", e.margenes?.paraMotor() ?: JSONObject.NULL).put("letras", e.espaciado.toDouble()).put("palabras", e.espaciadoPalabras.toDouble()).put("estilo", e.aJson())
    )

    suspend fun hojaPara(e: Estilo, f: Fondo) = n.trabajos.hojaPara(trabajo, e, f)

    fun ponerTinta(t: String, todo: Boolean) = teclear("estilo", JSONObject().put("tinta", t), todo)
    fun ponerTamano(k: Float, todo: Boolean) = teclear("estilo", JSONObject().put("tam", k.toDouble()), todo)

    // ------------------------------------------------------------ guardar
    /** Algo cambió: se guarda solo en cuanto hay una pausa. */
    private fun cambio(descartable: Boolean = true) {
        guardado = Guardado.Pendiente
        if (descartable) cambios = true
        espera?.cancel()
        espera = alcance.launch { delay(1100); guardarRapido() }
    }

    /** Escribe la hoja en el teléfono sin volver a pintar las imágenes de las páginas; eso se hace al salir. */
    private suspend fun guardarRapido() = candado.withLock {
        if (guardado != Guardado.Pendiente) return@withLock
        guardado = Guardado.Guardando
        guardado = try {
            n.trabajos.escrito(trabajo.id, Motor.texto("editor_guardar_rapido"), paginas)
            if (guardado == Guardado.Guardando) Guardado.Listo else guardado
        } catch (e: kotlinx.coroutines.CancellationException) { guardado = Guardado.Pendiente; throw e } catch (e: Throwable) {
            android.util.Log.e("TypeflowEditor", "No se guardó", e)
            Guardado.Falla
        }
    }

    /** Deja el documento terminado: lo escrito y las imágenes de sus páginas. Se llama desde fuera de la pantalla para que no se corte al salir. */
    suspend fun guardar() {
        espera?.cancel()
        candado.withLock {
            if (sinGuardar.isEmpty() && guardado == Guardado.Listo) return@withLock
            guardado = Guardado.Guardando
            try {
                val r = Motor.json("editor_guardar")
                n.trabajos.editado(trabajo.id, r, contar = !contada && cambios)
                contada = contada || cambios
                sinGuardar.clear()
                guardado = Guardado.Listo
            } catch (e: Throwable) { guardado = Guardado.Falla; throw e }
        }
    }

    /** Un documento recién creado en el que no quedó nada escrito. */
    val sinNada get() = escritura?.vacio ?: (estado?.renglones?.isEmpty() == true && paginas == 1)

    suspend fun descartar() {
        espera?.cancel()
        candado.withLock {
            val r = Motor.json("editor_descartar")
            if (r.has("paginas")) n.trabajos.editado(trabajo.id, r, contar = false)
            sinGuardar.clear()
            hojas.clear()
            cambios = false
            guardado = Guardado.Listo
            escritura = null
            ir(0)
        }
    }

    /** Los cambios entran en fila: tocar rápido las flechas no pierde ninguno. */
    private fun lanzar(bloque: suspend () -> Unit) {
        enFila++
        ocupado = true
        alcance.launch {
            try { candado.withLock { bloque() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                android.util.Log.e("TypeflowEditor", "Falló un cambio", e)
                vista?.cancelarArrastre()
                avisar(mensajeDe(e, "No se pudo hacer ese cambio."))
            } finally { enFila--; ocupado = enFila > 0 }
        }
    }
}
