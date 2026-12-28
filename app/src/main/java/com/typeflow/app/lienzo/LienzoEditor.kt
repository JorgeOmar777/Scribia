package com.typeflow.app.lienzo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.typeflow.app.motor.Zona
import kotlin.math.hypot

/**
 * La hoja en el editor. Tocar selecciona; arrastrar lo seleccionado lo mueve y se ve moverse de verdad,
 * con sus propios trazos, mientras la hoja de abajo queda limpia. Todo lo demás desplaza la vista.
 */
@SuppressLint("ViewConstructor")
internal class LienzoEditor(context: Context) : VistaHoja(context) {
    /** Lo que hace falta para arrastrar: la escritura suelta y la hoja sin ella. */
    class Pieza(val zona: Zona, val silueta: Bitmap, val hueco: Bitmap)

    /** Esquinas de la selección, en píxeles de la hoja. */
    var marco: FloatArray? = null
        set(v) { field = v; if (!arrastrando) { dx = 0f; dy = 0f }; invalidate() }
    /** Otros marcos tenues: los elementos que se pueden tocar en este nivel. */
    var vecinos: List<FloatArray> = emptyList()
        set(v) { field = v; invalidate() }
    var pieza: Pieza? = null
        set(v) { field = v; if (!arrastrando) { soltada = false; dx = 0f; dy = 0f }; invalidate() }
    var puedeArrastrar = true
    var colorMarco = 0xFF2F63AE.toInt()
        set(v) { field = v; linea.color = v; relleno.color = (v and 0x00FFFFFF) or 0x16000000; tenue.color = (v and 0x00FFFFFF) or 0x2C000000 }

    var alTocar: (Float, Float) -> Unit = { _, _ -> }
    var alDobleToque: (Float, Float) -> Unit = { _, _ -> }
    /** Desplazamiento final, en píxeles de la hoja. */
    var alSoltar: (Float, Float) -> Unit = { _, _ -> }

    private var arrastrando = false
    /** Ya se soltó y el motor está pintando el resultado: la pieza se queda donde la dejó el dedo. */
    private var soltada = false
    private var dx = 0f
    private var dy = 0f
    private var x0 = 0f; private var y0 = 0f
    private var ux = 0f; private var uy = 0f
    private var movio = false
    private var enMarco = false
    private var toqueAnterior = 0L
    private val holgura = ViewConfiguration.get(context).scaledTouchSlop

    private val linea = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * densidad; color = colorMarco; strokeJoin = Paint.Join.ROUND }
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x162F63AE }
    private val tenue = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = densidad; color = 0x2C2F63AE }
    private val suave = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hoja == null) return
        val p = pieza
        val s = canvas.save()
        canvas.concat(aPantalla)
        if (p != null && (arrastrando || soltada)) {
            canvas.drawBitmap(p.hueco, p.zona.x0.toFloat(), p.zona.y0.toFloat(), suave)
            canvas.drawBitmap(p.silueta, p.zona.x0 + dx, p.zona.y0 + dy, suave)
        }
        canvas.restoreToCount(s)
        if (!arrastrando) for (q in vecinos) canvas.drawPath(contorno(q, 0f, 0f, 1f), tenue)
        marco?.let { q ->
            val c = contorno(q, dx, dy, 3f)
            canvas.drawPath(c, relleno)
            canvas.drawPath(c, linea)
        }
    }

    /** Marco en pantalla, un poco más grande que la escritura para no taparla. */
    private fun contorno(q: FloatArray, mx: Float, my: Float, aire: Float): Path {
        val p = FloatArray(8) { i -> q[i] + if (i % 2 == 0) mx else my }
        aPantalla.mapPoints(p)
        val a = aire * densidad
        val cx = (p[0] + p[2] + p[4] + p[6]) / 4
        val cy = (p[1] + p[3] + p[5] + p[7]) / 4
        return Path().apply {
            for (i in 0 until 4) {
                val x = p[i * 2] + if (p[i * 2] < cx) -a else a
                val y = p[i * 2 + 1] + if (p[i * 2 + 1] < cy) -a else a
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }

    private fun dentroDelMarco(x: Float, y: Float): Boolean {
        val q = marco ?: return false
        val p = q.copyOf()
        aPantalla.mapPoints(p)
        val a = 14 * densidad
        val xs = floatArrayOf(p[0], p[2], p[4], p[6])
        val ys = floatArrayOf(p[1], p[3], p[5], p[7])
        return x in xs.min() - a..xs.max() + a && y in ys.min() - a..ys.max() + a
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                detener()
                x0 = e.x; y0 = e.y; ux = e.x; uy = e.y
                movio = false
                enMarco = puedeArrastrar && pieza != null && !soltada && dentroDelMarco(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (arrastrando) { arrastrando = false; dx = 0f; dy = 0f }
                enMarco = false
                movio = true
                empezarPellizco(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (pellizco && e.pointerCount >= 2) seguirPellizco(e)
                else if (!pellizco) {
                    if (!movio && hypot(e.x - x0, e.y - y0) > holgura) {
                        movio = true
                        arrastrando = enMarco
                    }
                    if (arrastrando) {
                        dx = (e.x - x0) / escala
                        dy = (e.y - y0) / escala
                        invalidate()
                    } else if (movio) desplazar(e.x - ux, e.y - uy)
                    ux = e.x; uy = e.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount <= 2) {
                val queda = if (e.actionIndex == 0) 1 else 0
                ux = e.getX(queda); uy = e.getY(queda)
                x0 = ux; y0 = uy
                pellizco = false
            }
            MotionEvent.ACTION_UP -> {
                if (arrastrando) {
                    arrastrando = false
                    soltada = true
                    alSoltar(dx, dy)
                } else if (!movio) {
                    val p = enHoja(e.x, e.y)
                    if (e.eventTime - toqueAnterior < ViewConfiguration.getDoubleTapTimeout()) alDobleToque(p[0], p[1]) else alTocar(p[0], p[1])
                    toqueAnterior = e.eventTime
                }
                pellizco = false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> { arrastrando = false; pellizco = false; dx = 0f; dy = 0f; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // el panel de abajo crece al elegir algo: lo elegido no debe quedar detrás
        if (h < oh) marco?.let { asomar(it) }
    }

    /** El movimiento no se pudo hacer: la pieza vuelve a su lugar. */
    fun cancelarArrastre() { soltada = false; dx = 0f; dy = 0f; invalidate() }
}
