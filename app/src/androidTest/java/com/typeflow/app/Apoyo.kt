package com.typeflow.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.typeflow.app.datos.Perfil
import com.typeflow.app.lienzo.HojaPractica
import com.typeflow.app.lienzo.Muestra
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.lienzo.cajaDe
import com.typeflow.app.motor.Motor
import com.typeflow.app.pantallas.ALTO_PRACTICA
import com.typeflow.app.pantallas.Ejercicio
import com.typeflow.app.pantallas.Practica
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

internal typealias Regla = AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>

internal val contexto: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
internal val nucleo: Nucleo get() = (contexto.applicationContext as TypeflowApp).nucleo

/** Foto de la pantalla completa. Se revisan a ojo después de cada corrida. */
internal fun tomarCaptura(nombre: String) {
    val prefijo = InstrumentationRegistry.getArguments().getString("prefijo").orEmpty()
    val b = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
    val f = File(File(contexto.filesDir, "capturas").apply { mkdirs() }, "$prefijo$nombre.jpg")
    f.outputStream().use { b.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.JPEG, 90, it) }
}

/** Deja pasar tiempo de verdad para los dos relojes: el del teléfono y el de Compose, que en las pruebas va aparte. */
internal fun Regla.pausa(ms: Long) {
    val fin = SystemClock.uptimeMillis() + ms
    do { waitForIdle(); mainClock.advanceTimeBy(48); Thread.sleep(30) } while (SystemClock.uptimeMillis() < fin)
    waitForIdle()
}

internal fun Regla.captura(nombre: String, espera: Long = 450) { pausa(espera); tomarCaptura(nombre) }

internal fun Regla.esperar(que: String, segundos: Int = 40, f: () -> Boolean) {
    try {
        waitUntil(segundos * 1000L) { runCatching(f).getOrDefault(false) }
    } catch (e: Throwable) {
        tomarCaptura("FALLA_" + que.replace(Regex("[^\\p{L}0-9]+"), "_").take(40))
        throw AssertionError("No llegó: $que", e)
    }
    waitForIdle()
}

/** Pulsa en cuanto el botón aparece y se puede usar, como haría una persona. */
internal fun Regla.pulsar(que: SemanticsMatcher) {
    val listo = que and hasClickAction() and isEnabled()
    esperar("poder pulsar ${que.description}") { onAllNodes(listo).fetchSemanticsNodes().isNotEmpty() }
    // si está más abajo en una pantalla que se desplaza, primero se llega hasta él
    runCatching { onAllNodes(listo).onFirst().performScrollTo() }
    onAllNodes(listo).onFirst().performClick()
    waitForIdle()
}

/** Lleva un control deslizante a esa parte de su largo, con el dedo. */
internal fun Regla.deslizar(etiqueta: String, hasta: Float) {
    val nodo = onNode(hasContentDescription("$etiqueta:", substring = true))
    nodo.performScrollTo()
    nodo.performTouchInput { down(Offset(width * 0.3f, centerY)); for (i in 1..12) moveTo(Offset(width * (0.3f + (hasta - 0.3f) * i / 12), centerY), 24); up() }
    waitForIdle()
}

/** La vista de Android que hay debajo de la interfaz: sabe dónde cae cada punto de la hoja. */
internal fun <T : View> Regla.vista(clase: Class<T>): T {
    fun buscar(v: View): View? = if (clase.isInstance(v)) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { buscar(g.getChildAt(it)) } }
    // también se llama desde dentro de runOnIdle, que ya está en el hilo de la pantalla
    val v = (if (Looper.myLooper() == Looper.getMainLooper()) buscar(activity.window.decorView) else runOnIdle { buscar(activity.window.decorView) }) ?: throw AssertionError("No está ${clase.simpleName}")
    return clase.cast(v)!!
}

/** El trozo de pantalla donde está un texto, tal como lo ve la persona: si algo lo tapa, se nota. */
internal fun Regla.comoSeVe(texto: String): Bitmap {
    waitForIdle()
    val r = onNodeWithText(texto).fetchSemanticsNode().boundsInWindow
    val b = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()!!.copy(Bitmap.Config.ARGB_8888, false)
    return Bitmap.createBitmap(b, r.left.toInt(), r.top.toInt(), r.width.toInt(), r.height.toInt())
}

/** ¿Son el mismo color a la vista? Escalar una foto o guardarla en JPEG mueve cada canal unas cuantas unidades. */
internal fun parecidos(a: Int, b: Int, margen: Int = 6) = abs(Color.red(a) - Color.red(b)) <= margen && abs(Color.green(a) - Color.green(b)) <= margen && abs(Color.blue(a) - Color.blue(b)) <= margen

/** Diferencia media de luz entre dos imágenes del mismo tamaño, de 0 a 255. */
internal fun diferenciaMedia(a: Bitmap, b: Bitmap): Float {
    check(a.width == b.width && a.height == b.height) { "Cambió de tamaño" }
    var d = 0L
    for (y in 0 until a.height) for (x in 0 until a.width) d += abs(Color.green(a.getPixel(x, y)) - Color.green(b.getPixel(x, y)))
    return d.toFloat() / (a.width * a.height)
}

internal fun esperarMotor(segundos: Int = 90) {
    val fin = System.currentTimeMillis() + segundos * 1000L
    while (nucleo.fondos.todos.value.none { !it.propio }) {
        check(System.currentTimeMillis() < fin) { "El motor no arrancó: ${nucleo.errorMotor.value}" }
        Thread.sleep(200)
    }
}

/** Una mano que copia los modelos con su propio pulso: cada repetición sale un poco distinta. */
internal class Mano(semilla: Int, private val inclinacion: Float = 0.06f, private val ancho: Float = 1.04f) {
    private val r = Random(semilla)

    fun copia(modelo: List<Trazo>): List<Trazo> {
        val k = 1f + (r.nextFloat() - 0.5f) * 0.08f
        val f = FloatArray(4) { r.nextFloat() * 6.28f }
        val ox = (r.nextFloat() - 0.5f) * 0.08f
        var ms = 0f
        return modelo.map { t ->
            val n = maxOf(2, t.n)
            val d = FloatArray(n * 4)
            for (i in 0 until n) {
                val j = minOf(i, t.n - 1)
                val x = t.x(j); val y = t.y(j)
                val yy = (y + 0.022f * sin(1.7f * x + f[0]) + 0.014f * sin(3.1f * y + f[1])) * k
                d[i * 4] = (x + 0.022f * sin(1.9f * y + f[2]) + 0.014f * sin(2.7f * x + f[3])) * ancho * k - inclinacion * yy + ox
                d[i * 4 + 1] = yy
                d[i * 4 + 2] = -1f
                ms += 11f
                d[i * 4 + 3] = ms
            }
            ms += 120f
            Trazo(d)
        }
    }
}

/** Modelo de un ejercicio en las unidades en que se guarda una muestra. */
internal suspend fun modeloDe(e: Ejercicio): List<Trazo> {
    if (!e.esTexto) return nucleo.guias(e.guia)[e.signo].orEmpty()
    var x = 0f
    return e.signo.split(" ").flatMap { p ->
        val (ts, ancho) = nucleo.guiaPalabra(p)
        val dx = x
        x += ancho + HojaPractica.ENTRE_PALABRAS
        ts.map { it.transformar { a, b -> a + dx to b } }
    }
}

/** Llena una tipografía por el mismo camino que la pantalla de práctica: una muestra a la vez. */
internal fun practicarTodo(id: String, estilo: String, mano: Mano, cuales: (Ejercicio) -> Boolean = { true }) = runBlocking {
    val p = nucleo.tipografias.buscar(id)!!
    check(p.estilo == estilo)
    val ya = p.conteos
    for (e in Practica.grupos(p).flatMap { it.ejercicios }.filter(cuales)) {
        val m = modeloDe(e)
        check(m.isNotEmpty()) { "Sin modelo para ${e.clave}" }
        for (i in (ya[e.clave] ?: 0) until e.muestras) nucleo.tipografias.guardar(id, e.clave, i, Muestra("p$i", mano.copia(m), e.posiciones[i], if (e.esTexto) e.signo else "", false, 1L))
    }
}

/** Dibuja con el dedo sobre la hoja de práctica siguiendo el modelo, con el pulso de [mano]. */
internal fun Regla.dibujarEnPractica(lienzo: SemanticsNodeInteraction, e: Ejercicio, mano: Mano, tope: androidx.compose.ui.unit.Dp = ALTO_PRACTICA) {
    val modelo = runBlocking { modeloDe(e) }
    val copia = mano.copia(modelo)
    lienzo.performTouchInput {
        val ancho = cajaDe(modelo)!!.x1
        val hoja = HojaPractica.paraSigno(ancho, width.toFloat(), height.toFloat(), tope.toPx())
        for (t in copia) trazar(hoja.aLienzo(t))
    }
}

internal fun androidx.compose.ui.test.TouchInjectionScope.trazar(t: Trazo) {
    down(Offset(t.x(0), t.y(0)))
    for (i in 1 until t.n) moveTo(Offset(t.x(i), t.y(i)), 8)
    up()
    advanceEventTime(60)
}

/** Foto de una libreta rayada sobre un escritorio, tomada de lado y con sombra. */
internal fun fotoDeLibreta(w: Int = 1500, h: Int = 2000): Bitmap = runBlocking {
    val hoja = Motor.imagen("miniatura_fondo", """{"tipo":"digital","diseno":"espiral"}""", 1100)!!
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(Color.rgb(112, 84, 62))
    val m = Matrix()
    m.setPolyToPoly(
        floatArrayOf(0f, 0f, hoja.width.toFloat(), 0f, hoja.width.toFloat(), hoja.height.toFloat(), 0f, hoja.height.toFloat()), 0,
        floatArrayOf(w * .16f, h * .10f, w * .88f, h * .07f, w * .95f, h * .93f, w * .06f, h * .90f), 0, 4
    )
    c.drawBitmap(hoja, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    c.drawPaint(Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0x00000000, 0x50000000, android.graphics.Shader.TileMode.CLAMP) })
    b
}

/** Un documento con esa configuración, generado por el camino normal. */
internal fun generar(tipo: String, texto: String, estilo: com.typeflow.app.datos.Estilo) = runBlocking { nucleo.trabajos.generar(tipo, texto, estilo, null) }

internal fun estadoDelMotor(p: Int = 0): JSONObject = runBlocking { Motor.json("editor_estado", p) }

internal val Perfil.obligatorias get() = Practica.avance(this)
