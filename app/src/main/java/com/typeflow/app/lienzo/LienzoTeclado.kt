package com.typeflow.app.lienzo

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * La hoja mientras se escribe con el teclado: el cursor, lo seleccionado y sus tiradores. Tocar pone el cursor, dos
 * toques eligen una palabra y dejar el dedo quieto empieza una selección; arrastrar en otro lugar mueve la hoja.
 */
@SuppressLint("ViewConstructor")
internal class LienzoTeclado(context: Context) : VistaHoja(context) {
    /** Arriba y abajo del cursor (x0, y0, x1, y1), en píxeles de la hoja. */
    var cursor: FloatArray? = null
        private set
    /** Esquinas de cada tramo seleccionado en esta página. */
    var seleccion: List<FloatArray> = emptyList()
        private set
    /** La selección empieza o termina en esta página: ahí van sus tiradores. */
    private var empieza = false
    private var termina = false

    var color = 0xFF2F63AE.toInt()
        set(v) { field = v; tinta.color = v; bola.color = v; relleno.color = (v and 0x00FFFFFF) or 0x38000000; invalidate() }
    var sinAnimacion = false
    /** Por dónde pasan los márgenes (izquierda, arriba, derecha, abajo) mientras se ajustan. Negativos: desde la orilla de allá; NaN: ese no se enseña. */
    var guias: FloatArray? = null
        set(v) { if (v?.contentEquals(field ?: FloatArray(0)) == true || v == null && field == null) return; field = v; invalidate() }

    var alTocar: (Float, Float) -> Unit = { _, _ -> }
    var alElegirPalabra: (Float, Float) -> Unit = { _, _ -> }
    /** El dedo lleva el cursor o el final de la selección. */
    var alLlevar: (Float, Float, Boolean) -> Unit = { _, _, _ -> }
    /** Se tomó un tirador: true si es el del principio. */
    var alTomar: (Boolean) -> Unit = {}

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@LienzoTeclado.color; strokeCap = Paint.Cap.ROUND; strokeWidth = 2.2f * densidad }
    private val bola = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@LienzoTeclado.color }
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x382F63AE }
    private val guia = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF2F63AE.toInt(); strokeWidth = 1.4f * densidad; style = Paint.Style.STROKE; pathEffect = DashPathEffect(floatArrayOf(7 * densidad, 5 * densidad), 0f) }
    private var antes: FloatArray? = null
    private var paso = 1f
    private var deslizar: ValueAnimator? = null
    private var visible = true
    /** El tirador del cursor se ve después de tocar, no mientras se teclea. */
    private var conTirador = false
    private val parpadeo = object : Runnable {
        override fun run() { visible = !visible; invalidate(); postDelayed(this, 530) }
    }
    private val ocultarTirador = Runnable { conTirador = false; invalidate() }

    /** Cambia el cursor de lugar. [tocado]: lo puso el dedo; si no, fue una tecla y la hoja lo sigue. */
    fun poner(c: FloatArray?, tramos: List<FloatArray>, empieza: Boolean, termina: Boolean, tocado: Boolean) {
        val igual = c != null && cursor?.contentEquals(c) == true && tramos.size == seleccion.size
        val previo = actual()
        cursor = c; seleccion = tramos; this.empieza = empieza; this.termina = termina
        if (igual) { invalidate(); return }
        deslizar?.cancel()
        // solo se desliza dentro del mismo renglón: de un renglón a otro, saltar se entiende mejor
        if (!sinAnimacion && previo != null && c != null && abs(previo[3] - c[3]) < 4 && abs(previo[0] - c[0]) < 260) {
            antes = previo; paso = 0f
            deslizar = ValueAnimator.ofFloat(0f, 1f).apply { duration = 70; interpolator = DecelerateInterpolator(); addUpdateListener { paso = it.animatedValue as Float; invalidate() }; start() }
        } else { antes = null; paso = 1f }
        latir()
        if (tocado) mostrarTirador() else { conTirador = false; seguir() }
        invalidate()
    }

    private fun actual(): FloatArray? { val c = cursor ?: return null; val a = antes ?: return c; return FloatArray(4) { a[it] + (c[it] - a[it]) * paso } }
    private fun latir() { removeCallbacks(parpadeo); visible = true; postDelayed(parpadeo, 530) }
    private fun mostrarTirador() { conTirador = true; removeCallbacks(ocultarTirador); postDelayed(ocultarTirador, 3600) }

    /** Acerca la hoja hasta que lo que se escribe ocupe el ancho de la pantalla, con el cursor a la vista. */
    fun acercarALaEscritura(x0: Float, x1: Float, separacion: Float) {
        val h = hoja ?: return
        val c = cursor ?: return
        if (width == 0) return
        val aire = 0.5f * separacion
        val ancho = min(x1 - x0 + 2 * aire, h.width.toFloat())
        // en una pantalla grande basta con que un renglón mida lo que en papel
        val k = min(width / ancho, 34 * densidad / separacion).coerceAtLeast(width.toFloat() / h.width * 0.6f)
        ponerVista(k, if (k * ancho >= width - 1) x0 - aire else (x0 + x1) / 2 - width / k / 2, c[3] - height * 0.42f / k, !sinAnimacion)
    }

    /** La hoja a todo lo ancho, para ver sus márgenes, con lo que se escribe a la vista. */
    fun verTodoElAncho() {
        val h = hoja ?: return
        if (width == 0) return
        val k = min(width.toFloat() / h.width, 1.6f * height / h.height)
        ponerVista(k, (h.width - width / k) / 2, max(0f, (cursor?.get(3) ?: 0f) - height * 0.62f / k), !sinAnimacion)
    }

    /** Si el cursor se va a salir de lo que se ve, la hoja se corre lo justo. */
    private fun seguir() {
        val c = cursor ?: return
        if (width == 0 || hoja == null) return
        val a = enPantalla(c[0], c[1]); val b = enPantalla(c[2], c[3])
        val lado = min(36 * densidad, width * 0.16f)
        val abajo = 26 * densidad
        val dx = if (a[0] < lado * 0.5f) lado * 0.5f - a[0] else if (a[0] > width - lado) width - lado - a[0] else 0f
        val dy = if (a[1] < 10 * densidad) 10 * densidad - a[1] else if (b[1] > height - abajo) height - abajo - b[1] else 0f
        if (dx != 0f || dy != 0f) correr(dx, dy, !sinAnimacion)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // al abrirse un panel o cambiar el alto, lo que se está escribiendo no debe quedar tapado
        if (oh != 0 && h != oh) seguir()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); latir() }
    override fun onDetachedFromWindow() { removeCallbacks(parpadeo); removeCallbacks(ocultarTirador); removeCallbacks(largo); deslizar?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = hoja ?: return
        guias?.let { g ->
            val a = enPantalla(if (g[0].isNaN()) 0f else g[0], if (g[1].isNaN()) 0f else g[1])
            val b = enPantalla(g[2].let { if (it.isNaN()) h.width.toFloat() else if (it < 0) h.width + it else it }, g[3].let { if (it.isNaN()) h.height.toFloat() else if (it < 0) h.height + it else it })
            val o = enPantalla(0f, 0f); val z = enPantalla(h.width.toFloat(), h.height.toFloat())
            if (!g[0].isNaN()) canvas.drawPath(Path().apply { moveTo(a[0], o[1]); lineTo(a[0], z[1]) }, guia)
            if (!g[2].isNaN()) canvas.drawPath(Path().apply { moveTo(b[0], o[1]); lineTo(b[0], z[1]) }, guia)
            if (!g[1].isNaN()) canvas.drawPath(Path().apply { moveTo(o[0], a[1]); lineTo(z[0], a[1]) }, guia)
            if (!g[3].isNaN()) canvas.drawPath(Path().apply { moveTo(o[0], b[1]); lineTo(z[0], b[1]) }, guia)
        }
        for (q in seleccion) {
            val p = q.copyOf(); aPantalla.mapPoints(p)
            canvas.drawPath(Path().apply { moveTo(p[0], p[1]); lineTo(p[2], p[3]); lineTo(p[4], p[5]); lineTo(p[6], p[7]); close() }, relleno)
        }
        // mientras se acomodan la hoja y sus márgenes se ve la página completa, en chico: ahí el cursor y los tiradores solo tapan
        if (guias != null) return
        if (seleccion.isEmpty()) {
            val c = actual() ?: return
            val a = enPantalla(c[0], c[1]); val b = enPantalla(c[2], c[3])
            if (visible || paso < 1f || llevando != 0) canvas.drawLine(a[0], a[1], b[0], b[1], tinta)
            if (conTirador || llevando == CURSOR) tirador(canvas, b[0], b[1], 0f)
        } else {
            // los tiradores cuelgan hacia afuera, para no tapar lo elegido
            principio()?.let { p -> canvas.drawLine(p[0], p[1], p[2], p[3], tinta); tirador(canvas, p[2], p[3], -1f) }
            final()?.let { p -> canvas.drawLine(p[0], p[1], p[2], p[3], tinta); tirador(canvas, p[2], p[3], 1f) }
        }
    }

    private fun principio() = if (!empieza) null else seleccion.firstOrNull()?.let { q -> enPantalla(q[0], q[1]) + enPantalla(q[6], q[7]) }
    private fun final() = if (!termina) null else seleccion.lastOrNull()?.let { q -> enPantalla(q[2], q[3]) + enPantalla(q[4], q[5]) }

    /** Una gota que cuelga del renglón: al centro la del cursor, hacia un lado las de la selección. */
    private fun tirador(canvas: Canvas, x: Float, y: Float, lado: Float) {
        val r = 8.5f * densidad
        val cx = x + lado * r * 0.72f; val cy = y + r * 1.25f
        canvas.drawPath(Path().apply { moveTo(x, y); lineTo(cx - r * 0.8f, cy - r * 0.6f); lineTo(cx + r * 0.8f, cy - r * 0.6f); close() }, bola)
        canvas.drawCircle(cx, cy, r, bola)
    }

    // ------------------------------------------------------------ dedos
    private var llevando = 0
    private var movio = false
    private var enPellizco = false
    private var largoHecho = false
    private var x0 = 0f; private var y0 = 0f
    private var ux = 0f; private var uy = 0f
    private var desvio = 0f
    private var toqueAnterior = 0L
    private var xAnterior = 0f
    private val holgura = ViewConfiguration.get(context).scaledTouchSlop
    private val largo = Runnable {
        if (movio || enPellizco || llevando != 0) return@Runnable
        largoHecho = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val p = enHoja(x0, y0)
        alElegirPalabra(p[0], p[1])
        llevando = FINAL
        desvio = 0f
    }

    private fun cerca(p: FloatArray?, x: Float, y: Float): Boolean = p != null && hypot(p[2] - x, p[3] + 10 * densidad - y) < 26 * densidad

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                detener()
                x0 = e.x; y0 = e.y; ux = x0; uy = y0
                movio = false; enPellizco = false; largoHecho = false
                val c = cursor
                llevando = when {
                    seleccion.isNotEmpty() && cerca(final(), x0, y0) -> FINAL
                    seleccion.isNotEmpty() && cerca(principio(), x0, y0) -> PRINCIPIO
                    seleccion.isEmpty() && conTirador && c != null && cerca(enPantalla(c[0], c[1]) + enPantalla(c[2], c[3]), x0, y0) -> CURSOR
                    else -> 0
                }
                if (llevando != 0) {
                    // el dedo va debajo de la letra que señala: así no la tapa
                    val y = when (llevando) { FINAL -> final()!![3]; PRINCIPIO -> principio()!![3]; else -> enPantalla(c!![2], c[3])[1] }
                    desvio = y - y0 - 8 * densidad
                    if (llevando != CURSOR) alTomar(llevando == PRINCIPIO)
                } else postDelayed(largo, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> { removeCallbacks(largo); llevando = 0; movio = true; enPellizco = true; empezarPellizco(e) }
            MotionEvent.ACTION_MOVE -> {
                if (enPellizco) { if (e.pointerCount >= 2) seguirPellizco(e) }
                else {
                    if (!movio && hypot(e.x - x0, e.y - y0) > holgura) { movio = true; removeCallbacks(largo) }
                    if (llevando != 0) {
                        if (movio) {
                            // al llegar a la orilla la hoja se corre para seguir seleccionando
                            val orilla = 28 * densidad
                            if (e.y > height - orilla) desplazar(0f, -6 * densidad) else if (e.y < orilla) desplazar(0f, 6 * densidad)
                            val p = enHoja(e.x, e.y + desvio)
                            alLlevar(p[0], p[1], llevando != CURSOR)
                            if (llevando == CURSOR) mostrarTirador()
                        }
                    } else if (movio) desplazar(e.x - ux, e.y - uy)
                    ux = e.x; uy = e.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount <= 2) { val queda = if (e.actionIndex == 0) 1 else 0; ux = e.getX(queda); uy = e.getY(queda); enPellizco = false; pellizco = false }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(largo)
                // un toque cuenta aunque caiga sobre el tirador del cursor: ahí cae el segundo de dos toques seguidos
                if (!movio && !largoHecho && (llevando == 0 || llevando == CURSOR)) {
                    val p = enHoja(e.x, e.y)
                    if (e.eventTime - toqueAnterior < ViewConfiguration.getDoubleTapTimeout() && abs(e.x - xAnterior) < 40 * densidad) alElegirPalabra(p[0], p[1]) else alTocar(p[0], p[1])
                    toqueAnterior = e.eventTime; xAnterior = e.x
                    performClick()
                }
                llevando = 0; pellizco = false; enPellizco = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(largo); llevando = 0; pellizco = false; enPellizco = false; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    private companion object { const val CURSOR = 1; const val PRINCIPIO = 2; const val FINAL = 3 }
}
