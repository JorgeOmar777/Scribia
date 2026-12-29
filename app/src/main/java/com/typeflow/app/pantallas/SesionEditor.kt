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
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.Zona
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.motor.textos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/** Un documento abierto en el editor. Cada cambio vuelve a pintar solo el pedazo de hoja que tocó. */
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
    var vista: LienzoEditor? = null

    private val hojas = LinkedHashMap<Int, Bitmap>()
    /** Páginas cuyo archivo en el teléfono todavía no tiene lo que se ve en pantalla. */
    private val sinGuardar = HashSet<Int>()
    private var preparando: Job? = null
    private var numero = 0
    private val candado = Mutex()
    private var enFila = 0

    suspend fun abrir(pagina: Int) {
        try {
            val o = Motor.json("editor_abrir", n.trabajos.escena(trabajo).absolutePath)
            numero = o.optInt("sesion")
            ir(pagina.coerceIn(0, o.getInt("paginas") - 1))
        } catch (e: Throwable) {
            android.util.Log.e("TypeflowEditor", "No se pudo abrir", e)
            falla = mensajeDe(e, "No se pudo abrir la hoja para editarla.")
        } finally { ocupado = false }
    }

    fun cerrar() { val s = numero; n.alcance.launch { runCatching { Motor.usar { it.callAttr("editor_cerrar", s) } } } }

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

    /** Pide un cambio al motor, pinta lo que cambió y decide qué queda seleccionado. */
    fun operar(funcion: String, vararg args: Any?, queda: (JSONObject, EstadoHoja) -> Seleccion? = { _, _ -> sel }) = lanzar {
        val o = Motor.json(funcion, *args)
        val e = EstadoHoja.de(o.getJSONObject("estado"))
        if (e.pagina != estado?.pagina) { imagen = hojas[e.pagina] ?: cargar(e.pagina, e) }
        sinGuardar += e.pagina
        val b = imagen
        Zona.deJson(o)?.let { z ->
            val parche = Motor.zona(e.pagina, z)
            if (b != null && parche != null) Canvas(b).drawBitmap(parche, z.x0.toFloat(), z.y0.toFloat(), Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
        }
        estado = e
        elegir(queda(o, e)?.takeIf { e.existe(it) })
        vista?.invalidate()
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
    fun escalar(k: Float) { sel?.let { s -> operar("editor_escalar", estado?.pagina ?: 0, s.nivel, s.r, s.w, s.l, k) } }

    fun insertar(x: Float, y: Float, texto: String, calculo: Boolean) = operar("editor_insertar", estado?.pagina ?: 0, x, y, texto, calculo, "") { o, e ->
        val i = o.optInt("nuevo", -1)
        if (i < 0) null else { nivel = Nivel.RENGLON; Seleccion(Nivel.RENGLON, i).takeIf { e.existe(it) } }
    }

    fun insertarEn(r: Int, pos: Int, texto: String) = operar("editor_insertar_en", estado?.pagina ?: 0, r, pos, texto) { _, _ -> if (nivel == Nivel.RENGLON) Seleccion(nivel, r) else { nivel = Nivel.PALABRA; Seleccion(Nivel.PALABRA, r, pos) } }

    fun deshacer() = operar("editor_deshacer", estado?.pagina ?: 0)
    fun rehacer() = operar("editor_rehacer", estado?.pagina ?: 0)
    fun restablecer() = operar("editor_restablecer", estado?.pagina ?: 0)

    fun agregarHoja() = lanzar {
        val e = EstadoHoja.de(Motor.json("editor_pagina_nueva"))
        sinGuardar += e.pagina
        ir(e.pagina)
    }

    /** Escribe los cambios en el documento. Se llama desde fuera de la pantalla para que no se corte al salir. */
    suspend fun guardar() = candado.withLock {
        val r = Motor.json("editor_guardar")
        n.trabajos.editado(trabajo.id, r)
        sinGuardar.clear()
        estado?.let { e -> estado = EstadoHoja.de(Motor.json("editor_estado", e.pagina)) }
        Unit
    }

    suspend fun descartar() {
        val r = Motor.json("editor_descartar")
        if (r.has("paginas")) n.trabajos.editado(trabajo.id, r)
        sinGuardar.clear()
        hojas.clear()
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
