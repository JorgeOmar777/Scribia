package com.typeflow.app.lienzo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Una hoja que se puede recorrer: se acomoda al ancho, se acerca con dos dedos y se desplaza sin
 * salirse. De aquí parten el lienzo de escritura y el editor. Las coordenadas que entregan son siempre
 * píxeles de la hoja, sin importar cuánto se haya acercado.
 */
internal abstract class VistaHoja(context: Context) : View(context) {
    protected var hoja: Bitmap? = null
        private set
    protected val aPantalla = Matrix()
    protected val aHoja = Matrix()
    protected var escala = 1f
        private set
    protected val densidad: Float = resources.displayMetrics.density

    protected var pellizco = false
    private var fx = 0f
    private var fy = 0f
    private var separacion = 1f
    private val pinturaHoja = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var animacion: ValueAnimator? = null

    /** Muestra otra hoja. El acercamiento se conserva si mide lo mismo que la anterior. */
    fun ponerHoja(b: Bitmap?) {
        if (b === hoja) return
        val nueva = b != null && (hoja == null || hoja!!.width != b.width || hoja!!.height != b.height)
        hoja = b
        olvidarDeCerca()
        if (nueva) { val v = heredada; if (v == null) ajustar() else if (width > 0) { heredada = null; aPantalla.set(v); limitar() } }
        invalidate()
    }

    // ------------------------------------------------------------ de cerca
    /** Un pedazo de la hoja vuelto a pintar a la medida a la que se está viendo, y qué parte es. */
    private var cerca: Bitmap? = null
    private var dondeCerca = RectF()
    /** La hoja está acercada y lleva un momento quieta: qué parte se ve, en fracciones de la hoja, y a cuántos puntos de ancho. */
    var alQuedarQuieta: ((RectF, Int) -> Unit)? = null
    private val quieta = Runnable {
        val h = hoja ?: return@Runnable
        if (escala < 1.12f || width == 0) return@Runnable
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        aHoja.mapRect(r)
        r.set((r.left / h.width).coerceIn(0f, 1f), (r.top / h.height).coerceIn(0f, 1f), (r.right / h.width).coerceIn(0f, 1f), (r.bottom / h.height).coerceIn(0f, 1f))
        if (r.width() > 0 && r.height() > 0) alQuedarQuieta?.invoke(r, (r.width() * h.width * escala).toInt().coerceIn(64, 2400))
    }
    fun ponerDeCerca(b: Bitmap, r: RectF) { cerca = b; dondeCerca = RectF(r); invalidate() }
    /** Algo cambió en la hoja: lo que se había pintado de cerca ya no vale. */
    fun olvidarDeCerca() { cerca = null; pedirDeCerca(); invalidate() }
    /**
     * Cambió solo un pedazo, como al teclear. Se pone encima de lo que ya se veía de cerca, para que lo demás siga nítido, y
     * al quedarse quieta la hoja se vuelve a pintar todo lo que se ve.
     */
    fun parcharDeCerca(b: Bitmap, x: Int, y: Int) {
        val h = hoja; val c = cerca
        if (h != null && c != null) {
            val m = if (c.isMutable) c else c.copy(Bitmap.Config.ARGB_8888, true).also { cerca = it }
            val kx = m.width / (dondeCerca.width() * h.width); val ky = m.height / (dondeCerca.height() * h.height)
            val x0 = (x - dondeCerca.left * h.width) * kx; val y0 = (y - dondeCerca.top * h.height) * ky
            Canvas(m).drawBitmap(b, null, RectF(x0, y0, x0 + b.width * kx, y0 + b.height * ky), pinturaParche)
        }
        pedirDeCerca(); invalidate()
    }
    private val pinturaParche = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    /** Lo que se ve ya está pintado a la medida de la pantalla. */
    val nitida get() = cerca != null
    /** Cuánto se espera con la hoja quieta antes de volver a pintarla. Con el teclado es más: entre tecla y tecla no conviene ocupar al motor. */
    var espera = 280L
    fun pedirDeCerca() { if (alQuedarQuieta == null) return; removeCallbacks(quieta); postDelayed(quieta, espera) }

    private var heredada: Matrix? = null
    /** Cómo se está viendo la hoja, para que otra vista siga desde el mismo lugar. */
    fun comoSeVe(): Matrix? = if (hoja == null) null else Matrix(aPantalla)
    fun seguirDesde(m: Matrix?) { heredada = m }

    /** Cambia solo un pedazo de la hoja: lo que acaba de pintar el motor. */
    fun parchar(b: Bitmap, x: Int, y: Int) {
        val h = hoja ?: return
        Canvas(h).drawBitmap(b, x.toFloat(), y.toFloat(), Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
        invalidate()
    }

    /** Acomoda la hoja al ancho de la pantalla, empezando por arriba. */
    fun ajustar() {
        val h = hoja ?: return
        if (width == 0 || height == 0) return
        val completa = min(width.toFloat() / h.width, height.toFloat() / h.height)
        val k = min(width.toFloat() / h.width, completa * 1.7f)
        aPantalla.reset()
        aPantalla.postScale(k, k)
        aPantalla.postTranslate((width - h.width * k) / 2f, max(0f, (height - h.height * k) / 2f))
        limitar()
    }

    /**
     * Lleva la vista a una zona de la hoja con un movimiento corto. La acerca hasta que [alto], en píxeles de la
     * hoja, mida [minimo] dp; la aleja si no cabe a lo ancho; y si ya se ve bien, no mueve nada.
     */
    fun enfocar(q: FloatArray, alto: Float = 0f, minimo: Float = 0f) {
        val h = hoja ?: return
        if (width == 0 || height == 0) return
        val r = cajaDe(q)
        val m = 24 * densidad
        val menor = min(width.toFloat() / h.width, height.toFloat() / h.height)
        val k0 = escala
        val k = min(if (alto > 0) max(k0, minimo * densidad / alto) else k0, (width - 2 * m) / r.width().coerceAtLeast(1f)).coerceIn(menor, max(menor * 8, 4f))
        val c0 = enPantalla(r.centerX(), r.centerY())
        // el destino se vuelve a calcular en cada cuadro: el panel de abajo puede estar creciendo a la vez
        fun lugar(c: Float, medio: Float, largo: Int) = if (2 * (medio + m) > largo) largo / 2f else c.coerceIn(m + medio, largo - m - medio)
        fun poner(t: Float) {
            val kt = k0 * (k / k0).pow(t)
            val x = c0[0] + (lugar(c0[0], r.width() * k / 2, width) - c0[0]) * t
            val y = c0[1] + (lugar(c0[1], r.height() * k / 2, height) - c0[1]) * t
            aPantalla.reset()
            aPantalla.postScale(kt, kt)
            aPantalla.postTranslate(x - r.centerX() * kt, y - r.centerY() * kt)
            limitar()
        }
        detener()
        animacion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 230
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { poner(it.animatedValue as Float) }
            start()
        }
    }

    /** Pone la hoja a una escala con ese punto suyo en la esquina de arriba a la izquierda. */
    protected fun ponerVista(k: Float, x: Float, y: Float, suave: Boolean) {
        detener()
        val k0 = escala
        val o0 = enPantalla(0f, 0f)
        fun poner(t: Float) {
            val kt = k0 * (k / k0).pow(t)
            aPantalla.reset()
            aPantalla.postScale(kt, kt)
            aPantalla.postTranslate(o0[0] + (-x * k - o0[0]) * t, o0[1] + (-y * k - o0[1]) * t)
            limitar()
        }
        if (!suave) { poner(1f); return }
        animacion = ValueAnimator.ofFloat(0f, 1f).apply { duration = 240; interpolator = DecelerateInterpolator(1.5f); addUpdateListener { poner(it.animatedValue as Float) }; start() }
    }

    /** Corre la hoja, de golpe o con un movimiento corto. */
    protected fun correr(dx: Float, dy: Float, suave: Boolean) {
        detener()
        if (!suave) { desplazar(dx, dy); return }
        var hecho = 0f
        animacion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 130; interpolator = DecelerateInterpolator()
            addUpdateListener { val t = it.animatedValue as Float; desplazar(dx * (t - hecho), dy * (t - hecho)); hecho = t }
            start()
        }
    }

    /** Corta el movimiento que esté en curso: manda el dedo. */
    protected fun detener() { animacion?.cancel(); animacion = null }

    /** Desplaza lo justo para que la zona no quede tapada. */
    protected fun asomar(q: FloatArray) {
        val r = cajaDe(q).also { aPantalla.mapRect(it) }
        val m = 16 * densidad
        val dy = if (r.height() > height - 2 * m) 0f else if (r.top < m) m - r.top else if (r.bottom > height - m) height - m - r.bottom else 0f
        if (dy != 0f) desplazar(0f, dy)
    }

    private fun cajaDe(q: FloatArray) = RectF(minOf(q[0], q[6]), minOf(q[1], q[3]), maxOf(q[2], q[4]), maxOf(q[5], q[7]))

    /** Lugar de la vista donde cae un punto de la hoja. */
    fun enPantalla(x: Float, y: Float): FloatArray = floatArrayOf(x, y).also { aPantalla.mapPoints(it) }

    protected fun desplazar(dx: Float, dy: Float) {
        aPantalla.postTranslate(dx, dy)
        limitar()
    }

    private fun limitar() {
        val h = hoja ?: return
        val r = RectF(0f, 0f, h.width.toFloat(), h.height.toFloat())
        aPantalla.mapRect(r)
        val dx = if (r.width() <= width) (width - r.width()) / 2f - r.left else if (r.left > 0) -r.left else if (r.right < width) width - r.right else 0f
        val dy = if (r.height() <= height) (height - r.height()) / 2f - r.top else if (r.top > 0) -r.top else if (r.bottom < height) height - r.bottom else 0f
        aPantalla.postTranslate(dx, dy)
        escala = aPantalla.mapRadius(1f)
        aPantalla.invert(aHoja)
        pedirDeCerca()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // al abrirse el teclado o un panel solo cambia el alto: la hoja no debe saltar
        if (hoja == null || w == 0) return
        val v = heredada
        if (v != null) { heredada = null; aPantalla.set(v); limitar() } else if (w != ow || escala == 1f) ajustar() else limitar()
    }

    override fun onDetachedFromWindow() { detener(); removeCallbacks(quieta); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        // dentro de Compose una vista no se recorta sola: ampliada, la hoja taparía la barra de arriba
        canvas.clipRect(0, 0, width, height)
        val h = hoja ?: return
        canvas.drawBitmap(h, aPantalla, pinturaHoja)
        cerca?.let {
            val s = canvas.save()
            canvas.concat(aPantalla)
            canvas.drawBitmap(it, null, RectF(dondeCerca.left * h.width, dondeCerca.top * h.height, dondeCerca.right * h.width, dondeCerca.bottom * h.height), pinturaHoja)
            canvas.restoreToCount(s)
        }
    }

    protected fun empezarPellizco(e: MotionEvent) {
        pellizco = true
        fx = (e.getX(0) + e.getX(1)) / 2
        fy = (e.getY(0) + e.getY(1)) / 2
        separacion = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)
        invalidate()
    }

    protected fun seguirPellizco(e: MotionEvent) {
        val h = hoja ?: return
        val x = (e.getX(0) + e.getX(1)) / 2
        val y = (e.getY(0) + e.getY(1)) / 2
        val s = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)
        val minima = min(width.toFloat() / h.width, height.toFloat() / h.height)
        val k = (escala * s / separacion).coerceIn(minima, max(minima * 8, 4f)) / escala
        aPantalla.postScale(k, k, x, y)
        aPantalla.postTranslate(x - fx, y - fy)
        fx = x
        fy = y
        separacion = s
        limitar()
    }

    protected fun enHoja(x: Float, y: Float): FloatArray = floatArrayOf(x, y).also { aHoja.mapPoints(it) }
}
