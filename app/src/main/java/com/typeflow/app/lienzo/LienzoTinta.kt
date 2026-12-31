package com.typeflow.app.lienzo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.MotionEvent
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Superficie donde se escribe con el dedo o con lápiz táctil.
 *
 * Toma todos los puntos que entrega la pantalla (también los intermedios entre dos cuadros), la presión
 * cuando el lápiz la mide y el momento de cada punto. Sirve igual para practicar letras —fondo
 * transparente sobre la pauta— que para una nota, con la hoja debajo, desplazamiento y acercamiento.
 */
@SuppressLint("ViewConstructor")
internal class LienzoTinta(context: Context) : VistaHoja(context) {
    enum class Modo { Escribir, Borrar, Mover, Tocar, Seleccionar, Inteligente }

    var modo = Modo.Escribir
        set(v) { field = v; vivo.clear(); invalidate() }
    var tinta = Color.BLACK
    var grafito = true
        set(v) { field = v; invalidate() }
    /** Medio ancho de la punta, en píxeles de la hoja (o de la pantalla si no hay hoja). */
    var radio = 4f
    var radioGoma = 26f
    /** Solo escribe el lápiz táctil; los dedos desplazan la hoja y la palma no deja marcas. */
    var soloLapiz = false
    /** Permite desplazar y acercar con dos dedos. */
    var movible = false

    var alTerminar: (Trazo) -> Unit = {}
    /** La punta acaba de tocar la hoja para escribir: nada automático debe interrumpir. */
    var alEmpezar: () -> Unit = {}
    var alTrazoInteligente: (Trazo) -> Unit = {}
    private val trazosInteligentes = ArrayList<Trazo>()
    fun limpiarTrazosInteligentes() { trazosInteligentes.clear(); invalidate() }
    var alBorrar: (FloatArray) -> Unit = {}
    var alTocar: (Float, Float) -> Unit = { _, _ -> }
    /** Marco de los objetos seleccionados, en coordenadas de la hoja. */
    var marcoSeleccion: FloatArray? = null
        set(v) { field = v; invalidate() }
    var alSeleccionar: (FloatArray) -> Unit = {}
    var alMoverSeleccion: (Float, Float) -> Unit = { _, _ -> }
    var alUsarLapiz: () -> Unit = {}

    /** Trazos ya aceptados que se muestran encima del fondo (en la práctica de letras). */
    var trazos: List<Trazo> = emptyList()
        set(v) { field = v; invalidate() }

    private val vivo = ArrayList<Float>()                 // x, y (hoja), presión, ms
    private val anchos = ArrayList<Float>()
    private var inicio = 0L
    private var punteroActivo = -1
    private var conLapiz = false
    private var borrando = false
    private var velocidad = 0f

    private var fx = 0f; private var fy = 0f
    private var tocarX = 0f; private var tocarY = 0f; private var arrastro = false
    private val lazo = ArrayList<FloatArray>()
    private var seleccionando = false
    private var moviendoSeleccion = false
    private var inicioSeleccion = FloatArray(2)
    private var moverX = 0f
    private var moverY = 0f
    private val pinturaSeleccion = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3478D4.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.2f * densidad
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f * densidad, 5f * densidad), 0f)
    }
    private val rellenoSeleccion = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x183478D4 }

    private val punta = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val grano = Paint().apply { shader = granoDePapel(); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val aro = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * densidad; color = 0xFFC43D4B.toInt() }

    // ------------------------------------------------------------ dibujo
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (trazos.isEmpty() && trazosInteligentes.isEmpty() && vivo.isEmpty()) {
            dibujarSeleccion(canvas)
            return
        }
        if (borrando) {
            val n = vivo.size
            val p = floatArrayOf(vivo[n - 4], vivo[n - 3])
            aPantalla.mapPoints(p)
            canvas.drawCircle(p[0], p[1], radioGoma * escala, aro)
            return
        }
        // el trazo entra completo en una capa y después se le quita el grano: así no se oscurece donde
        // se enciman sus propios segmentos
        val capa = canvas.saveLayer(null, null)
        val libre = canvas.save()
        canvas.concat(aPantalla)
        for (t in trazos) dibujar(canvas, t)
        for (t in trazosInteligentes) dibujar(canvas, t)
        dibujarVivo(canvas)
        canvas.restoreToCount(libre)
        if (grafito) canvas.drawPaint(grano)
        canvas.restoreToCount(capa)
        dibujarSeleccion(canvas)
    }

    private fun dibujarSeleccion(canvas: Canvas) {
        if (modo != Modo.Seleccionar) return
        val save = canvas.save()
        canvas.concat(aPantalla)
        val marco = marcoSeleccion
        if (marco != null && marco.size >= 4) {
            val dx = if (moviendoSeleccion) moverX else 0f
            val dy = if (moviendoSeleccion) moverY else 0f
            val rect = android.graphics.RectF(marco[0] + dx, marco[1] + dy, marco[2] + dx, marco[3] + dy)
            canvas.drawRoundRect(rect, 5f, 5f, rellenoSeleccion)
            canvas.drawRoundRect(rect, 5f, 5f, pinturaSeleccion)
        }
        if (seleccionando && lazo.size > 1) {
            val path = Path().apply {
                moveTo(lazo[0][0], lazo[0][1])
                for (i in 1 until lazo.size) lineTo(lazo[i][0], lazo[i][1])
            }
            canvas.drawPath(path, pinturaSeleccion)
        }
        canvas.restoreToCount(save)
    }

    private fun dentroSeleccion(x: Float, y: Float): Boolean {
        val q = marcoSeleccion ?: return false
        return q.size >= 4 && x >= q[0] - 18 && x <= q[2] + 18 && y >= q[1] - 18 && y <= q[3] + 18
    }

    private fun dibujar(canvas: Canvas, t: Trazo) {
        punta.color = tinta
        if (t.n == 0) return
        if (t.n == 1 || t.largo < radio * 0.4f) {
            punta.strokeWidth = radio * 2.6f
            canvas.drawPoint(t.x(0), t.y(0), punta)
            return
        }
        for (i in 1 until t.n) {
            val p = if (t.presion(i) >= 0) 0.65f + 0.75f * t.presion(i) else 1f
            punta.strokeWidth = radio * 2f * p
            canvas.drawLine(t.x(i - 1), t.y(i - 1), t.x(i), t.y(i), punta)
        }
    }

    private fun dibujarVivo(canvas: Canvas) {
        punta.color = tinta
        val n = vivo.size / 4
        if (n == 1) {
            punta.strokeWidth = anchos[0]
            canvas.drawPoint(vivo[0], vivo[1], punta)
        }
        for (i in 1 until n) {
            punta.strokeWidth = anchos[i]
            canvas.drawLine(vivo[i * 4 - 4], vivo[i * 4 - 3], vivo[i * 4], vivo[i * 4 + 1], punta)
        }
    }

    // ------------------------------------------------------------ dedos y lápiz
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val tipo = e.getToolType(0)
                conLapiz = tipo == MotionEvent.TOOL_TYPE_STYLUS || tipo == MotionEvent.TOOL_TYPE_ERASER
                if (conLapiz) alUsarLapiz()
                punteroActivo = e.getPointerId(0)
                tocarX = e.x; tocarY = e.y; arrastro = false
                if (modo == Modo.Seleccionar) {
                    val q = enHoja(e.x, e.y)
                    inicioSeleccion = q
                    moverX = 0f; moverY = 0f
                    moviendoSeleccion = dentroSeleccion(q[0], q[1]) && marcoSeleccion != null
                    seleccionando = !moviendoSeleccion
                    if (seleccionando) { lazo.clear(); lazo.add(q) }
                    invalidate()
                } else {
                val mueve = modo == Modo.Mover || modo == Modo.Tocar || (soloLapiz && !conLapiz && modo != Modo.Inteligente)
                if (mueve) {
                    fx = e.x; fy = e.y
                } else {
                    borrando = modo == Modo.Borrar || tipo == MotionEvent.TOOL_TYPE_ERASER || (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                    vivo.clear(); anchos.clear()
                    alEmpezar()
                    inicio = e.eventTime
                    velocidad = 0f
                    agregar(e.x, e.y, e.getPressure(0), e.eventTime)
                    invalidate()
                }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (movible && !conLapiz) {
                // un segundo dedo quiere mover la hoja: lo que llevaba el primero no era escritura
                vivo.clear(); anchos.clear(); borrando = false
                empezarPellizco(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (pellizco && e.pointerCount >= 2) seguirPellizco(e)
                else if (modo == Modo.Seleccionar && seleccionando) {
                    val q = enHoja(e.x, e.y)
                    val previo = lazo.lastOrNull()
                    if (previo == null || hypot(q[0] - previo[0], q[1] - previo[1]) > 8f) lazo.add(q)
                    invalidate()
                } else if (modo == Modo.Seleccionar && moviendoSeleccion) {
                    val q = enHoja(e.x, e.y)
                    moverX = q[0] - inicioSeleccion[0]
                    moverY = q[1] - inicioSeleccion[1]
                    invalidate()
                } else if (vivo.isNotEmpty()) {
                    val i = e.findPointerIndex(punteroActivo)
                    if (i >= 0) {
                        for (h in 0 until e.historySize) agregar(e.getHistoricalX(i, h), e.getHistoricalY(i, h), e.getHistoricalPressure(i, h), e.getHistoricalEventTime(h))
                        agregar(e.getX(i), e.getY(i), e.getPressure(i), e.eventTime)
                        invalidate()
                    }
                } else if (!pellizco) {
                    if (hypot(e.x - tocarX, e.y - tocarY) > 9 * densidad) arrastro = true
                    if (arrastro && movible) desplazar(e.x - fx, e.y - fy)
                    fx = e.x; fy = e.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (pellizco) {
                val queda = if (e.actionIndex == 0) 1 else 0
                fx = e.getX(queda); fy = e.getY(queda)
                if (e.pointerCount <= 2) { pellizco = false; arrastro = true; tocarX = fx; tocarY = fy }
            }
            MotionEvent.ACTION_UP -> {
                if (modo == Modo.Seleccionar && seleccionando) {
                    val puntos = FloatArray(lazo.size * 2) { i -> lazo[i / 2][i % 2] }
                    seleccionando = false; lazo.clear()
                    alSeleccionar(puntos)
                    invalidate()
                } else if (modo == Modo.Seleccionar && moviendoSeleccion) {
                    moviendoSeleccion = false
                    alMoverSeleccion(moverX, moverY)
                    moverX = 0f; moverY = 0f
                    invalidate()
                } else if (vivo.isNotEmpty()) terminar()
                else if (modo == Modo.Tocar && !arrastro && !pellizco) {
                    val p = enHoja(e.x, e.y)
                    alTocar(p[0], p[1])
                }
                pellizco = false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> { vivo.clear(); anchos.clear(); borrando = false; pellizco = false; seleccionando = false; moviendoSeleccion = false; lazo.clear(); moverX = 0f; moverY = 0f; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    private fun agregar(px: Float, py: Float, presion: Float, t: Long) {
        val q = enHoja(px, py)
        val ms = (t - inicio).toFloat()
        val n = vivo.size
        if (n >= 4) {
            val d = hypot(q[0] - vivo[n - 4], q[1] - vivo[n - 3])
            if (d * escala < 0.7f) return
            val v = d * escala / max(1f, ms - vivo[n - 1])
            velocidad += (v - velocidad) * 0.35f
        }
        val p = if (conLapiz) presion.coerceIn(0f, 1f) else -1f
        vivo.add(q[0]); vivo.add(q[1]); vivo.add(p); vivo.add(ms)
        // sin sensor de presión, la línea se adelgaza al ir rápido, como un lápiz
        val f = if (p >= 0) 0.65f + 0.75f * p else 1.12f - 0.34f * min(1f, velocidad / (1.7f * densidad))
        val previo = anchos.lastOrNull() ?: (radio * 2f * f)
        anchos.add(previo + (radio * 2f * f - previo) * 0.4f)
    }

    private fun terminar() {
        val d = vivo.toFloatArray()
        val eraGoma = borrando
        vivo.clear(); anchos.clear(); borrando = false
        invalidate()
        if (eraGoma) alBorrar(FloatArray(d.size / 2) { i -> d[(i / 2) * 4 + i % 2] })
        else if (modo == Modo.Inteligente) { val t = Trazo(d); trazosInteligentes += t; alTrazoInteligente(t) }
        else alTerminar(Trazo(d))
    }

    companion object {
        /** Textura con la que el lápiz se ve granulado mientras se escribe; el acabado final lo pinta el motor. */
        private fun granoDePapel(): Shader {
            val n = 160
            val r = Random(7)
            val v = FloatArray(n * n) { r.nextFloat() }
            val px = IntArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                // promedio con los vecinos, para que el grano mida cerca de dos píxeles
                val s = (v[y * n + x] * 2 + v[y * n + (x + 1) % n] + v[((y + 1) % n) * n + x] + v[((y + 1) % n) * n + (x + 1) % n]) / 5f
                px[y * n + x] = Color.argb((150 + 160 * (s - 0.35f)).toInt().coerceIn(70, 245), 0, 0, 0)
            }
            return BitmapShader(Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}
