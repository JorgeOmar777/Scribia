package com.typeflow.app.pantallas

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.lienzo.HojaPractica
import com.typeflow.app.lienzo.LienzoTinta
import com.typeflow.app.lienzo.Muestra
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.lienzo.cajaDe
import com.typeflow.app.motor.Motor
import com.typeflow.app.nota.Hoja
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.nota.Papel
import com.typeflow.app.nota.Patron
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.mm
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.DibujoCarpeta
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.RayaDeLapiz
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Tintes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/** Lo que enseña la guía: en cada paso se prueba la función de verdad. */
private enum class PasoDeGuia(val titulo: String, val texto: String) {
    Letra("Lo que escribes sale a mano", "Cambia de letra o de herramienta y mira cómo queda. Así se verán tus documentos en cualquier hoja: rayada, cuadriculada o la foto de tu propio cuaderno."),
    Teclado("Tecleas y aparece en la hoja", "El teclado de TypeFlow escribe con la letra que elijas mientras tecleas. Pruébalo con tu nombre."),
    Tipografia("Enséñale tu letra", "Dibuja una «a» como la haces siempre. Con unas cuantas versiones de cada signo, o con fotos de tu cuaderno, la app escribe todo como tú."),
    Notas("Un cuaderno para tus clases", "En Free Notes escribes y dibujas a mano, pones fotos y figuras, y grabas la explicación para pasarla a texto sin que salga del teléfono. Haz un garabato."),
    Guardado("Nada se pierde", "Todo se guarda solo, y lo que borras espera 30 días en la papelera. Arrastra la hoja a la carpeta para acomodarla.")
}

internal const val GUIA_VISTA = "guia"

/**
 * La guía inicial. Aparece una sola vez, se puede saltar en cualquier momento y queda en Ajustes para volver a verla.
 * [desdeAjustes]: la abrió la persona, así que al terminar regresa a donde estaba.
 */
@Composable
internal fun PantallaGuia(desdeAjustes: Boolean) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val quieto = LocalSinAnimacion.current
    var i by rememberSaveable { mutableIntStateOf(0) }
    var hacia by remember { mutableIntStateOf(1) }
    val paso = PasoDeGuia.entries[i]
    val ultimo = i == PasoDeGuia.entries.lastIndex
    fun terminar(a: Pantalla? = null) {
        n.ajustes.guardarDato(GUIA_VISTA, "vista")
        if (a != null) nav.reemplazar(a) else nav.atras()
    }
    fun ir(k: Int) { if (k < 0) terminar() else { hacia = if (k > i) 1 else -1; i = k } }
    BackHandler { ir(i - 1) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // cada paso es un renglón que se va llenando
            Row(Modifier.weight(1f).widthIn(max = 320.dp).semantics { contentDescription = "Paso ${i + 1} de ${PasoDeGuia.entries.size}" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PasoDeGuia.entries.forEachIndexed { k, _ ->
                    val t = animateFloatAsState(if (k <= i) 1f else 0f, tween(if (quieto) 0 else 260), label = "paso")
                    Box(Modifier.weight(1f).height(8.dp)) { RayaDeLapiz(Modifier.fillMaxSize(), Tf.c.linea); RayaDeLapiz(Modifier.fillMaxSize()) { t.value } }
                }
            }
            Spacer(Modifier.width(10.dp))
            BotonTexto(if (desdeAjustes) "Cerrar" else "Saltar", { terminar() }, Modifier.testTag("saltar_guia"))
        }
        AnimatedContent(
            paso, Modifier.weight(1f).fillMaxWidth(), label = "paso",
            transitionSpec = {
                if (quieto) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (slideInHorizontally(tween(260)) { it * hacia / 5 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(200)) { -it * hacia / 7 } + fadeOut(tween(120)))
            }
        ) { p ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val alLado = maxWidth > maxHeight && maxWidth >= 600.dp
                val alto = maxHeight * 0.56f
                val prueba: @Composable (Modifier) -> Unit = { m -> Box(m, contentAlignment = Alignment.Center) { Box(Modifier.widthIn(max = 520.dp)) { Prueba(p, n) } } }
                val palabras: @Composable (Modifier) -> Unit = { m ->
                    Column(m.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(p.titulo, style = Tf.t.titular, color = Tf.c.texto, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                        Text(p.texto, style = Tf.t.cuerpo, color = Tf.c.suave, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp).widthIn(max = 460.dp))
                        if (p == PasoDeGuia.Guardado && !desdeAjustes) BotonTexto("Crear mi letra ahora", { terminar(Pantalla.NuevaTipografia) }, Modifier.padding(top = 6.dp))
                    }
                }
                if (alLado) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) { prueba(Modifier.weight(1.15f).fillMaxHeight().verticalScroll(rememberScrollState())); palabras(Modifier.weight(1f)) }
                else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    prueba(Modifier.fillMaxWidth().heightIn(min = alto))
                    palabras(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp))
                }
            }
        }
        Pie {
            if (i > 0) BotonLinea("Atrás", { ir(i - 1) }, Modifier.weight(0.7f))
            BotonLapiz(if (ultimo) "Empezar" else "Siguiente", { if (ultimo) terminar() else ir(i + 1) }, Modifier.weight(1.3f).testTag("siguiente_guia"))
        }
    }
}

@Composable
private fun Prueba(p: PasoDeGuia, n: Nucleo) = when (p) {
    PasoDeGuia.Letra -> PruebaLetra(n)
    PasoDeGuia.Teclado -> PruebaTeclado(n)
    PasoDeGuia.Tipografia -> PruebaTipografia(n)
    PasoDeGuia.Notas -> PruebaNotas(n)
    PasoDeGuia.Guardado -> PruebaGuardado(n)
}

// ---------------------------------------------------------------- 1: letra y herramienta
@Composable
private fun PruebaLetra(n: Nucleo) {
    val incluidas by n.incluidas.collectAsState()
    var letra by rememberSaveable { mutableStateOf("") }
    var tinta by rememberSaveable { mutableStateOf("grafito:2B") }
    val con = letra.ifEmpty { incluidas.firstOrNull().orEmpty() }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (con.isNotEmpty()) FraseQueSeEscribe(n, Frase("Esta es mi letra", RefTipografia(false, con), tinta), Modifier.border(1.dp, Tf.c.linea.copy(alpha = 0.6f)))
        else com.typeflow.app.ui.Papel(Modifier.fillMaxWidth().height(112.dp), 46.dp, 44.dp) {}
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (incluidas.size > 1) Segmentos(incluidas.map { it to Tipografias.nombreIncluida(it) }, con, { letra = it }, Modifier.widthIn(max = 340.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("grafito:2B" to "Lápiz 2B", "tinta:negro" to "Negro", "tinta:azul" to "Azul", "tinta:rojo" to "Rojo").forEach { (id, nombre) ->
                    Column(Modifier.width(74.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Bolita(Color(n.tinta(id).color), nombre, id == tinta) { tinta = id }
                        Text(nombre, style = Tf.t.pie, color = if (id == tinta) Tf.c.azul else Tf.c.suave, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 2: teclear
@Composable
private fun PruebaTeclado(n: Nucleo) {
    val incluidas by n.incluidas.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    var texto by rememberSaveable { mutableStateOf("") }
    val letra = if (estilo.tipografia.propia || incluidas.isEmpty()) estilo.tipografia else RefTipografia(false, estilo.tipografia.id)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        com.typeflow.app.ui.Papel(Modifier.fillMaxWidth().height(44.dp * 2 + 16.dp).border(1.dp, Tf.c.linea.copy(alpha = 0.6f)).testTag("hoja_guia").semantics { contentDescription = texto.ifEmpty { "Hoja vacía" } }, 44.dp, 44.dp) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 56.dp, end = 10.dp)) {
                val px = (maxWidth.value * 62f / 44f).toInt().coerceAtLeast(120)
                val k = with(LocalDensity.current) { nitidez(44.dp) }
                val b by produceState<android.graphics.Bitmap?>(null, texto, letra, px) { value = if (texto.isBlank()) null else runCatching { Motor.imagen("tira_escrita", refAJson(n, letra), texto, "tinta:negro", px, 2, k) }.getOrNull() ?: value }
                val im = b
                if (im != null) Image(im.asImageBitmap(), null, Modifier.width(44.dp * (im.width / (62f * k))).height(44.dp * (im.height / (62f * k))), contentScale = ContentScale.FillBounds)
                else if (texto.isEmpty()) Text("Tu nombre…", style = Tf.t.cuerpo, color = Color(0xFF8A919C), modifier = Modifier.padding(top = 17.dp))
            }
        }
        val mayuscula = texto.isEmpty() || texto.endsWith(' ')
        Column(Modifier.fillMaxWidth().padding(top = 12.dp).background(Tf.c.hundido).padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (fila in listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm<")) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                fila.forEach { ch ->
                    val borrar = ch == '<'
                    Box(
                        Modifier.weight(if (borrar) 1.6f else 1f, fill = true).height(42.dp).clip(RoundedCornerShape(8.dp)).background(if (borrar) Tf.c.linea.copy(alpha = 0.6f) else Tf.c.superficie)
                            .clickable(onClickLabel = if (borrar) "Borrar" else ch.toString()) { texto = if (borrar) texto.dropLast(1) else if (texto.length < 28) texto + (if (mayuscula) ch.uppercase() else ch) else texto }
                            .testTag(if (borrar) "guia_borrar" else "guia_$ch"), contentAlignment = Alignment.Center
                    ) { if (borrar) Icon(Iconos.Retroceso, "Borrar", Modifier.size(21.dp), tint = Tf.c.texto) else Text(if (mayuscula) ch.uppercase() else ch.toString(), style = Tf.t.seccion, color = Tf.c.texto) }
                }
            }
            Box(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.6f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Tf.c.superficie).clickable { if (texto.isNotEmpty() && !texto.endsWith(' ')) texto += " " }, contentAlignment = Alignment.Center) {
                Text("espacio", style = Tf.t.pie, color = Tf.c.tenue)
            }
        }
    }
}

// ---------------------------------------------------------------- 3: la letra de la persona
/** Una tipografía de un solo signo, en la carpeta temporal: basta para que el motor escriba con esa «a» de verdad. */
private suspend fun conEsaLetra(n: Nucleo, a: List<Trazo>, base: String, px: Int, k: Float): android.graphics.Bitmap? = runCatching {
    val c = File(n.temporal, "guia_letra")
    withContext(Dispatchers.IO) {
        File(c, "muestras").mkdirs()
        File(c, "perfil.json").writeText(JSONObject().put("version", 1).put("id", "guia").put("nombre", "guia").put("estilo", "molde").put("config", JSONObject().put("conectada", false)).put("conteos", JSONObject().put("lower_a", 1)).toString())
        File(c, "muestras/lower_a.json").writeText(JSONObject().put("clave", "lower_a").put("muestras", JSONArray().put(Muestra("g", a, hecha = 1L).aJson())).toString())
    }
    Motor.imagen("tira_escrita", JSONObject().put("tipo", "propia").put("ruta", c.absolutePath).put("respaldo", base).toString(), "la casa blanca", "grafito:2B", px, 1, k)
}.getOrNull()

@Composable
private fun PruebaTipografia(n: Nucleo) {
    val incluidas by n.incluidas.collectAsState()
    val modelo by produceState(emptyList<Trazo>()) { value = runCatching { n.guias("molde")["a"].orEmpty() }.getOrDefault(emptyList()) }
    var trazos by remember { mutableStateOf<List<Trazo>>(emptyList()) }
    val d = LocalDensity.current
    val renglon = Tf.c.renglon; val raya = Color(0xFF7FA3CF)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(216.dp).clip(Pieza).background(Tf.c.papel).border(1.dp, Tf.c.linea, Pieza)) {
            val w = with(d) { maxWidth.toPx() }; val h = with(d) { maxHeight.toPx() }
            val hoja = remember(modelo, w, h) { cajaDe(modelo)?.let { HojaPractica.paraSigno(it.x1, w, h, with(d) { 92.dp.toPx() }) } }
            Canvas(Modifier.fillMaxSize()) {
                val q = hoja?.filas?.first()?.pauta ?: return@Canvas
                drawRect(renglon.copy(alpha = 0.22f), Offset(0f, q.base - q.xh), androidx.compose.ui.geometry.Size(size.width, q.xh))
                drawLine(raya, Offset(0f, q.base), Offset(size.width, q.base), 1.6.dp.toPx())
                if (trazos.isEmpty()) pintarTrazos(modelo, q.x0, q.base, q.xh, Color(0xFF2F63AE).copy(alpha = 0.18f), 0.15f * q.xh)
            }
            if (hoja != null) AndroidView(
                factory = { c -> LienzoTinta(c).apply { contentDescription = "Dibuja aquí una a"; tinta = Color(0xFF3A3C41).toArgb() } }, modifier = Modifier.fillMaxSize().testTag("lienzo_guia"),
                update = { v -> v.radio = 0.05f * hoja.xh; v.alTerminar = { t -> trazos = trazos + hoja.aGuia(t) }; v.trazos = trazos.map { hoja.aLienzo(it) } }
            )
            if (trazos.isNotEmpty()) BotonTexto("Borrar", { trazos = emptyList() }, Modifier.align(Alignment.TopEnd))
        }
        AnimatedVisibility(trazos.isNotEmpty()) {
            com.typeflow.app.ui.Papel(Modifier.fillMaxWidth().height(58.dp).clip(Pieza).border(1.dp, Tf.c.linea, Pieza), 46.dp) {
                BoxWithConstraints(Modifier.fillMaxSize().padding(start = 16.dp)) {
                    val px = (maxWidth.value * 62f / 46f).toInt().coerceAtLeast(120)
                    val k = with(d) { nitidez(46.dp) }
                    val b by produceState<android.graphics.Bitmap?>(null, trazos, px) { if (trazos.isNotEmpty() && incluidas.isNotEmpty()) value = conEsaLetra(n, trazos, incluidas.first(), px, k) ?: value }
                    b?.let { Image(it.asImageBitmap(), "la casa blanca, con tu letra a", Modifier.width(46.dp * (it.width / (62f * k))).height(46.dp * (it.height / (62f * k))).testTag("con_tu_letra"), contentScale = ContentScale.FillBounds) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 4: Free Notes
@Composable
private fun PruebaNotas(n: Nucleo) {
    var util by rememberSaveable { mutableStateOf("tinta:azul") }
    var hoja by remember { mutableStateOf(Hoja("guia", Papel(1100f, 780f, patron = Patron.Cuadros, paso = mm(7f), izquierdo = 0f, derecho = 0f, superior = 0f, inferior = 0f, margen = false), grano = 7)) }
    val pintor = remember { n.pintor(n.temporal) }
    val alcance = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            factory = { c -> LienzoNota(c, pintor, alcance).apply { contentDescription = "Hoja para hacer un garabato"; sinAnimacion = true } }, modifier = Modifier.fillMaxWidth().aspectRatio(1100f / 780f).testTag("garabato"), onRelease = { it.lamina.cerrar() },
            update = { v ->
                v.punta = n.tinta(util); v.grosor = 1.6f; v.perfil = pintor.punta(util, 1.6f)
                v.alEscribir = { p, semilla -> val id = (hoja.elementos.maxOfOrNull { it.id } ?: 0L) + 1; hoja = hoja.copy(elementos = hoja.elementos + Rasgo(id, 1, util, 1.6f, semilla, p)); id }
                v.mostrar(hoja)
            }
        )
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("tinta:azul" to "Azul", "tinta:rojo" to "Rojo", "grafito:HB" to "Lápiz HB", "grafito:4B" to "Lápiz 4B").forEach { (id, nombre) ->
                Column(Modifier.width(70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Bolita(Color(n.tinta(id).color), nombre, id == util) { util = id }
                    Text(nombre, style = Tf.t.pie, color = if (id == util) Tf.c.azul else Tf.c.suave, maxLines = 1)
                }
            }
        }
        BotonTexto("Deshacer", { hoja = hoja.copy(elementos = hoja.elementos.dropLast(1)) }, habilitado = hoja.elementos.isNotEmpty())
    }
}

// ---------------------------------------------------------------- 5: guardar y acomodar
@Composable
private fun PruebaGuardado(n: Nucleo) {
    val quieto = LocalSinAnimacion.current
    val alcance = rememberCoroutineScope()
    var dentro by rememberSaveable { mutableStateOf(false) }
    val lugar = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val chica = remember { Animatable(1f) }
    var carpeta by remember { mutableStateOf(Rect.Zero) }
    var hoja by remember { mutableStateOf(Rect.Zero) }
    var encima by remember { mutableStateOf(false) }
    val atrae by animateFloatAsState(if (encima) 1.08f else 1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "atrae")
    val incluidas by n.incluidas.collectAsState()
    fun meter() = alcance.launch {
        encima = false
        if (!quieto) {
            // la hoja viaja a la boca de la carpeta mientras se achica
            launch { chica.animateTo(0.2f, tween(230)) }
            lugar.animateTo(lugar.value + (carpeta.center - (hoja.center)), tween(230))
        }
        dentro = true
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(210.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(128.dp, 166.dp), contentAlignment = Alignment.Center) {
                if (!dentro) key("hoja") {
                    Box(
                        Modifier.offset { IntOffset(lugar.value.x.roundToInt(), lugar.value.y.roundToInt()) }.onGloballyPositioned { hoja = it.boundsInRoot() }.graphicsLayer { scaleX = chica.value; scaleY = chica.value; rotationZ = lugar.value.x * 0.02f }
                            .size(124.dp, 160.dp).shadow(if (lugar.value == Offset.Zero) 2.dp else 10.dp, com.typeflow.app.ui.Hoja).testTag("hoja_que_se_arrastra").semantics { contentDescription = "Hoja: arrástrala a la carpeta" }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragEnd = { if (encima) meter() else alcance.launch { lugar.animateTo(Offset.Zero, spring(dampingRatio = 0.7f, stiffness = 380f)) } },
                                    onDragCancel = { encima = false; alcance.launch { lugar.animateTo(Offset.Zero) } }
                                ) { m, dx -> m.consume(); alcance.launch { lugar.snapTo(lugar.value + dx) }; encima = carpeta.contains(hoja.center) }
                            }
                    ) {
                        com.typeflow.app.ui.Papel(Modifier.fillMaxSize(), 17.dp, 18.dp) {
                            val letra = incluidas.firstOrNull()
                            if (letra != null) com.typeflow.app.ui.Dibujo(letra, null, Modifier.padding(start = 24.dp, end = 6.dp, top = 1.dp).fillMaxWidth().height(17.dp * 4), ContentScale.FillWidth, Alignment.TopStart) {
                                Motor.imagen("tira_escrita", JSONObject().put("tipo", "incluida").put("nombre", letra).toString(), "Tarea de historia para el lunes", "grafito:2B", 340, 4)
                            }
                        }
                    }
                } else Icon(Iconos.Listo, null, Modifier.size(40.dp), tint = Tf.c.verde)
            }
            Column(Modifier.graphicsLayer { scaleX = atrae; scaleY = atrae }, horizontalAlignment = Alignment.CenterHorizontally) {
                DibujoCarpeta(Tintes.de("azul"), Modifier.onGloballyPositioned { carpeta = it.boundsInRoot() }.size(132.dp).testTag("carpeta_guia"), if (dentro) 1 else 0)
                Text("Escuela", style = Tf.t.fuerte, color = Tf.c.texto)
                Text(if (dentro) "1 elemento" else "Vacía", style = Tf.t.pie, color = Tf.c.suave)
            }
        }
        Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
            if (dentro) BotonTexto("Sacarla otra vez", { alcance.launch { lugar.snapTo(Offset.Zero); chica.snapTo(1f); dentro = false } })
        }
    }
}
