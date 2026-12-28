package com.typeflow.app.pantallas

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.DisenoMarca
import com.typeflow.app.datos.Formato
import com.typeflow.app.lienzo.Caja
import com.typeflow.app.lienzo.DisenoRespuesta
import com.typeflow.app.lienzo.LienzoTinta
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.Dibujo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

private const val EJEMPLO = "25"
private val PRUEBAS = listOf("x = \\resultado{7}", "x = \\resultado{\\frac{a + b}{2}}", "A = \\resultado{128 cm^{2}}")

private val SaverDiseno = Saver<DisenoMarca, String>(save = { it.aJson().toString() }, restore = { DisenoMarca.deJson(it) })

private class Ejemplo(val imagen: Bitmap?, val ancho: Float, val alto: Float, val xh: Float, val margen: Float)

/** Dibujar cómo se subraya o se encierra una respuesta. El mismo dibujo se adapta a cualquier resultado. */
@Composable
internal fun PantallaFormato() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val estilo by n.ajustes.estilo.collectAsState()
    val simbolos by n.tipografias.simbolos.collectAsState()
    var formato by rememberSaveable { mutableStateOf(if (estilo.formato == Formato.SUBRAYADA) Formato.SUBRAYADA else Formato.RECUADRO) }
    var d by rememberSaveable(formato, stateSaver = SaverDiseno) { mutableStateOf(n.ajustes.marca(formato)) }
    val cual = if (formato == Formato.SUBRAYADA) "línea" else "recuadro"
    val ejemplo by produceState<Ejemplo?>(null, estilo.tipografia, estilo.tinta, simbolos.modificado) {
        value = runCatching {
            val conf = n.trabajos.configuracion(estilo.copy(formato = Formato.NORMAL, fondo = "blanca", margenes = null), File(""), congelar = false).put("semilla", 5).toString()
            val m = Motor.json("ejemplo_respuesta_json", EJEMPLO, conf)
            Ejemplo(Motor.imagen("ejemplo_respuesta", EJEMPLO, conf), m.getDouble("ancho").toFloat(), m.getDouble("alto").toFloat(), m.getDouble("xh").toFloat(), m.getDouble("margen").toFloat())
        }.getOrNull()
    }

    Column(Modifier.fillMaxSize()) {
        Barra("Formato de la respuesta", { nav.atras() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = ANCHO_MAXIMO.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Segmentos(listOf(Formato.SUBRAYADA to "Subrayada", Formato.RECUADRO to "Recuadro"), formato, { formato = it }, iconos = listOf(Iconos.Subrayado, Iconos.Recuadro))
            Lienzo(ejemplo, d, if (formato == Formato.SUBRAYADA) "Subraya el número como lo harías en tu cuaderno" else "Encierra el número como lo harías en tu cuaderno", Modifier.padding(top = 14.dp)) { d = it }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (d.trazos.isEmpty()) "Sin dibujo se usa ${if (formato == Formato.SUBRAYADA) "una línea recta" else "un recuadro recto"} con tu pulso." else "Con tu dibujo. Puedes agregar más trazos o empezar otra vez.",
                    style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.weight(1f)
                )
                BotonIcono(Iconos.Deshacer, "Quitar el último trazo", { d = d.copy(trazos = d.trazos.dropLast(1)) }, habilitado = d.trazos.isNotEmpty())
                BotonIcono(Iconos.Goma, "Volver a intentar", { d = d.copy(trazos = emptyList()) }, habilitado = d.trazos.isNotEmpty())
            }
            Text("Así queda en tus cálculos", style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
            Pruebas(formato, d)
            Deslizador("Grosor", d.grosor, 0.5f..2.6f, "${(d.grosor * 100).roundToInt()} %", { d = d.copy(grosor = it) }, Modifier.padding(top = 14.dp))
            Deslizador("Tamaño", d.tamano, 0.4f..2.2f, "${(d.tamano * 100).roundToInt()} %", { d = d.copy(tamano = it) })
            Deslizador("Posición horizontal", d.dx, -1.2f..1.2f, posicion(d.dx, "a la izquierda", "a la derecha"), { d = d.copy(dx = centrar(it)) })
            Deslizador("Posición vertical", d.dy, -0.9f..0.9f, posicion(d.dy, "arriba", "abajo"), { d = d.copy(dy = centrar(it)) })
        }
        Raya()
        BotonLapiz(
            "Usar este formato", {
                n.ajustes.elegirMarca(formato, d)
                n.ajustes.cambiarEstilo { it.copy(formato = formato) }
                avisar("Tus respuestas saldrán con tu $cual")
                nav.atras()
            }, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).testTag("usar"), Iconos.Listo
        )
    }
}

private fun centrar(v: Float) = if (kotlin.math.abs(v) < 0.05f) 0f else v
private fun posicion(v: Float, menos: String, mas: String) = if (v == 0f) "centrada" else "${(kotlin.math.abs(v) * 100).roundToInt()} % ${if (v < 0) menos else mas}"

@Composable
private fun Lienzo(ejemplo: Ejemplo?, d: DisenoMarca, ayuda: String, modifier: Modifier, onCambio: (DisenoMarca) -> Unit) {
    val c = Tf.c
    BoxWithConstraints(modifier.fillMaxWidth().height(230.dp).clip(Pieza).background(c.papel).border(1.dp, c.linea, Pieza)) {
        val e = ejemplo ?: return@BoxWithConstraints
        val den = LocalDensity.current
        val w = with(den) { maxWidth.toPx() }
        val h = with(den) { maxHeight.toPx() }
        // el ejemplo ocupa cerca de un tercio de la hoja: queda sitio para dibujar alrededor
        val k = minOf(w * 0.34f / e.ancho, h * 0.36f / e.alto)
        val caja = remember(e, w, h) { Caja((w - e.ancho * k) / 2, (h - e.alto * k) / 2, (w + e.ancho * k) / 2, (h + e.alto * k) / 2) }
        Canvas(Modifier.fillMaxSize()) {
            e.imagen?.let { im ->
                drawImage(im.asImageBitmap(), dstOffset = IntOffset((caja.x0 - e.margen * k).roundToInt(), (caja.y0 - e.margen * k).roundToInt()), dstSize = IntSize((im.width * k).roundToInt(), (im.height * k).roundToInt()))
            }
        }
        AndroidView(
            factory = { ctx -> LienzoTinta(ctx).apply { tinta = Color(0xFF36373B).toArgb(); contentDescription = "Zona para dibujar" } },
            modifier = Modifier.fillMaxSize().testTag("lienzo"),
            update = { v ->
                v.radio = 0.05f * e.xh * k * d.grosor
                v.alTerminar = { t ->
                    if (t.largo > 12f) onCambio(d.copy(trazos = d.trazos + DisenoRespuesta.normalizar(listOf(t), caja), ref = e.ancho / e.xh to e.alto / e.xh))
                }
                v.trazos = d.trazos.map { t -> t.transformar { x, y -> x * caja.ancho + caja.x0 to y * caja.alto + caja.y0 } }
            }
        )
        if (d.trazos.isEmpty()) Text(ayuda, style = Tf.t.nota, color = Color(0xFF6B7280), textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
}

/** El diseño aplicado a un número corto, una fracción y un resultado con unidades. */
@Composable
private fun Pruebas(formato: String, d: DisenoMarca) {
    val n = LocalNucleo.current
    val estilo by n.ajustes.estilo.collectAsState()
    var vistas by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    LaunchedEffect(formato, d, estilo) {
        delay(160)
        runCatching {
            val conf = n.trabajos.configuracion(estilo.copy(formato = formato, fondo = "blanca", margenes = null), File(""), congelar = false).put("semilla", 5)
            conf.getJSONObject("mate").put(if (formato == Formato.SUBRAYADA) "subrayado" else "recuadro", JSONObject(d.aJson().toString()))
            PRUEBAS.map { Motor.imagen("vista_calculo", it, conf.toString()) }
        }.getOrNull()?.let { vistas = it }
    }
    Row(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.papel).border(1.dp, Tf.c.linea, Pieza).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(PRUEBAS.size) { i ->
            Box(Modifier.weight(1f).height(84.dp), contentAlignment = Alignment.Center) { vistas.getOrNull(i)?.let { b -> Dibujo(b, "Ejemplo ${i + 1}", Modifier.fillMaxSize()) { b } } }
        }
    }
}
