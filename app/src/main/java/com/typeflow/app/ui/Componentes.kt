@file:OptIn(ExperimentalMaterial3Api::class)

package com.typeflow.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.typeflow.app.datos.Guardado
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

internal val Hoja = RoundedCornerShape(5.dp)
internal val Pieza = RoundedCornerShape(12.dp)

// ---------------------------------------------------------------- botones
/** Acción principal de una pantalla. Solo hay una a la vista; [compacto] es para cuando va en la barra de arriba. */
@Composable
internal fun BotonLapiz(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, icono: ImageVector? = null,
    habilitado: Boolean = true, ocupado: Boolean = false, compacto: Boolean = false
) {
    val c = Tf.c
    val fuente = remember { MutableInteractionSource() }
    Button(
        onClick = onClick, enabled = habilitado && !ocupado, modifier = modifier.hundirse(fuente).heightIn(min = if (compacto) 40.dp else 52.dp), shape = Pieza, interactionSource = fuente,
        contentPadding = PaddingValues(horizontal = if (compacto) 13.dp else 22.dp, vertical = 8.dp), colors = ButtonDefaults.buttonColors(
            containerColor = c.lapiz, contentColor = c.sobreLapiz,
            disabledContainerColor = if (ocupado) c.lapiz else c.hundido, disabledContentColor = if (ocupado) c.sobreLapiz else c.tenue
        )
    ) {
        if (ocupado) CircularProgressIndicator(Modifier.size(19.dp), color = c.sobreLapiz, strokeWidth = 2.dp)
        else if (icono != null) Icon(icono, null, Modifier.size(if (compacto) 18.dp else 21.dp))
        if (ocupado || icono != null) Spacer(Modifier.width(if (compacto) 7.dp else 10.dp))
        Text(texto, style = if (compacto) Tf.t.fuerte else Tf.t.seccion, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun BotonLinea(
    texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, icono: ImageVector? = null,
    habilitado: Boolean = true, peligro: Boolean = false
) {
    val c = Tf.c
    val fuente = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick, enabled = habilitado, modifier = modifier.hundirse(fuente).heightIn(min = 52.dp), shape = Pieza, interactionSource = fuente,
        border = BorderStroke(1.dp, c.linea),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.superficie, contentColor = if (peligro) c.goma else c.texto, disabledContentColor = c.tenue),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (icono != null) {
            Icon(icono, null, Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
        }
        Text(texto, style = Tf.t.fuerte, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun BotonTexto(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, habilitado: Boolean = true, peligro: Boolean = false) {
    TextButton(
        onClick = onClick, enabled = habilitado, modifier = modifier, shape = Pieza,
        colors = ButtonDefaults.textButtonColors(contentColor = if (peligro) Tf.c.goma else Tf.c.azul, disabledContentColor = Tf.c.tenue)
    ) { Text(texto, style = Tf.t.fuerte) }
}

@Composable
internal fun BotonIcono(
    icono: ImageVector, descripcion: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    habilitado: Boolean = true, activo: Boolean = false, tinte: Color = Color.Unspecified
) {
    val c = Tf.c
    val color = when {
        !habilitado -> c.tenue.copy(alpha = 0.55f)
        tinte != Color.Unspecified -> tinte
        activo -> c.azul
        else -> c.texto
    }
    Box(
        modifier.widthIn(max = 48.dp).height(48.dp).defaultMinSize(minWidth = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (activo) c.azulTinte else Color.Transparent)
            .clickable(enabled = habilitado, role = Role.Button, onClickLabel = descripcion, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icono, descripcion, Modifier.size(24.dp), tint = color) }
}

// ---------------------------------------------------------------- estructura
/** Un teléfono acostado: hay poco de alto, así que los encabezados y las zonas fijas se encogen para dejarle el lugar al contenido. */
@Composable
internal fun pantallaBaja(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/** Encabezado de pantalla. Con [onAtras] es una pantalla interior; sin él, una de las pestañas. */
@Composable
internal fun Barra(titulo: String, onAtras: (() -> Unit)? = null, detalle: String? = null, debajo: (@Composable () -> Unit)? = null, acciones: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Tf.c.fondo).windowInsetsPadding(WindowInsets.statusBars).heightIn(min = if (pantallaBaja()) 48.dp else 60.dp)
            .padding(start = if (onAtras != null) 6.dp else 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onAtras != null) BotonIcono(Iconos.Atras, "Volver", onAtras)
        Column(Modifier.weight(1f).padding(horizontal = if (onAtras != null) 4.dp else 0.dp, vertical = if (pantallaBaja()) 3.dp else 8.dp)) {
            Text(
                titulo, style = if (onAtras != null) Tf.t.titulo else Tf.t.titular, color = Tf.c.texto, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }
            )
            if (detalle != null) Text(detalle, style = Tf.t.nota, color = Tf.c.suave, maxLines = 1, overflow = TextOverflow.Ellipsis)
            debajo?.invoke()
        }
        acciones()
    }
}

/** «Guardado», con un punto que late mientras se está escribiendo en el disco. [cosa] es «hoja» o «página». */
@Composable
internal fun EstadoGuardado(e: Guardado, indice: Int, total: Int, cosa: String) {
    // un guardado normal tarda milisegundos: solo se nombra si se alarga
    var tarda by remember { mutableStateOf(false) }
    LaunchedEffect(e == Guardado.Listo) { tarda = false; if (e != Guardado.Listo) { delay(260); tarda = true } }
    val k by animateFloatAsState(if (tarda) 1f else 0f, tween(180), label = "guardando")
    val color by animateColorAsState(when { e == Guardado.Falla -> Tf.c.goma; tarda -> Tf.c.lapiz; else -> Tf.c.verde }, tween(180), label = "punto")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.graphicsLayer { scaleX = 1f + k * 0.4f; scaleY = 1f + k * 0.4f }.size(6.dp).clip(CircleShape).background(color))
        val tono = if (e == Guardado.Falla) Tf.c.goma else Tf.c.suave
        // en una barra angosta el número de hoja se ve completo o no se ve
        androidx.compose.ui.layout.Layout({
            Text(when { e == Guardado.Falla -> "Sin guardar"; tarda -> "Guardando"; else -> "Guardado" }, style = Tf.t.pie, color = tono, maxLines = 1, modifier = Modifier.testTag("estado_guardado"))
            if (total > 1) Text(", $cosa ${indice + 1} de $total", style = Tf.t.pie, color = tono, maxLines = 1)
        }, Modifier.padding(start = 6.dp)) { piezas, caben ->
            val libre = caben.copy(minWidth = 0, minHeight = 0)
            val estado = piezas[0].measure(libre)
            val lugar = piezas.getOrNull(1)?.takeIf { it.maxIntrinsicWidth(estado.height) <= caben.maxWidth - estado.width }?.measure(libre)
            layout(estado.width + (lugar?.width ?: 0), estado.height) { estado.place(0, 0); lugar?.place(estado.width, 0) }
        }
    }
}

/** Lo que ocupa la barra de navegación del teléfono, para que lo último de una lista no quede debajo. */
@Composable
internal fun margenInferior(extra: Dp = 24.dp): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extra

/** Ancho cómodo de leer. En tabletas el contenido queda centrado en vez de estirarse. */
internal val ANCHO_LECTURA = 760.dp

@Composable
internal fun Desplazable(modifier: Modifier = Modifier, abajo: Dp = 24.dp, espacio: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = abajo), verticalArrangement = Arrangement.spacedBy(espacio), content = content)
    }
}

/** Márgenes de una cuadrícula. Con un [ancho] límite, en tabletas queda centrada y aun así se desplaza tocando las orillas. */
@Composable
internal fun ConMargenes(modifier: Modifier = Modifier, arriba: Dp = 8.dp, abajo: Dp = margenInferior(28.dp), ancho: Dp = Dp.Infinity, content: @Composable (PaddingValues) -> Unit) = BoxWithConstraints(modifier) {
    val lado = maxOf(20.dp, (maxWidth - ancho) / 2)
    content(PaddingValues(start = lado, end = lado, top = arriba, bottom = abajo))
}

/** Zona fija de abajo con las acciones de la pantalla. */
@Composable
internal fun Pie(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val avisar = LocalAvisar.current
    val yo = remember { Any() }
    DisposableEffect(avisar) { onDispose { avisar.pie(yo, null) } }
    Column(modifier.fillMaxWidth().onGloballyPositioned { avisar.pie(yo, it.positionInWindow().y) }.background(Tf.c.superficie)) {
        Raya()
        Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = if (pantallaBaja()) 6.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
internal fun Seccion(titulo: String, modifier: Modifier = Modifier, accion: String? = null, onAccion: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(titulo, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.weight(1f).semantics { heading() })
        if (accion != null) BotonTexto(accion, onAccion)
    }
}

/** Nombre de un grupo dentro de una sección. */
@Composable
internal fun Subtitulo(titulo: String, modifier: Modifier = Modifier) =
    Text(titulo, style = Tf.t.nota, color = Tf.c.suave, modifier = modifier.semantics { heading() })

@Composable
internal fun Raya(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Tf.c.linea))

/** Renglón de una lista de opciones: icono, nombre, dato y a dónde lleva. */
@Composable
internal fun Fila(
    titulo: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, icono: ImageVector? = null, detalle: String? = null,
    dato: String? = null, elegida: Boolean = false, final: (@Composable () -> Unit)? = null
) {
    val c = Tf.c
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(if (elegida) c.azulTinte else Color.Transparent).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icono != null) {
            Icon(icono, null, Modifier.size(24.dp), tint = if (elegida) c.azul else c.suave)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = Tf.t.fuerte, color = c.texto)
            if (detalle != null) Text(detalle, style = Tf.t.nota, color = c.suave)
        }
        if (dato != null) Text(dato, style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(start = 10.dp))
        if (final != null) final()
        else if (onClick != null) Icon(if (elegida) Iconos.Listo else Iconos.Adelante, null, Modifier.padding(start = 8.dp).size(19.dp), tint = if (elegida) c.azul else c.tenue)
    }
}

/** Grupo de filas sobre una superficie continua, separadas por rayas y no por tarjetas. */
@Composable
internal fun Grupo(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza), content = content)
}

/** Elección entre pocas opciones que se excluyen. */
@Composable
internal fun Segmentos(opciones: List<Pair<String, String>>, elegido: String, onElegir: (String) -> Unit, modifier: Modifier = Modifier, iconos: List<ImageVector>? = null) {
    val c = Tf.c
    Row(modifier.fillMaxWidth().clip(Pieza).background(c.hundido).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        opciones.forEachIndexed { i, (id, nombre) ->
            val si = id == elegido
            val fondo by animateColorAsState(if (si) c.superficie else Color.Transparent, tween(140), label = "segmento")
            Row(
                Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(9.dp)).background(fondo)
                    .selectable(selected = si, role = Role.Tab, onClick = { onElegir(id) }).padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                if (iconos != null) {
                    Icon(iconos[i], null, Modifier.size(19.dp), tint = if (si) c.texto else c.suave)
                    Spacer(Modifier.width(7.dp))
                }
                Text(nombre, style = Tf.t.etiqueta, color = if (si) c.texto else c.suave, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Opción suelta, para filtros y palabras de práctica. */
@Composable
internal fun Ficha(texto: String, elegida: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icono: ImageVector? = null) {
    val c = Tf.c
    Row(
        modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(9.dp)).background(if (elegida) c.texto else c.superficie)
            .border(1.dp, if (elegida) c.texto else c.linea, RoundedCornerShape(9.dp))
            .selectable(selected = elegida, onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icono != null) {
            Icon(icono, null, Modifier.size(17.dp), tint = if (elegida) c.superficie else c.suave)
            Spacer(Modifier.width(7.dp))
        }
        Text(texto, style = Tf.t.etiqueta, color = if (elegida) c.superficie else c.texto, maxLines = 1)
    }
}

@Composable
internal fun Deslizador(etiqueta: String, valor: Float, rango: ClosedFloatingPointRange<Float>, dato: String, onCambio: (Float) -> Unit, modifier: Modifier = Modifier, pasos: Int = 0, onFin: () -> Unit = {}) {
    val c = Tf.c
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(etiqueta, style = Tf.t.fuerte, color = c.texto, modifier = Modifier.weight(1f))
            Text(dato, style = Tf.t.nota, color = c.suave)
        }
        Slider(
            value = valor.coerceIn(rango.start, rango.endInclusive), onValueChange = onCambio, valueRange = rango, steps = pasos, onValueChangeFinished = onFin,
            modifier = Modifier.semantics { contentDescription = "$etiqueta: $dato" },
            thumb = { Box(Modifier.size(24.dp).clip(CircleShape).background(c.fondo).padding(2.dp).clip(CircleShape).background(c.texto)) },
            track = { e ->
                // la raya parte del cero: en los ajustes que van a los dos lados, del centro
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    fun x(v: Float) = size.width * (v - rango.start) / (rango.endInclusive - rango.start)
                    val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                    drawRoundRect(c.linea, cornerRadius = r)
                    val a = x(if (rango.start < 0f) 0f else rango.start); val b = x(e.value)
                    drawRoundRect(c.texto, Offset(minOf(a, b), 0f), androidx.compose.ui.geometry.Size(kotlin.math.abs(b - a), size.height), r)
                }
            }
        )
    }
}

/** Un número que sube y baja de uno en uno. */
@Composable
internal fun Contador(titulo: String, valor: Int, rango: IntRange, onCambio: (Int) -> Unit, modifier: Modifier = Modifier, detalle: String? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, style = Tf.t.fuerte, color = Tf.c.texto)
            if (detalle != null) Text(detalle, style = Tf.t.nota, color = Tf.c.suave)
        }
        BotonIcono(Iconos.Menos, "$titulo: menos", { onCambio(valor - 1) }, habilitado = valor > rango.first)
        Text("$valor", style = Tf.t.seccion, color = Tf.c.texto, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = 26.dp))
        BotonIcono(Iconos.Crear, "$titulo: más", { onCambio(valor + 1) }, habilitado = valor < rango.last)
    }
}

@Composable
internal fun Interruptor(titulo: String, activo: Boolean, onCambio: (Boolean) -> Unit, modifier: Modifier = Modifier, detalle: String? = null) {
    val c = Tf.c
    Row(modifier.fillMaxWidth().clickable(role = Role.Switch) { onCambio(!activo) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(titulo, style = Tf.t.fuerte, color = c.texto)
            if (detalle != null) Text(detalle, style = Tf.t.nota, color = c.suave)
        }
        Switch(
            checked = activo, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = c.azul, checkedThumbColor = c.superficie, uncheckedTrackColor = c.hundido, uncheckedThumbColor = c.tenue, uncheckedBorderColor = c.linea)
        )
    }
}

// ---------------------------------------------------------------- texto
@Composable
internal fun Campo(
    valor: TextFieldValue, onCambio: (TextFieldValue) -> Unit, ayuda: String, modifier: Modifier = Modifier,
    estilo: TextStyle = Tf.t.cuerpo, unaLinea: Boolean = false, teclado: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
) {
    val c = Tf.c
    BasicTextField(
        value = valor, onValueChange = onCambio, textStyle = estilo.copy(color = c.texto), cursorBrush = SolidColor(c.azul),
        singleLine = unaLinea, keyboardOptions = teclado, modifier = modifier,
        decorationBox = { campo ->
            Box {
                // la ayuda se dibuja aparte del valor: nunca puede convertirse en contenido
                if (valor.text.isEmpty()) Text(ayuda, style = estilo, color = c.tenue)
                campo()
            }
        }
    )
}

@Composable
internal fun DialogoTexto(titulo: String, inicial: String, ayuda: String, aceptar: String, onAceptar: (String) -> Unit, onCerrar: () -> Unit, permitirVacio: Boolean = false, variasLineas: Boolean = false, nota: String? = null, extra: @Composable () -> Unit = {}) {
    val c = Tf.c
    var v by remember { mutableStateOf(TextFieldValue(inicial, TextRange(0, inicial.length))) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    AlertDialog(
        modifier = Modifier.entrada(), onDismissRequest = onCerrar, containerColor = c.superficie, shape = RoundedCornerShape(18.dp),
        title = { Text(titulo, style = Tf.t.titulo, color = c.texto) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Campo(
                    v, { v = it }, ayuda, unaLinea = !variasLineas,
                    modifier = Modifier.fillMaxWidth().focusRequester(foco).clip(RoundedCornerShape(10.dp)).background(c.hundido).padding(14.dp).heightIn(max = 220.dp)
                )
                if (nota != null) Text(nota, style = Tf.t.nota, color = c.suave)
                extra()
            }
        },
        confirmButton = { BotonTexto(aceptar, { onAceptar(v.text) }, habilitado = permitirVacio || v.text.isNotBlank()) },
        dismissButton = { BotonTexto("Cancelar", onCerrar) }
    )
}

@Composable
internal fun DialogoConfirmar(titulo: String, texto: String, accion: String, onAceptar: () -> Unit, onCerrar: () -> Unit) {
    AlertDialog(
        modifier = Modifier.entrada(), onDismissRequest = onCerrar, containerColor = Tf.c.superficie, shape = RoundedCornerShape(18.dp),
        title = { Text(titulo, style = Tf.t.titulo, color = Tf.c.texto) },
        text = { Text(texto, style = Tf.t.cuerpo, color = Tf.c.suave) },
        confirmButton = { BotonTexto(accion, onAceptar, peligro = true) },
        dismissButton = { BotonTexto("Cancelar", onCerrar) }
    )
}

@Composable
internal fun Panel(titulo: String, onCerrar: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val estado = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onCerrar, sheetState = estado, containerColor = Tf.c.fondo, contentColor = Tf.c.texto,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Tf.c.linea)) }
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 18.dp)) {
            Text(titulo, style = Tf.t.titulo, color = Tf.c.texto, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp).semantics { heading() })
            content()
        }
    }
}

internal data class OpcionMenu(val texto: String, val icono: ImageVector, val peligro: Boolean = false, val accion: () -> Unit)

/** Botón de tres puntos con acciones sobre un elemento. */
@Composable
internal fun Menu(opciones: List<OpcionMenu>, modifier: Modifier = Modifier, descripcion: String = "Más opciones") {
    var abierto by remember { mutableStateOf(false) }
    Box(modifier) {
        BotonIcono(Iconos.Mas, descripcion, { abierto = true })
        DropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(12.dp)) {
            opciones.forEach { o ->
                val color = if (o.peligro) Tf.c.goma else Tf.c.texto
                DropdownMenuItem(
                    text = { Text(o.texto, style = Tf.t.fuerte, color = color) },
                    leadingIcon = { Icon(o.icono, null, Modifier.size(21.dp), tint = color) },
                    onClick = { abierto = false; o.accion() }
                )
            }
        }
    }
}

/** Para trabajo que toca vistas de Android: corre siempre en el hilo principal y termina al cerrar la pantalla. */
@Composable
internal fun alcanceDePantalla(clave: Any?): CoroutineScope {
    val a = remember(clave) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    DisposableEffect(a) { onDispose { a.cancel() } }
    return a
}

// ---------------------------------------------------------------- estados
@Composable
internal fun Vacio(titulo: String, texto: String, modifier: Modifier = Modifier, icono: ImageVector? = null, accion: String? = null, onAccion: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (icono != null) Icon(icono, null, Modifier.entrada(0.6f).size(38.dp), tint = Tf.c.tenue)
        Text(titulo, style = Tf.t.seccion, color = Tf.c.texto, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
        Text(texto, style = Tf.t.cuerpo, color = Tf.c.suave, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (accion != null) BotonLapiz(accion, onAccion, Modifier.padding(top = 20.dp))
    }
}

@Composable
internal fun Mensaje(texto: String, modifier: Modifier = Modifier, error: Boolean = false, onCerrar: (() -> Unit)? = null) {
    val c = Tf.c
    Row(
        modifier.fillMaxWidth().clip(Pieza).background(if (error) c.gomaTinte else c.lapizTinte).padding(start = 14.dp, top = 11.dp, bottom = 11.dp, end = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(if (error) Iconos.Aviso else Iconos.Info, null, Modifier.size(21.dp), tint = if (error) c.goma else c.lapizFuerte)
        Text(texto, style = Tf.t.nota, color = c.texto, modifier = Modifier.weight(1f).padding(horizontal = 11.dp))
        if (onCerrar != null) Icon(Iconos.Cerrar, "Cerrar aviso", Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onCerrar).padding(7.dp), tint = c.suave)
    }
}

@Composable
internal fun Cargando(modifier: Modifier = Modifier, texto: String? = null) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        RayaEnMarcha(Modifier.width(74.dp).height(12.dp))
        if (texto != null) Text(texto, style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 12.dp))
    }
}

/** Avance con forma de renglón: se va llenando con una raya de lápiz. */
@Composable
internal fun Progreso(fraccion: Float, modifier: Modifier = Modifier, alto: Dp = 6.dp) {
    val c = Tf.c
    Box(modifier.fillMaxWidth().height(alto).clip(RoundedCornerShape(alto / 2)).background(c.linea)) {
        Box(Modifier.fillMaxWidth(fraccion.coerceIn(0f, 1f)).height(alto).clip(RoundedCornerShape(alto / 2)).background(c.lapiz))
    }
}

// ---------------------------------------------------------------- papel
/** Pedazo de hoja rayada con su margen: donde la app muestra escritura de verdad. */
@Composable
internal fun Papel(modifier: Modifier = Modifier, renglon: Dp = 30.dp, margen: Dp = 0.dp, content: @Composable BoxScope.() -> Unit) {
    val c = Tf.c
    Box(modifier.background(c.papel)) {
        Canvas(Modifier.matchParentSize()) {
            val paso = renglon.toPx()
            var y = paso
            while (y < size.height - 1) {
                drawLine(c.renglon, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += paso
            }
            if (margen > 0.dp) drawLine(c.margen, Offset(margen.toPx(), 0f), Offset(margen.toPx(), size.height), 1.dp.toPx())
        }
        content()
    }
}

/** Raya hecha a mano, para señalar dónde está la persona. Siempre la misma ondulación. */
@Composable
internal fun RayaDeLapiz(modifier: Modifier = Modifier, color: Color = Tf.c.lapiz, grosor: Dp = 3.dp, hasta: () -> Float = { 1f }) {
    Canvas(modifier) { tramoDeOnda(0f, hasta(), color, grosor.toPx()) }
}

/** Imagen que pinta el motor. Mientras llega, el espacio queda reservado y en blanco. */
@Composable
internal fun Dibujo(clave: Any?, descripcion: String?, modifier: Modifier = Modifier, escala: ContentScale = ContentScale.Fit, alineacion: Alignment = Alignment.Center, pintar: suspend () -> android.graphics.Bitmap?) {
    val b by produceState<android.graphics.Bitmap?>(null, clave) { value = pintar() }
    // el cambio se funde con lo anterior: se ve qué cambió y no parpadea
    Crossfade(b, modifier, tween(if (LocalSinAnimacion.current) 0 else 150), label = "dibujo") { x ->
        if (x != null) Image(x.asImageBitmap(), descripcion, Modifier.fillMaxSize(), contentScale = escala, alignment = alineacion)
    }
}

/** Hoja en miniatura con el grosor de una hoja: borde fino y una línea de sombra abajo. */
@Composable
internal fun MarcoHoja(modifier: Modifier = Modifier, elegida: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val c = Tf.c
    Box(
        modifier.border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Hoja).clip(Hoja).background(c.papel),
        content = content
    )
}

@Composable
internal fun Modifier.toque(onClick: () -> Unit): Modifier =
    this.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
internal fun Etiqueta(texto: String, modifier: Modifier = Modifier, color: Color = Tf.c.suave, fondo: Color = Tf.c.hundido) {
    Text(texto, style = Tf.t.pie, color = color, modifier = modifier.clip(RoundedCornerShape(5.dp)).background(fondo).defaultMinSize(minWidth = 18.dp).padding(horizontal = 7.dp, vertical = 3.dp), maxLines = 1)
}

internal val SinForma = RectangleShape
