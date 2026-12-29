package com.typeflow.app.nota

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.typeflow.app.Tinta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * La hoja bajo los dedos: escribir, borrar, elegir, mover, poner figuras y recorrerla.
 *
 * Aquí solo se interpretan gestos y se enseña lo que está pasando; los cambios se avisan y quien lleva la nota los
 * hace. Lo que se escribe aparece con su material definitivo (ver [Lamina]).
 */
@SuppressLint("ViewConstructor")
internal class LienzoNota(context: Context, pintor: Pintor, private val alcance: CoroutineScope) : View(context) {
    enum class Modo { Escribir, Borrar, BorrarParte, Lazo, Recuadro, Texto, Figura, Linea, Mano }

    val lamina = Lamina(pintor, alcance) { postInvalidateOnAnimation() }
    private val densidad = resources.displayMetrics.density
    private fun dp(v: Float) = v * densidad

    // ------------------------------------------------------------ lo que pone la pantalla
    var modo = Modo.Escribir
        set(v) { if (field != v) { field = v; cancelar(); invalidate() } }
    var punta: Tinta? = null
    /** Quince números de la punta, ya con el grosor elegido. */
    var perfil = FloatArray(0)
    var grosor = 1f
    var esMarcador = false
    var radioGoma = 24f
    /** Solo escribe el lápiz táctil; los dedos recorren la hoja y la palma no deja marcas. */
    var soloLapiz = false
    var ayudas = Ayudas()
        set(v) { if (field != v) { field = v; if (v.regla && regla == null) regla = centro().let { Regla(it.first, it.second, 0f) }; if (!v.regla) regla = null; invalidate() } }
    var seleccion: Set<Long> = emptySet()
        set(v) { if (field != v) { field = v; prepararSilueta(); if (v.isNotEmpty()) cerrarMarco(); invalidate() } }
    var sinAnimacion = false
    /** Hacia dónde se pasó de hoja: 1 a la siguiente, -1 a la anterior. */
    var sentido = 1
    /** Figura que se dibujaría al arrastrar, solo para enseñarla. */
    var muestraFigura: (Float, Float, Float, Float) -> Elemento? = { _, _, _, _ -> null }
    var margenAbajo = 0
        set(v) { if (field != v) { field = v; limitar() } }

    /** Un trazo terminado: devuelve el número del elemento que se agregó, o null si no se quiso. */
    var alEscribir: (FloatArray, Int) -> Long? = { _, _ -> null }
    var alBorrar: (Set<Long>, Any) -> Unit = { _, _ -> }
    var alBorrarParte: (Float, Float, Float, Float, Float, Any) -> Unit = { _, _, _, _, _, _ -> }
    var alElegir: (Set<Long>) -> Unit = {}
    var alMover: (Map<Long, Elemento>) -> Unit = {}
    var alDibujar: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> }
    var alTocarTexto: (Float, Float, Letrero?) -> Unit = { _, _, _ -> }
    var alTocarAudio: (MarcaDeAudio) -> Unit = {}
    var alMoverGuia: (Int, Float?) -> Unit = { _, _ -> }
    var alUsarLapiz: () -> Unit = {}
    var alCambiarVista: () -> Unit = {}

    // ------------------------------------------------------------ dónde está la hoja
    var escala = 1f; private set
    var ox = 0f; private set
    var oy = 0f; private set
    private var acomodada = false
    private var animacion: ValueAnimator? = null
    val hoja get() = lamina.hoja

    fun mostrar(h: Hoja) {
        val previa = lamina.hoja
        val otra = previa?.let { it.id != h.id || it.papel.ancho != h.papel.ancho || it.papel.alto != h.papel.alto } ?: true
        lamina.mostrar(h)
        if (otra) { acomodada = false; acomodar() }
        if (previa != null && previa.id != h.id && !sinAnimacion) { alpha = 0.25f; translationX = sentido * dp(40f); animate().alpha(1f).translationX(0f).setDuration(210).setInterpolator(DecelerateInterpolator(1.6f)).start() }
        prepararSilueta()
        invalidate()
    }

    private fun ajuste(h: Hoja): Float { val k = (width - dp(20f)) / h.papel.ancho; val todo = (height - margenAbajo - dp(20f)) / h.papel.alto; return min(k, todo * 1.75f) }
    private fun minima(h: Hoja) = min((width - dp(8f)) / h.papel.ancho, (height - margenAbajo - dp(8f)) / h.papel.alto) * 0.9f

    /** Acomoda la hoja al ancho, empezando por arriba. */
    fun acomodar(suave: Boolean = false) {
        val h = hoja ?: return
        if (width == 0 || height == 0) return
        val k = ajuste(h)
        val x = (width - h.papel.ancho * k) / 2; val y = max(dp(10f), (height - margenAbajo - h.papel.alto * k) / 2)
        if (suave && acomodada) irA(k, x, y) else { escala = k; ox = x; oy = y; limitar(); lamina.afinar(width, height, escala, ox, oy) }
        acomodada = true
    }

    private fun irA(k: Float, x: Float, y: Float, alTerminar: () -> Unit = {}) {
        animacion?.cancel()
        val k0 = escala; val x0 = ox; val y0 = oy
        animacion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240; interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { val t = it.animatedValue as Float; escala = k0 * (k / k0).pow(t); ox = x0 + (x - x0) * t; oy = y0 + (y - y0) * t; limitar(); if (t == 1f) { quieta(); alTerminar() } }
            start()
        }
    }

    /** Acerca o aleja en pasos, para quien no puede usar dos dedos. */
    fun acercar(factor: Float) { val h = hoja ?: return; val k = (escala * factor).coerceIn(minima(h), maxima()); val cx = width / 2f; val cy = height / 2f; irA(k, cx - (cx - ox) * k / escala, cy - (cy - oy) * k / escala) }

    /** Lleva a la vista una zona de la hoja; si [alto] es distinto de cero, deja libre esa parte de abajo. */
    fun asomar(m: Marco, alto: Int = 0) {
        val y0 = m.y0 * escala + oy; val y1 = m.y1 * escala + oy; val libre = height - max(alto, margenAbajo) - dp(24f)
        val x0 = m.x0 * escala + ox; val x1 = m.x1 * escala + ox
        val dy = if (y1 > libre) max(libre - y1, dp(24f) - y0) else if (y0 < dp(12f)) dp(24f) - y0 else 0f
        val dx = if (x0 < dp(8f)) dp(16f) - x0 else if (x1 > width - dp(8f)) max(width - dp(16f) - x1, dp(16f) - x0) else 0f
        holguraAbajo = max(holguraAbajo, alto)
        if (dx != 0f || dy != 0f) irA(escala, ox + dx, oy + dy)
    }
    private var holguraAbajo = 0
    fun soltarHolgura() { holguraAbajo = 0; limitar(); quieta() }

    private fun maxima() = max(8f, minima(hoja!!) * 10)
    private fun limitar() {
        val h = hoja ?: return
        if (width == 0) return
        val w = h.papel.ancho * escala; val a = h.papel.alto * escala; val m = dp(14f); val abajo = height - max(margenAbajo, holguraAbajo)
        ox = if (w + 2 * m <= width) (width - w) / 2 else ox.coerceIn(width - m - w, m)
        oy = if (a + 2 * m <= abajo) (abajo - a) / 2 else oy.coerceIn(abajo - m - a, m)
        invalidate()
        alCambiarVista()
    }
    /** Terminó el movimiento: vale la pena pintar de cerca lo que quedó a la vista. */
    private fun quieta() { lamina.afinar(width, height, escala, ox, oy) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (hoja == null) return
        // al abrirse el teclado solo cambia el alto: la hoja no debe saltar
        if (!acomodada || w != ow) { acomodada = false; acomodar() } else { limitar(); quieta() }
    }
    override fun onDetachedFromWindow() { animacion?.cancel(); cerrando?.cancel(); super.onDetachedFromWindow() }

    fun enPantalla(x: Float, y: Float) = x * escala + ox to y * escala + oy
    private fun hx(x: Float) = (x - ox) / escala
    private fun hy(y: Float) = (y - oy) / escala
    private fun centro() = hx(width / 2f) to hy(height / 2f)
    /** Punto de la hoja que está en medio de lo que se ve: ahí cae lo que se inserta. */
    fun centroVisible(): Pair<Float, Float> { val h = hoja ?: return 0f to 0f; val y = hy((height - margenAbajo) / 2f); return hx(width / 2f).coerceIn(0f, h.papel.ancho) to y.coerceIn(0f, h.papel.alto) }

    // ------------------------------------------------------------ elegir y mover
    private var silueta: Lamina.Silueta? = null
    private var haciendo: Job? = null
    private var mueve = Afin()
    private var moviendo = false
    private var agarre = Agarre.Nada
    private var senales = emptyList<Senal>()
    private var movidos: Map<Long, Elemento> = emptyMap()
    private var punta0 = 0f to 0f

    private enum class Agarre { Nada, Cuerpo, NO, NE, SE, SO, N, E, S, O, Giro, Inicio, Fin }

    private fun elegidos() = hoja?.elementos?.filter { it.id in seleccion }.orEmpty()

    private fun prepararSilueta() {
        if (moviendo) return
        haciendo?.cancel()
        if (seleccion.isEmpty()) { silueta = null; return }
        haciendo = alcance.launch { silueta = lamina.silueta(seleccion, escala) }
    }

    /** El marco de lo que se acaba de elegir o insertar llega desde un poco más afuera y sus agarres crecen: se nota qué quedó en la mano. */
    private var marco = 1f
    private var cerrando: ValueAnimator? = null
    private fun cerrarMarco() {
        cerrando?.cancel()
        if (sinAnimacion || moviendo) { marco = 1f; return }
        cerrando = ValueAnimator.ofFloat(0f, 1f).apply { duration = 170; interpolator = DecelerateInterpolator(1.8f); addUpdateListener { marco = it.animatedValue as Float; invalidate() }; start() }
    }

    /** Caja de lo elegido con su giro: un solo objeto conserva el suyo; varios comparten una derecha. */
    private class Caja(val m: Marco, val giro: Float) {
        private val g = Afin.girar(giro, m.cx, m.cy)
        fun punto(u: Float, v: Float): Pair<Float, Float> { val x = m.x0 + u * m.ancho; val y = m.y0 + v * m.alto; return g.x(x, y) to g.y(x, y) }
    }
    private fun caja(l: List<Elemento> = elegidos()): Caja? {
        val uno = l.singleOrNull()
        if (uno is Objeto) return Caja(Marco(uno.x, uno.y, uno.x + uno.ancho, uno.y + uno.alto), uno.giro)
        return Marco.de(l.map { it.marco })?.let { Caja(it, 0f) }
    }

    /** Un texto o unos trazos se marcan con algo de aire: los agarres no deben tapar la primera letra. */
    private fun aire(l: List<Elemento>) = if (l.singleOrNull().let { it is Letrero || it is Rasgo } || l.size > 1) dp(8f) / escala else 0f

    private fun agarres(c: Caja): List<Pair<Agarre, Pair<Float, Float>>> {
        val uno = elegidos().singleOrNull()
        val a = aire(elegidos()); val eu = a / max(1f, c.m.ancho); val ev = a / max(1f, c.m.alto)
        fun p(u: Float, v: Float) = c.punto(if (u == 0f) -eu else if (u == 1f) 1f + eu else u, if (v == 0f) -ev else if (v == 1f) 1f + ev else v)
        if (uno is Linea) return listOf(Agarre.Inicio to (uno.x0 to uno.y0), Agarre.Fin to (uno.x1 to uno.y1))
        val l = arrayListOf(Agarre.NO to p(0f, 0f), Agarre.NE to p(1f, 0f), Agarre.SE to p(1f, 1f), Agarre.SO to p(0f, 1f))
        if (uno is MarcaDeAudio) return emptyList()
        if (uno is Figura || uno is Rasgo) l += listOf(Agarre.N to p(.5f, 0f), Agarre.E to p(1f, .5f), Agarre.S to p(.5f, 1f), Agarre.O to p(0f, .5f))
        if (uno is Letrero && !uno.manuscrito) l += listOf(Agarre.E to p(1f, .5f), Agarre.O to p(0f, .5f))
        val (x, y) = p(.5f, 0f); val r = Math.toRadians(c.giro.toDouble() - 90)
        l += Agarre.Giro to (x + (dp(34f) / escala * cos(r)).toFloat() to y + (dp(34f) / escala * sin(r)).toFloat())
        return l
    }

    private fun agarreEn(x: Float, y: Float): Agarre {
        val c = caja() ?: return Agarre.Nada
        val r = dp(22f)
        agarres(c).minByOrNull { (_, p) -> hypot(p.first * escala + ox - x, p.second * escala + oy - y) }?.let { (a, p) -> if (hypot(p.first * escala + ox - x, p.second * escala + oy - y) < r) return a }
        val g = Afin.girar(-c.giro, c.m.cx, c.m.cy); val px = hx(x); val py = hy(y); val aire = dp(8f) / escala
        return if (c.m.mas(aire).contiene(g.x(px, py), g.y(px, py))) Agarre.Cuerpo else Agarre.Nada
    }

    /** Qué transformación corresponde a jalar un agarre desde donde se tocó hasta (x, y), en medidas de hoja. */
    private fun jalar(x: Float, y: Float) {
        val h = hoja ?: return
        val l = elegidos()
        val c = caja(l) ?: return
        val (sx, sy) = punta0
        val cerca = dp(7f) / escala
        senales = emptyList()
        when (agarre) {
            Agarre.Cuerpo -> { val m = Marco.de(l.map { it.marco })!!; val r = Iman.mover(m, x - sx, y - sy, h, seleccion, ayudas, cerca); senales = r.senales; mueve = Afin.mover(r.dx, r.dy) }
            Agarre.Giro -> {
                val a0 = atan2(sy - c.m.cy, sx - c.m.cx); val a1 = atan2(y - c.m.cy, x - c.m.cx)
                var g = Math.toDegrees((a1 - a0).toDouble()).toFloat()
                val final = ((c.giro + g) % 360 + 360) % 360
                val recto = (final / 15f).roundToInt() * 15f
                if (abs(final - recto) < 3f) g += recto - final          // se detiene un poco en los ángulos redondos
                mueve = Afin.girar(g, c.m.cx, c.m.cy)
            }
            Agarre.Inicio, Agarre.Fin -> {
                val u = l.single() as Linea
                val r = Iman.punto(x, y, h, seleccion, ayudas, cerca); senales = r.senales
                val px = x + r.dx; val py = y + r.dy
                val otro = Lazo.enPunto(h.copy(elementos = h.elementos.filter { it.id != u.id && it is Objeto }), x, y, dp(10f) / escala)
                val a = if (agarre == Agarre.Inicio) u.copy(x0 = px, y0 = py, desde = otro?.id ?: 0) else u.copy(x1 = px, y1 = py, hasta = otro?.id ?: 0)
                val por = h.elementos.associateBy { it.id }
                movidos = mapOf(u.id to (if (a.esConector) Conexiones.acomodar(a, por[a.desde], por[a.hasta]) else a))
                invalidate(); return
            }
            Agarre.Nada -> return
            else -> {
                // en los ejes propios de la caja, dejando quieto el lado de enfrente
                val g = Afin.girar(-c.giro, c.m.cx, c.m.cy)
                val px = g.x(x, y); val py = g.y(x, y); val qx = g.x(sx, sy); val qy = g.y(sx, sy)
                val izq = agarre in listOf(Agarre.NO, Agarre.SO, Agarre.O); val der = agarre in listOf(Agarre.NE, Agarre.SE, Agarre.E)
                val arr = agarre in listOf(Agarre.NO, Agarre.NE, Agarre.N); val aba = agarre in listOf(Agarre.SO, Agarre.SE, Agarre.S)
                var kx = if (izq) (c.m.ancho - (px - qx)) / c.m.ancho else if (der) (c.m.ancho + (px - qx)) / c.m.ancho else 1f
                var ky = if (arr) (c.m.alto - (py - qy)) / c.m.alto else if (aba) (c.m.alto + (py - qy)) / c.m.alto else 1f
                val chico = 14f / max(1f, min(c.m.ancho, c.m.alto))
                val esquina = (izq || der) && (arr || aba)
                val uno = l.singleOrNull()
                if (esquina && uno !is Figura) { val k = max(chico, if (abs(kx - 1) * c.m.ancho > abs(ky - 1) * c.m.alto) kx else ky); kx = k; ky = k }
                kx = max(kx, chico); ky = max(ky, chico)
                if (esquina && uno is Figura) { val w = c.m.ancho * kx; val a = c.m.alto * ky; if (abs(w - a) < cerca * 1.6f) { val m = (w + a) / 2; kx = m / c.m.ancho; ky = m / c.m.alto } }
                val fx = if (izq) c.m.x1 else if (der) c.m.x0 else c.m.cx; val fy = if (arr) c.m.y1 else if (aba) c.m.y0 else c.m.cy
                val ida = Afin.girar(-c.giro, c.m.cx, c.m.cy); val vuelta = Afin.girar(c.giro, c.m.cx, c.m.cy)
                mueve = ida.luego(Afin.escalar(kx, ky, fx, fy)).luego(vuelta)
            }
        }
        // un objeto solo se vuelve a dibujar en cada cuadro; lo demás se ve con su silueta
        movidos = l.associate { it.id to it.mover(mueve) }
        invalidate()
    }

    private fun soltarAgarre() {
        val h = hoja
        val hubo = moviendo && h != null && movidos.isNotEmpty() && (agarre == Agarre.Inicio || agarre == Agarre.Fin || !mueve.esIgual)
        senales = emptyList()
        if (hubo) {
            alMover(movidos)
            // la silueta se queda hasta que la hoja ya se ve con el cambio: no hay un parpadeo
            post { lamina.ocultar(emptySet()); lamina.cuandoEsteAlDia { dejarDeMover() } }
        } else { lamina.ocultar(emptySet()); dejarDeMover() }
        agarre = Agarre.Nada
    }
    private fun dejarDeMover() { moviendo = false; mueve = Afin(); movidos = emptyMap(); prepararSilueta(); invalidate() }

    // ------------------------------------------------------------ gestos
    private enum class Gesto { Nada, Trazo, Goma, Lazo, Recuadro, Figura, Recorrer, Pellizco, Agarre, Toque, Regla, Guia }

    private var gesto = Gesto.Nada
    private var puntero = -1
    private var conLapiz = false
    private var ultimoLapiz = 0L
    private var bajoX = 0f; private var bajoY = 0f; private var arrastro = false; private var bajoEn = 0L
    private var fx = 0f; private var fy = 0f; private var separacion = 1f; private var angulo = 0f
    private var marcaGesto = Any()
    private val lazo = ArrayList<Float>()
    private var regla: Regla? = null
    private var guiaTomada = -1

    // el trazo en curso: puntos crudos (hoja, presión, grosor) y la curva suave que ya se entregó
    private var curva = FloatArray(4096); private var nCurva = 0
    private var ax = 0f; private var ay = 0f; private var ap = 0f; private var ag = 0f      // último punto crudo
    private var mx = 0f; private var my = 0f; private var mp = 0f; private var mg = 0f      // último medio
    private var crudos = 0
    private var velocidad = 0f; private var ultimoMs = 0L
    private var presion = 0f; private var ancho = 0f
    private var orilla = 0
    private var semilla = 0

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val h = hoja ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                animacion?.cancel()
                val tipo = e.getToolType(0)
                conLapiz = tipo == MotionEvent.TOOL_TYPE_STYLUS || tipo == MotionEvent.TOOL_TYPE_ERASER
                // la palma suele caer junto con la punta
                if (!conLapiz && e.eventTime - ultimoLapiz < 450) { gesto = Gesto.Nada; return true }
                if (conLapiz) { alUsarLapiz(); ultimoLapiz = e.eventTime }
                puntero = e.getPointerId(0)
                bajoX = e.x; bajoY = e.y; fx = e.x; fy = e.y; arrastro = false; bajoEn = e.eventTime; marcaGesto = Any()
                requestUnbufferedDispatch(e)
                empezarGesto(e, h, tipo)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!conLapiz) {
                // un segundo dedo quiere mover la hoja: lo que llevaba el primero no era escritura
                if (gesto == Gesto.Trazo && e.eventTime - bajoEn > 420 && nCurva > 24) return true
                val enRegla = gesto == Gesto.Regla
                cancelar()
                gesto = if (enRegla) Gesto.Regla else Gesto.Pellizco
                fx = (e.getX(0) + e.getX(1)) / 2; fy = (e.getY(0) + e.getY(1)) / 2
                separacion = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)
                angulo = Math.toDegrees(atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)).toDouble()).toFloat()
            }
            MotionEvent.ACTION_MOVE -> mover(e, h)
            MotionEvent.ACTION_POINTER_UP -> if (gesto == Gesto.Pellizco || gesto == Gesto.Regla) {
                val queda = if (e.actionIndex == 0) 1 else 0
                fx = e.getX(queda); fy = e.getY(queda); puntero = e.getPointerId(queda)
                if (e.pointerCount <= 2 && gesto == Gesto.Pellizco) { gesto = Gesto.Recorrer; arrastro = true }
            }
            MotionEvent.ACTION_UP -> { terminar(e, h); performClick() }
            MotionEvent.ACTION_CANCEL -> cancelar()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    private fun empezarGesto(e: MotionEvent, h: Hoja, tipo: Int) {
        val x = hx(e.x); val y = hy(e.y)
        val goma = tipo == MotionEvent.TOOL_TYPE_ERASER || (conLapiz && e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0)
        val recorre = modo == Modo.Mano || (soloLapiz && !conLapiz)
        regla?.let { r -> if (!conLapiz && r.encima(x, y)) { gesto = Gesto.Regla; return } }
        if (!conLapiz && ayudas.verGuias) h.guias.indexOfFirst { g -> abs((if (g.vertical) g.en * escala + ox - e.x else g.en * escala + oy - e.y)) < dp(9f) && (if (g.vertical) e.y < dp(46f) || modo == Modo.Lazo || modo == Modo.Recuadro else e.x < dp(46f) || modo == Modo.Lazo || modo == Modo.Recuadro) }.takeIf { it >= 0 }?.let { guiaTomada = it; gesto = Gesto.Guia; return }
        if (goma) { gesto = Gesto.Goma; borrarEn(x, y, x, y, h); return }
        // lo elegido se puede mover también con el dedo aunque solo escriba el lápiz
        if (seleccion.isNotEmpty() && (modo == Modo.Lazo || modo == Modo.Recuadro)) { val a = agarreEn(e.x, e.y); if (a != Agarre.Nada) { gesto = Gesto.Agarre; agarre = a; punta0 = x to y; return } }
        if (recorre) { gesto = Gesto.Recorrer; return }
        when (modo) {
            Modo.Escribir -> {
                val p = regla?.apoyo(x, y, dp(20f) / escala) ?: 0
                orilla = p
                semilla = Random.nextInt(1, 1_000_000)
                gesto = if (lamina.empezarTrazo(perfil, semilla, escala, ox, oy)) Gesto.Trazo else Gesto.Nada
                nCurva = 0; crudos = 0; velocidad = 0f; ultimoMs = e.eventTime
                if (gesto == Gesto.Trazo) punto(e.x, e.y, e.getPressure(0), inclinacion(e, 0), e.eventTime)
            }
            Modo.Borrar, Modo.BorrarParte -> { gesto = Gesto.Goma; borrarEn(x, y, x, y, h) }
            Modo.Lazo, Modo.Recuadro -> { gesto = Gesto.Toque; lazo.clear(); lazo.add(x); lazo.add(y) }
            Modo.Texto -> gesto = Gesto.Toque
            Modo.Figura, Modo.Linea -> { gesto = Gesto.Figura; val r = Iman.punto(x, y, h, emptySet(), ayudas, dp(7f) / escala); punta0 = x + r.dx to y + r.dy; figura = null }
            Modo.Mano -> gesto = Gesto.Recorrer
        }
        invalidate()
    }

    private var figura: Elemento? = null

    private fun mover(e: MotionEvent, h: Hoja) {
        if (hypot(e.x - bajoX, e.y - bajoY) > dp(8f)) arrastro = true
        when (gesto) {
            Gesto.Trazo -> {
                val i = e.findPointerIndex(puntero)
                if (i < 0) return
                for (k in 0 until e.historySize) punto(e.getHistoricalX(i, k), e.getHistoricalY(i, k), e.getHistoricalPressure(i, k), inclinacion(e, i, k), e.getHistoricalEventTime(k))
                punto(e.getX(i), e.getY(i), e.getPressure(i), inclinacion(e, i), e.eventTime)
                entregar()
                invalidate()
            }
            Gesto.Goma -> { val x = hx(e.x); val y = hy(e.y); borrarEn(hx(fx), hy(fy), x, y, h); fx = e.x; fy = e.y; invalidate() }
            Gesto.Recorrer -> { if (arrastro) { ox += e.x - fx; oy += e.y - fy; limitar() }; fx = e.x; fy = e.y }
            Gesto.Pellizco -> if (e.pointerCount >= 2) {
                val x = (e.getX(0) + e.getX(1)) / 2; val y = (e.getY(0) + e.getY(1)) / 2
                val s = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)
                val k = (escala * s / separacion).coerceIn(minima(h), maxima())
                ox = x - (fx - ox) * k / escala; oy = y - (fy - oy) * k / escala
                escala = k; fx = x; fy = y; separacion = s
                limitar()
            }
            Gesto.Toque -> if (arrastro) {
                if (modo == Modo.Lazo) gesto = Gesto.Lazo else if (modo == Modo.Recuadro) gesto = Gesto.Recuadro else { gesto = Gesto.Recorrer; return }
                if (seleccion.isNotEmpty()) alElegir(emptySet())
                mover(e, h)
            }
            Gesto.Lazo -> { lazo.add(hx(e.x)); lazo.add(hy(e.y)); invalidate() }
            Gesto.Recuadro -> { val x0 = hx(bajoX); val y0 = hy(bajoY); val x1 = hx(e.x); val y1 = hy(e.y); lazo.clear(); lazo.addAll(listOf(x0, y0, x1, y0, x1, y1, x0, y1)); invalidate() }
            Gesto.Figura -> {
                val r = Iman.punto(hx(e.x), hy(e.y), h, emptySet(), ayudas, dp(7f) / escala); senales = r.senales
                fx = e.x; fy = e.y
                fin = hx(e.x) + r.dx to hy(e.y) + r.dy
                figura = if (arrastro) muestraFigura(punta0.first, punta0.second, fin.first, fin.second) else null
                invalidate()
            }
            Gesto.Agarre -> if (arrastro) { if (!moviendo) { moviendo = true; lamina.ocultar(seleccion) }; jalar(hx(e.x), hy(e.y)) }
            Gesto.Regla -> regla?.let { r ->
                regla = if (e.pointerCount >= 2) {
                    val a = Math.toDegrees(atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)).toDouble()).toFloat()
                    val x = (e.getX(0) + e.getX(1)) / 2; val y = (e.getY(0) + e.getY(1)) / 2
                    val g = r.giro + a - angulo; angulo = a
                    r.copy(x = r.x + (x - fx) / escala, y = r.y + (y - fy) / escala, giro = g).also { fx = x; fy = y }
                } else r.copy(x = r.x + (e.x - fx) / escala, y = r.y + (e.y - fy) / escala).also { fx = e.x; fy = e.y }
                invalidate()
            }
            Gesto.Guia -> if (arrastro) h.guias.getOrNull(guiaTomada)?.let { g -> guiaEn = if (g.vertical) hx(e.x) else hy(e.y); invalidate() }
            Gesto.Nada -> Unit
        }
    }
    private var fin = 0f to 0f
    private var guiaEn: Float? = null

    private fun terminar(e: MotionEvent, h: Hoja) {
        if (conLapiz) ultimoLapiz = e.eventTime
        when (gesto) {
            Gesto.Trazo -> terminarTrazo(h, e)
            Gesto.Recorrer, Gesto.Pellizco -> { if (!arrastro && gesto == Gesto.Recorrer) tocar(h, e) ; quieta() }
            Gesto.Toque -> tocar(h, e)
            Gesto.Lazo, Gesto.Recuadro -> { val s = Lazo.dentro(h, lazo.toFloatArray()); lazo.clear(); alElegir(s) }
            Gesto.Figura -> { senales = emptyList(); figura = null; if (arrastro) alDibujar(punta0.first, punta0.second, fin.first, fin.second) }
            Gesto.Agarre -> if (moviendo) soltarAgarre() else { agarre = Agarre.Nada; tocar(h, e) }
            Gesto.Regla -> regla = regla?.let { r -> val g = ((r.giro % 180) + 180) % 180; val recto = (g / 45f).roundToInt() * 45f; if (abs(g - recto) < 2.5f) r.copy(giro = recto % 180) else r }
            Gesto.Guia -> { val g = guiaEn; val i = guiaTomada; guiaEn = null; guiaTomada = -1; if (g != null) alMoverGuia(i, g.takeIf { it > 0f && it < (if (h.guias[i].vertical) h.papel.ancho else h.papel.alto) }) }
            Gesto.Goma, Gesto.Nada -> Unit
        }
        gesto = Gesto.Nada
        invalidate()
    }

    private fun tocar(h: Hoja, e: MotionEvent) {
        val x = hx(e.x); val y = hy(e.y); val r = dp(14f) / escala
        (Lazo.enPunto(h, x, y, r) as? MarcaDeAudio)?.let { if (modo != Modo.Lazo && modo != Modo.Recuadro) { alTocarAudio(it); return } }
        when (modo) {
            Modo.Lazo, Modo.Recuadro -> { val t = Lazo.enPunto(h, x, y, r); if (t is Letrero && t.id in seleccion && seleccion.size == 1) alTocarTexto(x, y, t) else alElegir(if (t == null) emptySet() else Lazo.conGrupos(h, setOf(t.id))) }
            Modo.Texto -> alTocarTexto(x, y, h.enOrden().lastOrNull { it is Letrero && h.editable(it) && it.toca(x, y, r * 0.6f) } as Letrero?)
            else -> Unit
        }
    }

    /** Deja a medias lo que se estuviera haciendo, como si no hubiera empezado. */
    private fun cancelar() {
        if (gesto == Gesto.Trazo) lamina.cancelarVivo()
        if (moviendo) { mueve = Afin(); movidos = emptyMap(); lamina.ocultar(emptySet()); dejarDeMover() }
        lazo.clear(); figura = null; senales = emptyList(); guiaEn = null; guiaTomada = -1; agarre = Agarre.Nada; nCurva = 0
        gesto = Gesto.Nada
        invalidate()
    }

    private fun borrarEn(ax: Float, ay: Float, bx: Float, by: Float, h: Hoja) {
        val r = radioGoma / escala * densidad * 0.5f
        if (modo == Modo.BorrarParte) { alBorrarParte(ax, ay, bx, by, r, marcaGesto); return }
        val pasos = max(1, (hypot(bx - ax, by - ay) / r).toInt())
        val ids = HashSet<Long>()
        for (i in 0..pasos) { val x = ax + (bx - ax) * i / pasos; val y = ay + (by - ay) * i / pasos; h.elementos.forEach { if (it is Rasgo && it.id !in ids && h.editable(it) && it.toca(x, y, r)) ids += it.id } }
        if (ids.isNotEmpty()) alBorrar(ids, marcaGesto)
    }

    // ------------------------------------------------------------ escribir
    private fun inclinacion(e: MotionEvent, i: Int, k: Int = -1): Float = if (!conLapiz) 0f else if (k >= 0) e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i, k) else e.getAxisValue(MotionEvent.AXIS_TILT, i)

    /**
     * Un punto de la pantalla. La línea se hace curva pasando por los puntos medios, así que nunca se ven esquinas
     * aunque la pantalla entregue pocos puntos.
     */
    private fun punto(px: Float, py: Float, fuerza: Float, inclinado: Float, ms: Long) {
        var x = hx(px); var y = hy(py)
        if (orilla != 0) regla?.let { r -> val q = r.derecho(x, y, orilla, (punta?.radio ?: 2.6f) * grosor); x = q.first; y = q.second }
        val d = if (crudos == 0) 0f else hypot(x - ax, y - ay)
        if (crudos > 0 && d * escala < 0.9f) return
        val dt = max(1L, ms - ultimoMs).toFloat(); ultimoMs = ms
        velocidad += (d * escala / densidad / dt - velocidad) * 0.3f
        val grafito = punta?.esGrafito == true
        val (p, g) = Mano.fuerza(if (conLapiz) fuerza else -1f, velocidad, if (grafito) inclinado else 0f, grafito, esMarcador)
        if (crudos == 0) { presion = p * 0.86f; ancho = g * 0.92f } else { presion += (p - presion) * 0.34f; ancho += (g - ancho) * 0.34f }
        if (crudos == 0) { meter(x, y, presion, ancho); mx = x; my = y; mp = presion; mg = ancho }
        else {
            val nx = (ax + x) / 2; val ny = (ay + y) / 2; val np = (ap + presion) / 2; val ng = (ag + ancho) / 2
            if (crudos == 1) recta(mx, my, mp, mg, nx, ny, np, ng) else curva(mx, my, mp, mg, ax, ay, nx, ny, np, ng)
            mx = nx; my = ny; mp = np; mg = ng
        }
        ax = x; ay = y; ap = presion; ag = ancho
        crudos++
    }

    private var entregados = 0
    private fun meter(x: Float, y: Float, p: Float, g: Float) {
        if (nCurva == 0) entregados = 0
        if (nCurva * 4 + 4 > curva.size) curva = curva.copyOf(curva.size * 2)
        val i = nCurva * 4
        curva[i] = Puntos.lugar(x); curva[i + 1] = Puntos.lugar(y); curva[i + 2] = Puntos.presion(p); curva[i + 3] = Puntos.grosor(g)
        nCurva++
    }
    private fun paso() = max(2.2f, 2.6f / escala)
    private fun recta(x0: Float, y0: Float, p0: Float, g0: Float, x1: Float, y1: Float, p1: Float, g1: Float) {
        val n = max(1, (hypot(x1 - x0, y1 - y0) / (paso() * 3)).toInt())
        for (i in 1..n) { val t = i / n.toFloat(); meter(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, p0 + (p1 - p0) * t, g0 + (g1 - g0) * t) }
    }
    private fun curva(x0: Float, y0: Float, p0: Float, g0: Float, cx: Float, cy: Float, x1: Float, y1: Float, p1: Float, g1: Float) {
        val n = max(1, ((hypot(cx - x0, cy - y0) + hypot(x1 - cx, y1 - cy)) / paso()).toInt().coerceAtMost(60))
        for (i in 1..n) { val t = i / n.toFloat(); val u = 1 - t; meter(u * u * x0 + 2 * u * t * cx + t * t * x1, u * u * y0 + 2 * u * t * cy + t * t * y1, p0 + (p1 - p0) * t, g0 + (g1 - g0) * t) }
    }
    private fun entregar() { if (nCurva > entregados) { lamina.seguirTrazo(curva, entregados, nCurva - entregados); entregados = nCurva } }

    private fun terminarTrazo(h: Hoja, e: MotionEvent) {
        val i = e.findPointerIndex(puntero).coerceAtLeast(0)
        // sobre una grabación, un toque sin mover la hace sonar en vez de dejar un punto
        if (!arrastro) (Lazo.enPunto(h, hx(bajoX), hy(bajoY), 0f) as? MarcaDeAudio)?.let { lamina.cancelarVivo(); alTocarAudio(it); return }
        punto(e.getX(i), e.getY(i), e.getPressure(i), inclinacion(e, i), e.eventTime)
        if (crudos > 1) recta(mx, my, mp, mg, ax, ay, ap * 0.94f, ag * 0.94f)
        else if (nCurva == 1) { val r = 0.35f * (punta?.radio ?: 2.6f) * grosor; meter(ax + r, ay + r * 0.6f, ap, ag); }
        entregar()
        val id = alEscribir(curva.copyOf(nCurva * 4), semilla)
        if (id != null) lamina.terminarTrazo(id) else lamina.cancelarVivo()
        nCurva = 0
    }

    // ------------------------------------------------------------ dibujo
    private val sombra = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22000000 }
    private val azul = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AZUL; style = Paint.Style.STROKE; strokeWidth = dp(1.5f) }
    private val lleno = Paint(Paint.ANTI_ALIAS_FLAG)
    private val punteada = Paint(azul).apply { pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(4f)), 0f) }
    private val rosa = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD8418A.toInt(); strokeWidth = dp(1f) }
    private val verde = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA2AA3A3.toInt(); strokeWidth = dp(1f) }
    private val malla = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x332F63AE; strokeWidth = max(1f, dp(0.6f)) }
    private val letrita = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF59606B.toInt(); textSize = dp(9f) }
    private val filtro = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val h = hoja ?: return
        c.clipRect(0, 0, width, height)
        val x1 = ox + h.papel.ancho * escala; val y1 = oy + h.papel.alto * escala
        for (i in 1..3) c.drawRoundRect(ox - dp(i * 0.6f), oy + dp(i * 0.8f), x1 + dp(i * 0.6f), y1 + dp(i * 1.3f), dp(3f), dp(3f), sombra)
        c.save()
        c.clipRect(ox, oy, x1, y1)
        lleno.color = h.papel.color; c.drawRect(ox, oy, x1, y1, lleno)
        lamina.dibujar(c, escala, ox, oy)
        if (ayudas.cuadricula) cuadricula(c, h)
        cola(c)
        c.restore()
        if (ayudas.verGuias) h.guias.forEachIndexed { i, g -> val v = if (i == guiaTomada) guiaEn ?: g.en else g.en; if (g.vertical) c.drawLine(v * escala + ox, 0f, v * escala + ox, height.toFloat(), verde) else c.drawLine(0f, v * escala + oy, width.toFloat(), v * escala + oy, verde) }
        lazoYFiguras(c, h)
        senales.forEach { s -> if (s.vertical) c.drawLine(s.en * escala + ox, s.desde * escala + oy, s.en * escala + ox, s.hasta * escala + oy, rosa) else c.drawLine(s.desde * escala + ox, s.en * escala + oy, s.hasta * escala + ox, s.en * escala + oy, rosa) }
        eleccion(c, h)
        regla?.let { reglaEn(c, it) }
        if (ayudas.medidas) medidas(c, h)
        if (gesto == Gesto.Goma) { val r = radioGoma * densidad * 0.5f; c.drawCircle(fx, fy, r, Paint(azul).apply { color = 0xFFC43D4B.toInt() }) }
    }

    /** El último pedacito, entre lo que ya está escrito y el dedo: se ve enseguida aunque la curva todavía no llegue ahí. */
    private fun cola(c: Canvas) {
        val p = punta ?: return
        if (gesto != Gesto.Trazo || crudos < 2) return
        lleno.color = p.color; lleno.alpha = if (esMarcador) 60 else if (p.esGrafito) 120 else 235
        lleno.style = Paint.Style.STROKE; lleno.strokeCap = Paint.Cap.BUTT; lleno.strokeWidth = p.radio * grosor * ag * 2f * escala * 0.8f
        c.drawLine(mx * escala + ox, my * escala + oy, ax * escala + ox, ay * escala + oy, lleno)
        lleno.style = Paint.Style.FILL; lleno.alpha = 255
    }

    private fun cuadricula(c: Canvas, h: Hoja) {
        val s = ayudas.paso * escala
        if (s < dp(5f)) return
        var x = ox; while (x <= ox + h.papel.ancho * escala) { if (x > -1 && x < width) c.drawLine(x, max(0f, oy), x, min(height.toFloat(), oy + h.papel.alto * escala), malla); x += s }
        var y = oy; while (y <= oy + h.papel.alto * escala) { if (y > -1 && y < height) c.drawLine(max(0f, ox), y, min(width.toFloat(), ox + h.papel.ancho * escala), y, malla); y += s }
    }

    private fun lazoYFiguras(c: Canvas, h: Hoja) {
        if (lazo.size >= 6 && (gesto == Gesto.Lazo || gesto == Gesto.Recuadro)) {
            val p = Path().apply { moveTo(lazo[0] * escala + ox, lazo[1] * escala + oy); for (i in 2 until lazo.size - 1 step 2) lineTo(lazo[i] * escala + ox, lazo[i + 1] * escala + oy); if (gesto == Gesto.Recuadro) close() }
            lleno.color = 0x142F63AE; c.drawPath(p, lleno)
            c.drawPath(p, punteada)
        }
        figura?.let { f -> suelto(c, h, listOf(f)) }
    }

    /** Dibuja unos elementos que todavía no están en la hoja. */
    private fun suelto(c: Canvas, h: Hoja, l: List<Elemento>) { c.save(); c.translate(ox, oy); c.scale(escala, escala); l.forEach { lamina.boceto(c, it, escala) }; c.restore() }

    private fun eleccion(c: Canvas, h: Hoja) {
        if (seleccion.isEmpty()) return
        val l = if (moviendo && movidos.isNotEmpty()) movidos.values.toList() else elegidos()
        if (l.isEmpty()) return
        if (moviendo) {
            // figuras y textos se redibujan al vuelo; trazos, fotos y conjuntos se mueven con su imagen
            val sencillo = l.singleOrNull()?.let { it is Figura || it is Linea || (it is Letrero && !it.manuscrito) } ?: false
            val s = silueta
            if (sencillo) suelto(c, h, l)
            else if (s != null) { c.save(); c.translate(ox, oy); c.scale(escala, escala); c.concat(Matrix().apply { setValues(floatArrayOf(mueve.a, mueve.c, mueve.e, mueve.b, mueve.d, mueve.f, 0f, 0f, 1f)) }); c.drawBitmap(s.imagen, s.aHoja, filtro); c.restore() }
            // los conectores siguen al objeto mientras se arrastra
            val por = (h.elementos.associateBy { it.id }) + movidos
            suelto(c, h, h.elementos.filter { it is Linea && it.esConector && it.id !in seleccion && (it.desde in seleccion || it.hasta in seleccion) }.map { it as Linea; Conexiones.acomodar(it, por[it.desde], por[it.hasta]) })
        }
        val caja = caja(l) ?: return
        val fuera = aire(l) + (1 - marco) * dp(11f) / escala
        val eu = fuera / max(1f, caja.m.ancho); val ev = fuera / max(1f, caja.m.alto)
        if (l.singleOrNull() !is Linea) {
            val p = Path().apply { listOf(-eu to -ev, 1f + eu to -ev, 1f + eu to 1f + ev, -eu to 1f + ev).forEachIndexed { i, (u, v) -> val (x, y) = caja.punto(u, v); if (i == 0) moveTo(x * escala + ox, y * escala + oy) else lineTo(x * escala + ox, y * escala + oy) }; close() }
            c.drawPath(p, if (l.size > 1) punteada else azul)
        }
        if (moviendo && agarre == Agarre.Cuerpo) return
        for ((a, q) in agarres(caja)) {
            val x = q.first * escala + ox; val y = q.second * escala + oy
            if (a == Agarre.Giro) { val (tx, ty) = caja.punto(.5f, -ev); c.drawLine(tx * escala + ox, ty * escala + oy, x, y, azul) }
            val lado = a == Agarre.N || a == Agarre.S || a == Agarre.E || a == Agarre.O
            lleno.color = if (a == Agarre.Giro) AZUL else -1
            val r = dp(if (lado) 4.5f else 6.5f) * (0.35f + 0.65f * marco)
            c.drawCircle(x, y, r, lleno); c.drawCircle(x, y, r, azul)
        }
    }

    private fun reglaEn(c: Canvas, r: Regla) {
        c.save()
        c.translate(r.x * escala + ox, r.y * escala + oy); c.rotate(r.giro); c.scale(escala, escala)
        val l = Regla.LARGO / 2; val m = Regla.MEDIO
        lleno.color = 0xD9F3E3AE.toInt(); c.drawRoundRect(-l, -m, l, m, 8f, 8f, lleno)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC6B5518.toInt(); strokeWidth = 1.6f; textSize = 24f; textAlign = Paint.Align.CENTER }
        c.drawLine(-l, -m, l, -m, t); c.drawLine(-l, m, l, m, t)
        val n = (l * 2 / PX_MM).toInt()
        for (i in 0..n) { val x = -l + i * PX_MM; val a = if (i % 10 == 0) 24f else if (i % 5 == 0) 16f else 9f; c.drawLine(x, -m, x, -m + a, t); c.drawLine(x, m, x, m - a, t); if (i % 10 == 0 && i > 0 && i < n) c.drawText("${i / 10}", x, 8f, t) }
        val g = ((r.giro % 180) + 180) % 180
        t.textSize = 30f; t.isFakeBoldText = true; c.drawText("${(if (g > 90) 180 - g else g).roundToInt()}°", l - 60f, 10f, t)
        c.restore()
    }

    /** Orillas graduadas en centímetros, contados desde la esquina de la hoja. */
    private fun medidas(c: Canvas, h: Hoja) {
        val a = dp(20f)
        lleno.color = 0xF2FFFFFF.toInt(); c.drawRect(0f, 0f, width.toFloat(), a, lleno); c.drawRect(0f, a, a, height.toFloat(), lleno)
        val s = PX_MM * escala
        val salto = if (s * 10 < dp(14f)) 50 else if (s * 5 < dp(12f)) 10 else if (s < dp(3f)) 5 else 1
        var i = 0
        while (i * PX_MM <= h.papel.ancho) { val x = ox + i * s; if (x > a && x < width) { val l = if (i % 10 == 0) a * 0.55f else a * 0.28f; c.drawLine(x, a, x, a - l, letrita); if (i % (if (salto >= 50) 50 else 10) == 0) c.drawText("${i / 10}", x + dp(2f), dp(9f), letrita) }; i += salto }
        i = 0
        while (i * PX_MM <= h.papel.alto) { val y = oy + i * s; if (y > a && y < height) { val l = if (i % 10 == 0) a * 0.55f else a * 0.28f; c.drawLine(a, y, a - l, y, letrita); if (i % (if (salto >= 50) 50 else 10) == 0) c.drawText("${i / 10}", dp(2f), y + dp(9f), letrita) }; i += salto }
        c.drawLine(a, a, width.toFloat(), a, letrita); c.drawLine(a, a, a, height.toFloat(), letrita)
        caja()?.let { b -> lleno.color = 0x552F63AE; c.drawRect(b.m.x0 * escala + ox, a * 0.7f, b.m.x1 * escala + ox, a, lleno); c.drawRect(a * 0.7f, b.m.y0 * escala + oy, a, b.m.y1 * escala + oy, lleno) }
    }

    /** Rectángulo de la pantalla que ocupa lo elegido, para poner cerca sus opciones. */
    fun zonaElegida(): RectF? = Marco.de(elegidos().map { it.marco })?.let { RectF(it.x0 * escala + ox, it.y0 * escala + oy, it.x1 * escala + ox, it.y1 * escala + oy) }

    companion object { private const val AZUL = 0xFF2F63AE.toInt() }
}

/** De la fuerza y la velocidad de la mano a la presión y el grosor del trazo. */
internal object Mano {
    /** [fuerza] de 0 a 1, o -1 si la pantalla no la mide. [velocidad] en dp por milisegundo. [inclinado] en radianes: 0 es el lápiz parado. */
    fun fuerza(fuerza: Float, velocidad: Float, inclinado: Float, grafito: Boolean, marcador: Boolean): Pair<Float, Float> {
        if (marcador) return 0.8f to 1f
        val rapido = min(1f, velocidad / 1.7f)
        if (fuerza < 0f) return if (grafito) 0.86f - 0.24f * rapido to 1.08f - 0.20f * rapido else 0.84f to 1.12f - 0.36f * rapido
        val f = fuerza.coerceIn(0f, 1f).pow(0.8f)
        if (!grafito) return 0.70f + 0.25f * f to 0.58f + 0.82f * f
        // acostado, el lápiz pinta con el costado de la mina: más ancho y más claro, para sombrear
        val lado = ((inclinado - 0.62f) / 0.60f).coerceIn(0f, 1f)
        return (0.24f + 0.90f * f) * (1f - 0.42f * lado) to (0.80f + 0.42f * f) * (1f + 5.5f * lado * lado)
    }
}
