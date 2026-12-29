package com.typeflow.app.pantallas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView
import com.typeflow.app.audio.TextoConTiempos
import com.typeflow.app.audio.reloj
import kotlin.math.abs

/**
 * El texto de una grabación, para leerlo mientras suena y corregirlo. A la izquierda va el momento de cada párrafo: al
 * tocarlo se oye desde ahí. Es un campo de texto del sistema, así que elegir, copiar y dictar funcionan como siempre, y
 * una clase de dos horas se edita sin esperas.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class EditorConTiempos(contexto: Context, letra: Typeface) : EditText(contexto) {
    private val d = resources.displayMetrics.density
    private val margen = (62 * d).toInt()
    var alCambiar: (TextoConTiempos) -> Unit = {}
    var alTocarMomento: (Long) -> Unit = {}
    var contenido = TextoConTiempos.VACIO; private set
    private var poniendo = false
    private var suena: IntRange? = null
    private var parrafo: TextoConTiempos.Parrafo? = null
    /** Pide que se vea un renglón que ocupa de [arriba] a [abajo] dentro de este campo. */
    var alSeguir: (Int, Int, Boolean) -> Unit = { _, _, _ -> }

    private val hora = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = letra; textSize = 12.5f * resources.displayMetrics.scaledDensity; textAlign = Paint.Align.RIGHT }
    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val duda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d; pathEffect = DashPathEffect(floatArrayOf(2.5f * d, 2.5f * d), 0f) }
    private val caja = RectF()
    private val visible = android.graphics.Rect()

    init {
        background = null
        typeface = letra
        textSize = 17f
        setLineSpacing(0f, 1.32f)
        gravity = android.view.Gravity.TOP
        setPadding(margen, (10 * d).toInt(), (18 * d).toInt(), (90 * d).toInt())
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isVerticalScrollBarEnabled = false
        addTextChangedListener(object : TextWatcher {
            private var desde = 0; private var antes = 0; private var ahora = 0
            override fun beforeTextChanged(s: CharSequence, i: Int, n: Int, m: Int) = Unit
            override fun onTextChanged(s: CharSequence, i: Int, n: Int, m: Int) { desde = i; antes = n; ahora = m }
            override fun afterTextChanged(s: Editable) {
                if (poniendo) return
                contenido = contenido.editar(s.toString(), desde, antes, ahora)
                suena = null
                alCambiar(contenido)
            }
        })
    }

    fun colores(texto: Int, tenue: Int, azul: Int, resalte: Int, dudoso: Int) {
        setTextColor(texto); setHintTextColor(tenue); hora.color = azul; fondo.color = resalte; duda.color = dudoso
        highlightColor = azul and 0xFFFFFF or 0x44000000
        invalidate()
    }

    fun poner(t: TextoConTiempos) {
        if (t.texto == contenido.texto && t.lugares.size == contenido.lugares.size) return
        val alFinal = !hasFocus() && contenido.texto.isNotEmpty() && t.texto.startsWith(contenido.texto)
        contenido = t
        poniendo = true
        if (alFinal) append(t.texto.substring(text.length)) else setText(t.texto)
        poniendo = false
        if (alFinal) post { bajarHasta(text.length, true) }
    }

    /** Señala lo que se está oyendo; con ms negativo, nada. */
    fun enMomento(ms: Long) {
        val r = if (ms < 0) null else contenido.sonando(ms)
        if (r == suena) return
        suena = r
        parrafo = r?.let { x -> contenido.parrafos.firstOrNull { x.first in it.inicio until it.fin } }
        if (r != null && !hasFocus()) bajarHasta(r.first, false)
        invalidate()
    }

    private fun bajarHasta(lugar: Int, alFinal: Boolean) {
        val l = layout ?: return
        val i = l.getLineForOffset(lugar.coerceAtMost(text.length))
        alSeguir(l.getLineTop(i) + totalPaddingTop, l.getLineBottom(i) + totalPaddingTop, alFinal)
    }

    override fun onDraw(c: Canvas) {
        val l = layout
        if (l != null) {
            val arriba = totalPaddingTop
            c.getClipBounds(visible)
            val a = l.getLineStart(l.getLineForVertical(visible.top - arriba)); val z = l.getLineEnd(l.getLineForVertical(visible.bottom - arriba))
            suena?.let { r -> tramo(l, r, a, z) { x0, i, x1 -> caja.set(x0 - 3 * d, l.getLineTop(i) + arriba + 1 * d, x1 + 3 * d, l.getLineTop(i) + arriba + textSize * 1.34f); c.drawRoundRect(caja, 5 * d, 5 * d, fondo) } }
            for (r in contenido.dudosas) { if (r.last < a) continue; if (r.first > z) break; tramo(l, r, a, z) { x0, i, x1 -> val y = l.getLineBaseline(i) + arriba + 4.5f * d; c.drawLine(x0, y, x1, y, duda) } }
            for (p in contenido.parrafos) {
                if (p.fin < a || p.ms < 0) continue
                if (p.inicio > z) break
                hora.isFakeBoldText = p === parrafo
                c.drawText(reloj(p.ms), margen - 12 * d, l.getLineBaseline(l.getLineForOffset(p.inicio)) + arriba.toFloat(), hora)
            }
        }
        super.onDraw(c)
    }

    private inline fun tramo(l: android.text.Layout, r: IntRange, a: Int, z: Int, f: (Float, Int, Float) -> Unit) {
        if (r.last >= text.length || r.last < a || r.first > z) return
        val i0 = l.getLineForOffset(r.first); val i1 = l.getLineForOffset(r.last)
        for (i in i0..i1) f(l.getPrimaryHorizontal(if (i == i0) r.first else l.getLineStart(i)) + totalPaddingLeft, i, if (i == i1) l.getSecondaryHorizontal(r.last + 1) + totalPaddingLeft else l.getLineRight(i) + totalPaddingLeft)
    }

    private var bajoX = 0f; private var bajoY = 0f
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { bajoX = e.x; bajoY = e.y }
        if (bajoX >= margen - 6 * d) return super.onTouchEvent(e)
        // en la orilla de los momentos no se escribe: se escucha
        if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.y - bajoY) < ViewConfiguration.get(context).scaledTouchSlop) {
            val l = layout ?: return true
            val i = l.getLineForVertical((e.y - totalPaddingTop).toInt())
            contenido.parrafos.firstOrNull { l.getLineStart(i) < it.fin && l.getLineEnd(i) > it.inicio && it.ms >= 0 }?.let { alTocarMomento(it.ms) }
        }
        return true
    }

    /** Desde dónde oír lo que se está corrigiendo. */
    fun momentoDelCursor() = contenido.momento(selectionStart.coerceAtLeast(0))
}

/** El editor dentro de algo que se desplaza con inercia y que persigue a la voz mientras nadie lo mueve con el dedo. */
@SuppressLint("ViewConstructor")
internal class HojaDeTranscripcion(contexto: Context, letra: Typeface) : ScrollView(contexto) {
    val editor = EditorConTiempos(contexto, letra)
    /** Deja de perseguir en cuanto la persona desplaza el texto; vuelve al tocar un momento o el botón de reproducir. */
    var seguir = true

    init {
        isFillViewport = true
        clipToPadding = false
        addView(editor, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        editor.alSeguir = { arriba, abajo, alFinal ->
            val d = resources.displayMetrics.density
            if (seguir && (alFinal || arriba < scrollY + 20 * d || abajo > scrollY + height * 0.70f)) smoothScrollTo(0, (if (alFinal) abajo - height * 0.8f else arriba - height * 0.28f).toInt().coerceAtLeast(0))
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean = super.onInterceptTouchEvent(e).also { if (it) seguir = false }
}
