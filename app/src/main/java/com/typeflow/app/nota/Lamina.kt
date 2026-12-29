package com.typeflow.app.nota

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.typeflow.app.lienzo.Nativo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Los píxeles de la hoja que se está viendo.
 *
 * Hay una superficie con la hoja entera y, cuando está ampliada, otra con solo lo que se ve, pintada a la resolución
 * de la pantalla: así nada se ve borroso de cerca. Se pinta fuera del hilo principal y solo lo que cambió. Un trazo
 * que se está haciendo se escribe directamente sobre la superficie a la vista, con el mismo material definitivo.
 */
internal class Lamina(private val pintor: Pintor, private val alcance: CoroutineScope, private val refrescar: () -> Unit) {
    var hoja: Hoja? = null
        private set
    var base: Mosaico? = null
        private set
    var fina: Mosaico? = null
        private set
    /** Lo que no se pinta porque se está moviendo en otra capa. */
    private var ocultos: Set<Long> = emptySet()
    private var debeBase: Rect? = null
    private var debeFina: Rect? = null
    private var trabajo: Job? = null
    private var afinando: Job? = null
    private var vivo: Vivo? = null
    private val esperando = ArrayList<() -> Unit>()
    /** Trazos que ya están pintados en una superficie porque ahí mismo se escribieron. */
    private val escritos = HashMap<Long, Mosaico>()

    /** Muestra otra hoja, o la misma con cambios. */
    fun mostrar(h: Hoja) {
        val antes = hoja
        if (antes === h) return
        hoja = h
        if (antes == null || antes.id != h.id || antes.papel.ancho != h.papel.ancho || antes.papel.alto != h.papel.alto) { empezar(h); return }
        val z = cambio(antes, h) ?: return
        val nuevo = h.elementos.lastOrNull()
        val s = nuevo?.let { escritos.remove(it.id) }
        // un trazo recién hecho ya está en la superficie donde se escribió, si nada de lo que hay queda por encima
        if (s != null && h.elementos.size == antes.elementos.size + 1 && h.enOrden().lastOrNull() === nuevo) ensuciar(z, menos = s) else ensuciar(z)
    }

    private fun empezar(h: Hoja) {
        cancelarVivo()
        trabajo?.cancel(); afinando?.cancel()
        fina = null; debeBase = null; debeFina = null; ocultos = emptySet(); escritos.clear()
        val k = min(1f, sqrt(4_600_000f / (h.papel.ancho * h.papel.alto)))
        val m = Mosaico((h.papel.ancho * k).roundToInt(), (h.papel.alto * k).roundToInt(), k, 0f, 0f)
        base = m
        trabajo = alcance.launch {
            pintarEntero(m, h) { refrescar() }
            trabajo = null
            if (hoja !== h) hoja?.let { x -> cambio(h, x)?.let { z -> m.zona(z).takeIf { !it.isEmpty }?.let { debeBase = debeBase?.apply { union(it) } ?: it } } }
            seguir()
        }
    }

    /** Pinta todos los cuadros, varios a la vez. Cada uno se entrega terminado. */
    private suspend fun pintarEntero(m: Mosaico, h: Hoja, listo: () -> Unit) = coroutineScope {
        val sin = ocultos
        for (j in 0 until m.filas) {
            (0 until m.columnas).map { i ->
                async(Dispatchers.Default) { val b = m.nuevoCuadro(i, j); pintor.pintar(b, h, m.k, m.tx, m.ty, i * Mosaico.LADO, j * Mosaico.LADO, omitir = sin); Triple(i, j, b) }
            }.awaitAll().forEach { (i, j, b) -> m.poner(i, j, b) }
            listo()
        }
    }

    /** Marca una zona de la hoja para volver a pintarla. */
    fun ensuciar(z: Marco, menos: Mosaico? = null) {
        base?.takeIf { it !== menos }?.let { m -> m.zona(z).takeIf { !it.isEmpty }?.let { debeBase = debeBase?.apply { union(it) } ?: it } }
        fina?.takeIf { it !== menos }?.let { m -> m.zona(z).takeIf { !it.isEmpty }?.let { debeFina = debeFina?.apply { union(it) } ?: it } }
        seguir()
    }

    private fun seguir() {
        if (trabajo?.isActive == true || vivo != null) return
        if (debeBase == null && debeFina == null) { alDia(); return }
        trabajo = alcance.launch {
            while (vivo == null) {
                val h = hoja ?: break
                // primero lo que se está viendo
                val enFina = debeFina != null && fina != null
                val m = (if (enFina) fina else base) ?: break
                val z = (if (enFina) debeFina else debeBase) ?: break
                if (enFina) debeFina = null else debeBase = null
                val sin = ocultos
                val b = withContext(Dispatchers.Default) { Bitmap.createBitmap(z.width(), z.height(), Bitmap.Config.ARGB_8888).also { pintor.pintar(it, h, m.k, m.tx, m.ty, z.left, z.top, omitir = sin) } }
                if (m !== fina && m !== base) continue
                // si mientras tanto cambió algo ahí, o se empezó a escribir, este pedazo ya no sirve
                val cambioAhi = hoja !== h && (hoja?.let { x -> cambio(h, x)?.let { Rect.intersects(m.zona(it), z) } } ?: false)
                if (cambioAhi || sin !== ocultos || vivo != null) { if (enFina) debeFina = debeFina?.apply { union(z) } ?: z else debeBase = debeBase?.apply { union(z) } ?: z; continue }
                m.pegar(b, z.left, z.top)
                refrescar()
            }
            trabajo = null
            if (vivo == null) { if (debeBase != null || debeFina != null) seguir() else alDia() }
        }
    }

    /** Corre [f] cuando todo lo pendiente ya se vea en la pantalla. */
    fun cuandoEsteAlDia(f: () -> Unit) { if (trabajo?.isActive != true && debeBase == null && debeFina == null && vivo == null) f() else esperando += f }
    private fun alDia() { if (esperando.isNotEmpty()) { val l = esperando.toList(); esperando.clear(); l.forEach { it() } } }

    /** Deja de pintar (o vuelve a pintar) unos elementos, sin que la hoja cambie. */
    fun ocultar(ids: Set<Long>) {
        if (ids == ocultos) return
        val h = hoja ?: return
        val cambian = (ids - ocultos) + (ocultos - ids)
        ocultos = ids
        Marco.de(h.elementos.filter { it.id in cambian }.map { it.marco })?.let { ensuciar(it) }
    }

    // ------------------------------------------------------------ de cerca
    /** Prepara la superficie nítida de lo que se ve. (k, tx, ty): de la hoja a la pantalla. */
    fun afinar(ancho: Int, alto: Int, k: Float, tx: Float, ty: Float) {
        afinando?.cancel()
        val b = base ?: return
        if (ancho <= 0 || alto <= 0 || k <= b.k * 1.06f) { if (fina != null) { fina = null; debeFina = null; refrescar() }; return }
        val m = Mosaico(ancho, alto, k, (tx * 16).roundToInt() / 16f, (ty * 16).roundToInt() / 16f)
        afinando = alcance.launch {
            kotlinx.coroutines.delay(70)
            val h = hoja ?: return@launch
            pintarEntero(m, h) {}
            while (vivo != null) kotlinx.coroutines.delay(16)
            fina = m; debeFina = null
            refrescar()
            // lo que se haya escrito mientras se preparaba
            hoja?.takeIf { it !== h }?.let { x -> cambio(h, x)?.let { z -> debeFina = m.zona(z).takeIf { !it.isEmpty }; seguir() } }
        }
    }

    /** Si la superficie nítida corresponde exactamente a lo que se está viendo. */
    fun finaVale(k: Float, tx: Float, ty: Float): Boolean = fina?.let { it.k == k && kotlin.math.abs(it.tx - tx) < 0.07f && kotlin.math.abs(it.ty - ty) < 0.07f } ?: false

    fun dibujar(c: Canvas, k: Float, tx: Float, ty: Float) {
        val b = base ?: return
        val f = fina
        val vale = finaVale(k, tx, ty)
        if (!vale || f == null || !f.completo) { c.save(); c.translate(tx, ty); c.scale(k / b.k, k / b.k); b.dibujar(c, FILTRO); c.restore() }
        if (f != null) {
            c.save()
            if (vale) c.translate(tx - f.tx, ty - f.ty) else { val r = k / f.k; c.translate(tx - f.tx * r, ty - f.ty * r); c.scale(r, r) }
            f.dibujar(c, if (vale) null else FILTRO)
            c.restore()
        }
    }

    // ------------------------------------------------------------ el trazo que se está haciendo
    /** Escribe en la superficie a la vista. Los cuadros que toca se copian antes, para poder arrepentirse. */
    private inner class Vivo(val m: Mosaico, val punta: Long, val limpios: HashMap<Int, Bitmap> = HashMap())
    private val puntas = HashMap<Mosaico, Long>()
    private val caja = IntArray(4)

    fun empezarTrazo(perfil: FloatArray, semilla: Int, k: Float, tx: Float, ty: Float): Boolean {
        val h = hoja ?: return false
        val m = (if (finaVale(k, tx, ty)) fina else base)?.takeIf { it.completo } ?: return false
        if (!Nativo.listo() || perfil.size < 15) return false
        val p = puntas[m] ?: Nativo.vivoCrear(m.ancho, m.alto).also { if (it == 0L) return false; soltarPuntas(m); puntas[m] = it }
        Nativo.vivoEmpezar(p, m.k, m.tx, m.ty, perfil, h.grano, semilla)
        vivo = Vivo(m, p)
        return true
    }

    /** Agrega puntos (x, y, presión, grosor) en medidas de hoja. */
    fun seguirTrazo(puntos: FloatArray, desde: Int, n: Int) {
        val v = vivo ?: return
        Nativo.vivoPuntos(v.punta, puntos, desde, n)
        if (!Nativo.vivoPreparar(v.punta, caja)) return
        v.m.enZona(Rect(caja[0], caja[1], caja[2], caja[3])) { i, j ->
            val b = v.m.cuadro(i, j) ?: return@enZona
            val limpio = v.limpios.getOrPut(j * v.m.columnas + i) { b.copy(Bitmap.Config.ARGB_8888, true) }
            Nativo.vivoMezclar(v.punta, limpio, b, i * Mosaico.LADO, j * Mosaico.LADO)
        }
        refrescar()
    }

    /** El trazo queda escrito. [id]: el elemento con el que entró a la hoja. */
    fun terminarTrazo(id: Long) { vivo?.let { escritos[id] = it.m }; vivo = null; seguir() }

    /** Como si no se hubiera empezado. */
    fun cancelarVivo() {
        val v = vivo ?: return
        v.limpios.forEach { (n, b) -> v.m.cuadro(n % v.m.columnas, n / v.m.columnas)?.let { Canvas(it).drawBitmap(b, 0f, 0f, null) } }
        vivo = null
        refrescar()
        seguir()
    }

    val escribiendo get() = vivo != null

    private fun soltarPuntas(menos: Mosaico?) {
        // cada una ocupa tanto como la hoja: solo se guardan las de las superficies en uso
        puntas.keys.filter { it !== base && it !== fina && it !== menos }.forEach { Nativo.vivoSoltar(puntas.remove(it)!!) }
    }

    /** Dibuja al vuelo algo que se está poniendo o moviendo. El lienzo ya está en medidas de hoja. */
    fun boceto(c: Canvas, e: Elemento, escala: Float) = pintor.objeto(c, e, escala)

    fun cerrar() {
        trabajo?.cancel(); afinando?.cancel(); vivo = null
        puntas.values.forEach { Nativo.vivoSoltar(it) }
        puntas.clear(); base = null; fina = null; esperando.clear()
    }

    /** Lo elegido, solo y sobre transparente, para verlo moverse bajo el dedo. Mide lo que en la pantalla, sin pasarse de memoria. */
    suspend fun silueta(ids: Set<Long>, escala: Float): Silueta? {
        val h = hoja ?: return null
        val z = Marco.de(h.elementos.filter { it.id in ids }.map { it.marco })?.mas(10f) ?: return null
        val k = min(escala, 2000f / max(z.ancho, z.alto))
        val w = (z.ancho * k).roundToInt().coerceAtLeast(1); val a = (z.alto * k).roundToInt().coerceAtLeast(1)
        val b = withContext(Dispatchers.Default) { Bitmap.createBitmap(w, a, Bitmap.Config.ARGB_8888).also { pintor.pintar(it, h, k, -z.x0 * k, -z.y0 * k, papel = false, solo = ids) } }
        return Silueta(b, Matrix().apply { setScale(1 / k, 1 / k); postTranslate(z.x0, z.y0) })
    }

    /** [aHoja] lleva los píxeles de la imagen a su lugar en la hoja. */
    class Silueta(val imagen: Bitmap, val aHoja: Matrix)

    companion object { private val FILTRO = Paint(Paint.FILTER_BITMAP_FLAG) }
}
