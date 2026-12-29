@file:OptIn(ExperimentalLayoutApi::class)

package com.typeflow.app.pantallas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Historial
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.motor.Generador
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.ANCHO_LECTURA
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.Dibujo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.sin

/**
 * Nuevo texto o nuevo cálculo. El campo siempre abre vacío; si quedó algo sin generar de la vez pasada
 * se ofrece recuperarlo, pero no se escribe solo. [origen] es «escaneo:ID», «trabajo:ID» o «audio:ID» (lo que se
 * dijo en una grabación), y [lugar] la carpeta de la biblioteca donde quedará el documento.
 *
 * Con «regenerar:ID» no se crea otro: ese documento se vuelve a escribir completo, partiendo de su texto y de los
 * ajustes con los que se hizo. Es distinto de agregarle contenido, que se hace en el editor y no toca lo demás.
 */
@Composable
internal fun PantallaEscribir(calculo: Boolean, origen: String, lugar: Long = 0) {
    val tipo = if (calculo) Tipo.CALCULO else Tipo.TEXTO
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val teclado = LocalSoftwareKeyboardController.current
    val estilo by n.ajustes.estilo.collectAsState()
    val estado by n.generador.estado.collectAsState()
    var valor by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var cargado by rememberSaveable { mutableStateOf(origen.isEmpty()) }
    val borrador = remember { n.ajustes.borrador(origen.ifEmpty { tipo }) }
    var ofrecer by rememberSaveable { mutableStateOf(borrador.pendiente.isNotBlank()) }
    val pasos = remember { Historial("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var pedido by rememberSaveable { mutableStateOf(false) }
    var traido by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    val regenera = remember(origen) { origen.takeIf { it.startsWith(REGENERAR) }?.removePrefix(REGENERAR)?.toLongOrNull() }
    var confirmar by rememberSaveable { mutableStateOf(false) }
    var estiloDeAntes by rememberSaveable { mutableStateOf<String?>(null) }
    val foco = remember { FocusRequester() }
    val conTeclado = WindowInsets.isImeVisible

    LaunchedEffect(origen) {
        if (cargado) return@LaunchedEffect
        val id = origen.substringAfter(':').toLongOrNull()
        val t = when {
            id == null -> null
            origen.startsWith("escaneo:") -> n.escaneos.uno(id)?.texto
            origen.startsWith("audio:") -> n.audios.uno(id)?.texto
            else -> n.trabajos.uno(id)?.let { x ->
                // se parte de los ajustes del documento; los de la persona regresan al salir
                if (regenera != null) { estiloDeAntes = n.ajustes.estilo.value.aJson().toString(); val suyo = n.trabajos.estiloDe(x); n.ajustes.cambiarEstilo { suyo } }
                x.texto
            }
        }
        if (t != null) { valor = TextFieldValue(t, TextRange(t.length)); traido = t; pasos.ajustar(t) }
        cargado = true
    }
    // el borrador es siempre lo que se ve, también cuando se borra todo; lo que vino de otro lugar y no se tocó no hace falta guardarlo
    val texto by rememberUpdatedState(valor.text)
    fun guardarBorrador() { if (cargado) borrador.cambio(if (texto == traido) "" else texto) }
    LaunchedEffect(valor.text) {
        pasos.cambiar(valor.text, Historial.grupoDe(pasos.actual, valor.text))
        delay(500)
        guardarBorrador()
    }
    DisposableEffect(Unit) {
        onDispose {
            guardarBorrador()
            // al salir de verdad, no al pasar un momento por «Más ajustes»
            estiloDeAntes?.takeIf { nav.pila.none { d -> d.dato == origen } }?.let { a -> n.ajustes.cambiarEstilo { Estilo.deJson(a) } }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { guardarBorrador() }
    fun poner(t: String) { valor = TextFieldValue(t, TextRange(t.length)) }
    LaunchedEffect(estado) {
        if (!pedido) return@LaunchedEffect
        when (val e = estado) {
            is Generador.Estado.Listo -> {
                pedido = false
                borrador.terminar()
                n.generador.atendido()
                nav.reemplazar(Pantalla.Documento, e.id.toString())
            }
            is Generador.Estado.Error -> { pedido = false; error = e.mensaje; n.generador.atendido() }
            else -> Unit
        }
    }

    fun insertar(antes: String, despues: String = "") {
        val s = valor.selection
        val elegido = valor.text.substring(s.min, s.max)
        val nuevo = valor.text.replaceRange(s.min, s.max, antes + elegido + despues)
        // con algo seleccionado se envuelve y el cursor pasa al final; si no, queda dentro de la primera llave
        val pos = if (elegido.isEmpty()) s.min + antes.length else s.min + antes.length + elegido.length + despues.length
        valor = TextFieldValue(nuevo, TextRange(pos))
    }
    fun pegar() {
        val t = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (t.isBlank()) avisar("No hay texto copiado") else insertar(t)
    }
    fun generar() {
        if (valor.text.isBlank()) { avisar(if (calculo) "Escribe primero el cálculo." else "Escribe o pega primero tu texto."); foco.requestFocus(); return }
        teclado?.hide()
        error = null
        pedido = true
        guardarBorrador()
        n.generador.iniciar(tipo, valor.text, estilo, lugar, regenera)
    }
    fun pedir() { if (regenera != null && valor.text.isNotBlank()) { teclado?.hide(); confirmar = true } else generar() }

    val libre = estado !is Generador.Estado.Escribiendo
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            // en un teléfono, con el teclado abierto las acciones ocupan casi toda la barra: el título se acorta o se quita, nunca se corta
            val ancho = LocalConfiguration.current.screenWidthDp
            val apretado = conTeclado && (pasos.puedeDeshacer || pasos.puedeRehacer) && ancho < 460
            val titulo = when {
                regenera != null -> if (apretado) "" else "Regenerar"
                apretado -> if (ancho < 390) "" else if (calculo) "Cálculo" else "Texto"
                calculo -> "Nuevo cálculo"
                else -> "Nuevo texto"
            }
            Barra(titulo, { nav.atras() }) {
                if (pasos.puedeDeshacer || pasos.puedeRehacer) {
                    BotonIcono(Iconos.Deshacer, "Deshacer", { poner(pasos.deshacer()) }, habilitado = pasos.puedeDeshacer)
                    BotonIcono(Iconos.Rehacer, "Rehacer", { poner(pasos.rehacer()) }, habilitado = pasos.puedeRehacer)
                }
                // con el teclado abierto la acción principal sube a la barra: lo de abajo es todo para escribir
                if (conTeclado) BotonLapiz(if (regenera != null) "Regenerar" else "Escribir", { pedir() }, Modifier.testTag("generar").semantics { contentDescription = "Escribir a mano" }, Iconos.Lapiz, libre, compacto = true)
                else BotonIcono(Iconos.Camara, "Escanear", { nav.ir(Pantalla.Escanear, tipo) })
                val opciones = buildList {
                    add(OpcionMenu("Pegar", Iconos.Copiar) { pegar() })
                    if (valor.text.isNotEmpty()) add(OpcionMenu("Vaciar el campo", Iconos.Eliminar) { valor = TextFieldValue("") })
                    if (calculo) add(OpcionMenu("Copiar reglas para otra IA", Iconos.Info) {
                        val reglas = context.assets.open("calculation_rules.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Reglas de transcripción matemática", reglas))
                        avisar("Reglas copiadas. Pégalas en otra IA junto con la foto y trae aquí el resultado.")
                    })
                }
                Menu(opciones)
            }
            AnimatedVisibility(ofrecer && valor.text.isEmpty()) {
                Row(Modifier.fillMaxWidth().background(Tf.c.lapizTinte).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Quedó algo sin terminar la última vez.", style = Tf.t.nota, color = Tf.c.texto, modifier = Modifier.weight(1f))
                    BotonTexto("Recuperar", { poner(borrador.recuperar()); ofrecer = false })
                    BotonIcono(Iconos.Cerrar, "Descartar lo pendiente", { ofrecer = false; borrador.descartar() }, tinte = Tf.c.suave)
                }
            }
            error?.let { Mensaje(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), error = true) { error = null } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val hay = maxHeight
                // acostado y con el teclado abierto queda muy poco: primero está ver lo que se escribe
                val justo = hay < 190.dp
                Column(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Tf.c.superficie)) {
                        val alto = maxHeight
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                            Campo(
                                valor, { valor = it }, if (calculo) "Escribe o pega aquí tu cálculo..." else "Escribe o pega aquí tu texto...",
                                Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().heightIn(min = alto).padding(horizontal = 20.dp, vertical = if (justo) 6.dp else 18.dp).focusRequester(foco).testTag("campo"),
                                estilo = Tf.t.cuerpo.copy(fontSize = 17.sp, lineHeight = 27.sp, fontFamily = if (calculo) FontFamily.Monospace else Tf.t.cuerpo.fontFamily),
                                teclado = KeyboardOptions(capitalization = if (calculo) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !calculo)
                            )
                        }
                    }
                    if (calculo) {
                        // el campo siempre conserva dos o tres líneas; la vista previa se conforma con lo que sobra
                        VistaCalculo(valor.text, estilo, minOf(maxOf(118.dp, hay * 0.2f), hay - 176.dp))
                        Raya()
                        Paleta({ antes, despues -> insertar(antes, despues) }, justo) {
                            // salta al siguiente hueco {} o, si ya no hay, detrás de la llave en la que se está
                            val desde = valor.selection.max
                            val hueco = valor.text.indexOf("{}", desde).takeIf { it >= 0 }?.plus(1)
                            val cierre = valor.text.indexOfAny(charArrayOf('}', ']'), desde).takeIf { it >= 0 }?.plus(1)
                            val siguiente = if (hueco != null && cierre != null && hueco - 1 == cierre) hueco else listOfNotNull(cierre, hueco).minOrNull()
                            valor = valor.copy(selection = TextRange(siguiente ?: valor.text.length))
                        }
                    }
                }
            }
            if (!conTeclado) Column(Modifier.fillMaxWidth().background(Tf.c.fondo), horizontalAlignment = Alignment.CenterHorizontally) {
                Raya()
                FilaEstilo(estilo) { if (it == "todo") nav.ir(Pantalla.Escritura, tipo) else panel = it }
                BotonLapiz(
                    if (regenera != null) "Regenerar documento" else "Escribir a mano", { pedir() }, Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 14.dp).widthIn(max = 560.dp).fillMaxWidth().testTag("generar"),
                    icono = Iconos.Lapiz, habilitado = libre
                )
            }
        }
        (estado as? Generador.Estado.Escribiendo)?.let { Escribiendo(it) }
    }
    if (confirmar) DialogoConfirmar(
        "¿Regenerar todo el documento?", "Se vuelve a escribir completo con este texto y estos ajustes, y se pierden los cambios hechos a mano sobre la hoja. La versión de ahora se queda en la papelera ${com.typeflow.app.datos.Biblioteca.DIAS} días, por si la prefieres.",
        "Regenerar", { confirmar = false; generar() }, { confirmar = false }
    )
    when (panel) {
        "tipografia" -> Panel("Tipografía", { panel = null }) { ListaTipografias(dentro = true) { panel = null } }
        "tinta" -> Panel("Con qué se escribe", { panel = null }) { SelectorTinta(estilo.tinta, { t -> n.ajustes.cambiarEstilo { it.copy(tinta = t) } }, borde = 0) }
        "hoja" -> Panel("Hoja", { panel = null }) {
            SelectorHoja(estilo.fondo, { f -> n.ajustes.cambiarEstilo { it.copy(fondo = f) }; panel = null }, borde = 0)
            AjustesPagina(estilo, Modifier.padding(top = 16.dp)) { n.ajustes.elegirEstilo(it) }
        }
    }
}

internal const val REGENERAR = "regenerar:"

/** Lo que está elegido ahora: con qué letra, con qué lápiz y en qué hoja. */
@Composable
private fun FilaEstilo(e: Estilo, onAbrir: (String) -> Unit) {
    val n = LocalNucleo.current
    val fondos by n.fondos.todos.collectAsState()
    val tintas by n.tintas.collectAsState()
    val tipografias by n.tipografias.todas.collectAsState()
    val t = tintas.firstOrNull { it.id == e.tinta } ?: n.tinta(e.tinta)
    val nombre = if (e.tipografia.propia) tipografias.firstOrNull { it.id == e.tipografia.id }?.nombre ?: "Borrada" else Tipografias.nombreIncluida(e.tipografia.id)
    Row(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pastilla(Iconos.Tipografia, nombre, "Cambiar tipografía") { onAbrir("tipografia") }
        Pastilla(if (t.esGrafito) Iconos.Lapiz else Iconos.Gota, nombreTinta(t), "Cambiar lápiz o tinta") { onAbrir("tinta") }
        Pastilla(Iconos.Fondo, fondos.firstOrNull { it.id == e.fondo }?.nombre ?: "Rayado", "Cambiar hoja") { onAbrir("hoja") }
        Pastilla(Iconos.Ajustes, "Más ajustes", "Ajustes de escritura") { onAbrir("todo") }
    }
}

@Composable
private fun Pastilla(icono: ImageVector, texto: String, descripcion: String, onClick: () -> Unit) {
    val c = Tf.c
    Row(
        Modifier.height(42.dp).clip(RoundedCornerShape(10.dp)).background(c.superficie).border(1.dp, c.linea, RoundedCornerShape(10.dp)).clickable(onClickLabel = descripcion, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icono, null, Modifier.size(19.dp), tint = c.suave)
        Text(texto, style = Tf.t.etiqueta, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = 150.dp))
    }
}

// ---------------------------------------------------------------- matemáticas
/** El cálculo escrito a mano mientras se teclea. Si no hay [alto] para que se lea, no se muestra. */
@Composable
private fun VistaCalculo(texto: String, estilo: Estilo, alto: Dp) {
    val n = LocalNucleo.current
    var vista by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(texto, estilo) {
        if (texto.isBlank()) { vista = null; return@LaunchedEffect }
        delay(260)
        // solo el tramo final: es lo que se está escribiendo
        val tramo = texto.trimEnd().lines().takeLast(3).joinToString("\n")
        runCatching {
            val conf = n.trabajos.configuracion(estilo.copy(fondo = "blanca", margenes = null), File(""), congelar = false).put("semilla", 5)
            Motor.imagen("vista_calculo", tramo, conf.toString(), 2.5f)
        }.getOrNull()?.let { vista = it }
    }
    AnimatedVisibility(vista != null && alto >= 54.dp) {
        Column {
            Raya()
            Box(Modifier.fillMaxWidth().height(alto.coerceAtLeast(54.dp)).background(Tf.c.papel).padding(horizontal = 14.dp, vertical = if (alto < 90.dp) 5.dp else 8.dp), contentAlignment = Alignment.Center) {
                vista?.let { Dibujo(it, "Así se verá el cálculo", Modifier.fillMaxSize()) { it } }
            }
        }
    }
}

private class Insercion(val rotulo: String, val descripcion: String, val antes: String, val despues: String = "")

private val PALETAS = listOf(
    "Básico" to listOf(
        Insercion("a/b", "Fracción", "\\frac{", "}{}"), Insercion("√", "Raíz cuadrada", "\\sqrt{", "}"), Insercion("ⁿ√", "Raíz de otro índice", "\\sqrt[", "]{}"),
        Insercion("x²", "Exponente", "^{", "}"), Insercion("x₁", "Subíndice", "_{", "}"), Insercion("( )", "Paréntesis que crecen", "\\left(", "\\right)"),
        Insercion("×", "Por", "×"), Insercion("÷", "Entre", "÷"), Insercion("·", "Punto de producto", "·"), Insercion("±", "Más menos", "±"),
        Insercion("=", "Igual", " = "), Insercion("≠", "Diferente", " ≠ "), Insercion("<", "Menor que", " < "), Insercion(">", "Mayor que", " > "),
        Insercion("≤", "Menor o igual", " ≤ "), Insercion("≥", "Mayor o igual", " ≥ "), Insercion("≈", "Aproximadamente", " ≈ "), Insercion("%", "Porcentaje", "%"),
        Insercion("°", "Grados", "°")
    ),
    "Cálculo" to listOf(
        Insercion("∫", "Integral", "\\int "), Insercion("∫ₐᵇ", "Integral con límites", "\\int_{", "}^{} "), Insercion("d/dx", "Derivada", "\\frac{d}{dx}"),
        Insercion("f′", "Prima", "′"), Insercion("∂/∂x", "Derivada parcial", "\\frac{∂", "}{∂x}"), Insercion("lím", "Límite", "\\lim_{x \\to ", "} "),
        Insercion("∑", "Sumatorio", "\\sum_{i=1}^{", "} "), Insercion("∏", "Productorio", "\\prod_{i=1}^{", "} "), Insercion("∞", "Infinito", "∞"),
        Insercion("→", "Tiende a", " → "), Insercion("sen", "Seno", "\\sen(", ")"), Insercion("cos", "Coseno", "\\cos(", ")"), Insercion("tan", "Tangente", "\\tan(", ")"),
        Insercion("ln", "Logaritmo natural", "\\ln(", ")"), Insercion("log", "Logaritmo", "\\log(", ")"), Insercion("eˣ", "Exponencial", "e^{", "}")
    ),
    "Griegas" to "αβγδεθλμπρστφωΔΣΩΓΛΦΨηκνξχψζ".map { Insercion(it.toString(), "Letra $it", it.toString()) },
    "Más" to listOf(
        Insercion("[ ]", "Corchetes que crecen", "\\left[", "\\right]"), Insercion("{ }", "Llaves que crecen", "\\left\\{", "\\right\\}"), Insercion("|x|", "Valor absoluto", "\\left|", "\\right|"),
        Insercion("x̄", "Raya encima", "\\overline{", "}"), Insercion("v⃗", "Vector", "\\vec{", "}"), Insercion("⇒", "Implica", " ⇒ "), Insercion("⇔", "Si y solo si", " ⇔ "),
        Insercion("∴", "Por lo tanto", "∴ "), Insercion("∈", "Pertenece", " ∈ "), Insercion("∉", "No pertenece", " ∉ "), Insercion("⊂", "Subconjunto", " ⊂ "),
        Insercion("∪", "Unión", " ∪ "), Insercion("∩", "Intersección", " ∩ "), Insercion("∅", "Conjunto vacío", "∅"), Insercion("∀", "Para todo", "∀"), Insercion("∃", "Existe", "∃"),
        Insercion("∠", "Ángulo", "∠"), Insercion("⊥", "Perpendicular", " ⊥ "), Insercion("∥", "Paralela", " ∥ ")
    ),
    "Respuesta" to listOf(
        Insercion("Marcar respuesta", "Marca cuál es la respuesta; se escribe con el formato elegido en Ajustes de escritura", "\\resultado{", "}"),
        Insercion("Recuadro", "Encierra solo esto en un recuadro", "\\boxed{", "}"), Insercion("Subrayar", "Subraya solo esto", "\\underline{", "}")
    )
)

@Composable
private fun Paleta(insertar: (String, String) -> Unit, junta: Boolean, onSiguiente: () -> Unit) {
    var grupo by rememberSaveable { mutableIntStateOf(0) }
    val c = Tf.c
    // cuando falta altura los grupos van todos seguidos en una sola fila
    val signos = remember(grupo, junta) { if (junta) PALETAS.flatMap { it.second }.distinctBy { it.rotulo } else PALETAS[grupo].second }
    Column(Modifier.fillMaxWidth().background(c.hundido), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!junta) Row(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            PALETAS.forEachIndexed { i, (nombre, _) ->
                Text(nombre, style = Tf.t.etiqueta, color = if (i == grupo) c.texto else c.suave, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { grupo = i }.padding(horizontal = 10.dp, vertical = 11.dp))
            }
        }
        Row(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().padding(top = if (junta) 4.dp else 0.dp, bottom = if (junta) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(start = 12.dp, end = 8.dp)) {
                items(signos, key = { it.rotulo }) { s ->
                    Box(
                        Modifier.height(44.dp).widthIn(min = 46.dp).clip(RoundedCornerShape(9.dp)).background(c.superficie).border(1.dp, c.linea, RoundedCornerShape(9.dp))
                            .clickable(onClickLabel = s.descripcion) { insertar(s.antes, s.despues) }.padding(horizontal = 11.dp), contentAlignment = Alignment.Center
                    ) { Text(s.rotulo, style = Tf.t.fuerte.copy(fontSize = 17.sp), color = c.texto, maxLines = 1) }
                }
            }
            Box(Modifier.width(1.dp).height(30.dp).background(c.linea))
            BotonIcono(Iconos.Adelante, "Ir al siguiente hueco", onSiguiente, Modifier.padding(horizontal = 4.dp))
        }
    }
}

// ---------------------------------------------------------------- mientras se genera
@Composable
internal fun Escribiendo(e: Generador.Estado.Escribiendo) {
    val c = Tf.c
    Box(Modifier.fillMaxSize().background(c.fondo.copy(alpha = 0.92f)).clickable(enabled = true, onClick = {}, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }), contentAlignment = Alignment.Center) {
        Column(Modifier.width(280.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LapizEscribiendo(Modifier.fillMaxWidth().height(70.dp))
            Text(
                if (e.total == 0) "Acomodando el texto" else if (e.pagina >= e.total) "Guardando" else "Escribiendo la página ${e.pagina + 1} de ${e.total}",
                style = Tf.t.seccion, color = c.texto, modifier = Modifier.padding(top = 18.dp, bottom = 14.dp)
            )
            Progreso(if (e.total == 0) 0.04f else e.pagina / e.total.toFloat())
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Un lápiz que va dejando su línea: lo único que se mueve mientras se espera. */
@Composable
private fun LapizEscribiendo(modifier: Modifier) {
    val quieto = LocalSinAnimacion.current
    val t = if (quieto) 1f else rememberInfiniteTransition(label = "lápiz").animateFloat(0f, 1f, infiniteRepeatable(tween(2100, easing = LinearEasing), RepeatMode.Restart), label = "avance").value
    val c = Tf.c
    Canvas(modifier) {
        fun punto(u: Float) = Offset(size.width * (0.06f + 0.80f * u), size.height * (0.80f + 0.10f * sin(u * 34f) * (0.6f + 0.4f * sin(u * 9f))))
        val n = (t * 120).toInt()
        val p = Path().apply { for (i in 0..n) { val q = punto(i / 120f); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }
        drawPath(p, c.texto.copy(alpha = 0.75f), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val q = punto(t)
        // el lápiz: punta, madera y barniz, inclinado como en la mano
        rotate(38f, q) {
            val a = 9.dp.toPx()
            val largo = size.height * 0.62f
            drawPath(Path().apply { moveTo(q.x, q.y); lineTo(q.x - a / 2, q.y - a * 1.25f); lineTo(q.x + a / 2, q.y - a * 1.25f); close() }, Color(0xFFEBCB9B))
            drawPath(Path().apply { moveTo(q.x, q.y); lineTo(q.x - a / 6, q.y - a * 0.42f); lineTo(q.x + a / 6, q.y - a * 0.42f); close() }, Color(0xFF33363C))
            drawRect(c.lapiz, Offset(q.x - a / 2, q.y - a * 1.25f - largo), Size(a, largo))
            drawRect(Color(0xFFD99F0E), Offset(q.x + a / 6, q.y - a * 1.25f - largo), Size(a / 3, largo))
            drawRect(Color(0xFFB9BEC7), Offset(q.x - a / 2, q.y - a * 1.25f - largo - a * 0.35f), Size(a, a * 0.35f))
            drawRect(c.goma, Offset(q.x - a / 2, q.y - a * 1.25f - largo - a * 0.95f), Size(a, a * 0.6f))
        }
    }
}
