package com.typeflow.app.pantallas

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.alcanceDePantalla
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Editar una hoja ya escrita. Se abre en modo normal; el modo preciso es opcional. */
@Composable
internal fun PantallaEditor(id: Long, pagina: Int) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    var trabajo by remember(id) { mutableStateOf<Trabajo?>(null) }
    var buscado by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { trabajo = n.trabajos.uno(id); buscado = true }
    val t = trabajo
    if (t == null) {
        Column(Modifier.fillMaxSize()) { Barra("Editar", { nav.atras() }); if (buscado) Vacio("Este trabajo ya no existe", "Puede que lo hayas eliminado.") }
        return
    }
    val alcance = alcanceDePantalla(id)
    val avisar = LocalAvisar.current
    val s = remember(id) { SesionEditor(n, t, alcance, avisar) }
    LaunchedEffect(s) { alcance.launch { s.abrir(pagina) } }
    DisposableEffect(s) { onDispose { s.cerrar() } }
    Editor(s)
}

/** Lo que se está escribiendo en un cuadro de texto: corregir algo o agregar algo nuevo. */
private sealed interface Escribe {
    data class Reemplazo(val texto: String) : Escribe
    data class Libre(val x: Float, val y: Float) : Escribe
    data class EnRenglon(val r: Int, val pos: Int) : Escribe
}

@Composable
private fun Editor(s: SesionEditor) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    var preciso by rememberSaveable { mutableStateOf(false) }
    var insertando by rememberSaveable { mutableStateOf(false) }
    var escribe by remember { mutableStateOf<Escribe?>(null) }
    var salir by rememberSaveable { mutableStateOf(false) }
    var guardando by remember { mutableStateOf(false) }
    val e = s.estado

    fun guardar(despues: () -> Unit = {}) {
        if (guardando) return
        guardando = true
        // fuera de la pantalla: si se sale mientras guarda, termina de guardar
        n.alcance.launch {
            runCatching { s.guardar() }.onSuccess { avisar("Cambios guardados"); despues() }.onFailure { avisar("No se pudieron guardar los cambios. Revisa que haya espacio libre.") }
            guardando = false
        }
    }
    fun atras() { if (insertando) insertando = false else if (s.estado?.cambios == true) salir = true else nav.atras() }
    BackHandler { atras() }
    // cerrar la app de golpe no debe costar el trabajo hecho
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (s.estado?.cambios == true) n.alcance.launch { runCatching { s.guardar() } } }

    Column(Modifier.fillMaxSize()) {
        Barra(if (preciso) "Editor avanzado" else "Editar", ::atras, e?.let { if (it.paginas > 1) "Página ${it.pagina + 1} de ${it.paginas}" else null }) {
            BotonIcono(Iconos.Deshacer, "Deshacer", { s.deshacer() }, habilitado = e?.deshacer == true)
            BotonIcono(Iconos.Rehacer, "Rehacer", { s.rehacer() }, habilitado = e?.rehacer == true)
            Menu(
                listOf(
                    OpcionMenu(if (preciso) "Volver al editor normal" else "Editor avanzado", Iconos.Precision) { preciso = !preciso; insertando = false },
                    OpcionMenu("Agregar una hoja al final", Iconos.PaginaNueva) { s.agregarHoja() },
                    OpcionMenu("Regresar renglones a su lugar", Iconos.Reiniciar) { if (s.estado?.movidos == true) s.restablecer() else avisar("Ningún renglón de esta hoja se ha movido.") }
                )
            )
            BotonTexto("Guardar", { guardar() }, habilitado = e?.cambios == true && !guardando, modifier = Modifier.testTag("guardar"))
        }
        if (s.falla != null) { Vacio("No se pudo abrir", s.falla.orEmpty(), icono = Iconos.Aviso, accion = "Volver", onAccion = { nav.atras() }); return@Column }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val alLado = maxWidth > maxHeight && maxWidth >= 640.dp
            // los controles nunca le quitan toda la pantalla a la hoja: si no caben, se deslizan
            val tope = maxOf(maxHeight - 200.dp, maxHeight * 0.5f)
            val hoja: @Composable (Modifier) -> Unit = { m ->
                HojaEditable(s, insertando, m, onTocarVacio = { x, y ->
                    insertando = false
                    val h = s.estado?.hueco(x, y)
                    escribe = if (h != null) Escribe.EnRenglon(h.first, h.second) else Escribe.Libre(x, y)
                }, onEditar = { s.sel?.let { q -> escribe = Escribe.Reemplazo(s.estado?.texto(q).orEmpty()) } })
            }
            val panel: @Composable ColumnScope.() -> Unit = {
                if (insertando) AvisoInsertar { insertando = false }
                else if (preciso) PanelPreciso(s) { s.sel?.let { q -> escribe = Escribe.Reemplazo(s.estado?.texto(q).orEmpty()) } }
                else PanelNormal(s, onInsertar = { insertando = true }, onEscribir = { escribe = it })
            }
            if (alLado) Row(Modifier.fillMaxSize()) {
                hoja(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(340.dp).fillMaxHeight().background(Tf.c.superficie).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical = 8.dp), content = panel)
            } else Column(Modifier.fillMaxSize()) {
                hoja(Modifier.weight(1f).fillMaxWidth())
                Raya()
                Column(
                    Modifier.fillMaxWidth().background(Tf.c.superficie).heightIn(max = tope).animateContentSize().verticalScroll(rememberScrollState())
                        .navigationBarsPadding().padding(top = 10.dp, bottom = 8.dp), content = panel
                )
            }
        }
    }
    when (val q = escribe) {
        is Escribe.Reemplazo -> DialogoTexto(
            when (s.nivel) { Nivel.RENGLON -> "Editar renglón"; Nivel.PALABRA -> "Editar palabra"; else -> "Cambiar letra" }, q.texto, "Texto", "Cambiar",
            { v -> escribe = null; if (v != q.texto) s.reemplazar(v) }, { escribe = null },
            nota = "Sale con la misma letra, tamaño y lápiz. Lo demás no cambia."
        )
        is Escribe.Libre -> DialogoInsertar(s.estado?.modo == Tipo.CALCULO, true, { t, calculo -> escribe = null; s.insertar(q.x, q.y, t, calculo) }, { escribe = null })
        is Escribe.EnRenglon -> DialogoInsertar(calculoInicial = false, permiteCalculo = false, { t, _ -> escribe = null; s.insertarEn(q.r, q.pos, t) }, { escribe = null })
        null -> Unit
    }
    if (salir) AlertDialog(
        onDismissRequest = { salir = false }, containerColor = Tf.c.superficie, shape = RoundedCornerShape(18.dp),
        title = { Text("¿Guardar los cambios?", style = Tf.t.titulo, color = Tf.c.texto) },
        text = { Text("Editaste esta hoja y todavía no la guardas.", style = Tf.t.cuerpo, color = Tf.c.suave) },
        confirmButton = { BotonTexto("Guardar", { salir = false; guardar { nav.atras() } }) },
        dismissButton = {
            Row {
                BotonTexto("Descartar", { salir = false; n.alcance.launch { runCatching { s.descartar() }; nav.atras() } }, peligro = true)
                BotonTexto("Seguir editando", { salir = false })
            }
        }
    )
}

@Composable
private fun HojaEditable(s: SesionEditor, insertando: Boolean, modifier: Modifier, onTocarVacio: (Float, Float) -> Unit, onEditar: () -> Unit) {
    val e = s.estado
    val im = s.imagen
    val azul = Color(0xFF2F63AE).toArgb()
    Box(modifier.background(Tf.c.hundido)) {
        AndroidView(
            factory = { ctx -> LienzoEditor(ctx).also { v -> v.contentDescription = "Hoja editable"; v.colorMarco = azul; s.vista = v } },
            modifier = Modifier.fillMaxSize().testTag("hoja"),
            update = { v ->
                v.ponerHoja(im)
                v.puedeArrastrar = !insertando
                v.marco = if (insertando) null else s.sel?.let { e?.marco(it) }
                v.pieza = if (insertando) null else s.pieza
                v.vecinos = if (insertando || e == null) emptyList() else vecinos(e, s.sel)
                v.alTocar = { x, y -> if (insertando) onTocarVacio(x, y) else s.elegir(e?.en(x, y, s.nivel, 26f)) }
                v.alDobleToque = { x, y ->
                    if (!insertando) { val q = e?.en(x, y, s.nivel, 26f); if (q != null) { if (q != s.sel) s.elegir(q); onEditar() } }
                }
                v.alSoltar = { dx, dy -> s.mover(dx, dy) }
            }
        )
        if (e == null) Cargando(Modifier.align(Alignment.Center), "Abriendo la hoja")
        else if (e.renglones.isEmpty() && !insertando) Text("Esta hoja está vacía", style = Tf.t.nota, color = Color(0xFF6B7280), modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp))
    }
    DisposableEffect(s) { onDispose { s.vista = null } }
}

/** Marcos tenues alrededor de lo elegido, para saber qué más se puede tocar en ese renglón. */
private fun vecinos(e: EstadoHoja, sel: Seleccion?): List<FloatArray> {
    if (sel == null) return emptyList()
    val r = e.renglon(sel) ?: return emptyList()
    return when (sel.nivel) {
        Nivel.RENGLON -> emptyList()
        Nivel.PALABRA -> r.palabras.filter { it.i != sel.w }.map { it.q }
        else -> e.palabra(sel)?.letras.orEmpty().filter { it.i != sel.l }.map { it.q }
    }
}

// ---------------------------------------------------------------- editor normal
@Composable
private fun SelectorNivel(s: SesionEditor) = Segmentos(
    listOf(Nivel.RENGLON to "Renglón", Nivel.PALABRA to "Palabra", Nivel.LETRA to "Letra"), s.nivel, { s.cambiarNivel(it) },
    Modifier.padding(horizontal = 16.dp), listOf(Iconos.Renglon, Iconos.Palabra, Iconos.Glifo)
)

@Composable
private fun ColumnScope.PanelNormal(s: SesionEditor, onInsertar: () -> Unit, onEscribir: (Escribe) -> Unit) {
    val e = s.estado ?: return
    val sel = s.sel
    var abierto by remember { mutableStateOf("") }
    SelectorNivel(s)
    if (sel == null) {
        Text(
            when (s.nivel) { Nivel.RENGLON -> "Toca un renglón para cambiarlo o arrastrarlo."; Nivel.PALABRA -> "Toca una palabra para cambiarla o arrastrarla."; else -> "Toca una letra para cambiarla o arrastrarla." },
            style = Tf.t.nota, color = Tf.c.suave, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 11.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonLapiz("Agregar texto", onInsertar, Modifier.weight(1f), Iconos.Insertar)
            if (e.paginas > 1) Paginador(s)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("«${e.texto(sel)}»", style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        BotonIcono(Iconos.Cerrar, "Quitar selección", { s.elegir(null) }, tinte = Tf.c.suave)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Herramienta(Iconos.Editar, "Cambiar") { onEscribir(Escribe.Reemplazo(e.texto(sel))) }
        Herramienta(Iconos.Gota, "Color", activa = abierto == "color") { abierto = if (abierto == "color") "" else "color" }
        Herramienta(Iconos.Tamano, "Tamaño", activa = abierto == "tamano") { abierto = if (abierto == "tamano") "" else "tamano" }
        Herramienta(Iconos.Insertar, "Agregar", activa = abierto == "agregar") { abierto = if (abierto == "agregar") "" else "agregar" }
        Herramienta(Iconos.Eliminar, "Borrar", peligro = true) { s.eliminar() }
    }
    AnimatedVisibility(abierto == "color") { FilaTintas(tintaDe(e, sel)) { s.colorear(it) } }
    AnimatedVisibility(abierto == "tamano") { FilaTamano(s, listOf(0.9f to "Más chico", 1.1f to "Más grande")) }
    AnimatedVisibility(abierto == "agregar") {
        val r = e.renglon(sel)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sel.nivel == Nivel.RENGLON) {
                BotonLinea("Al principio", { onEscribir(Escribe.EnRenglon(sel.r, 0)) }, Modifier.weight(1f))
                BotonLinea("Al final", { onEscribir(Escribe.EnRenglon(sel.r, r?.palabras?.size ?: 0)) }, Modifier.weight(1f))
            } else {
                BotonLinea("Antes", { onEscribir(Escribe.EnRenglon(sel.r, sel.w)) }, Modifier.weight(1f))
                BotonLinea("Después", { onEscribir(Escribe.EnRenglon(sel.r, sel.w + 1)) }, Modifier.weight(1f))
            }
        }
    }
}

private fun tintaDe(e: EstadoHoja, s: Seleccion): String {
    val letras = when (s.nivel) {
        Nivel.RENGLON -> e.renglon(s)?.palabras?.flatMap { it.letras }
        Nivel.PALABRA -> e.palabra(s)?.letras
        else -> listOfNotNull(e.letra(s))
    }.orEmpty()
    // «» quiere decir «la tinta de la hoja»; si hay varias no se marca ninguna
    return letras.map { it.tinta.ifEmpty { e.tinta } }.distinct().singleOrNull().orEmpty()
}

@Composable
private fun RowScope.Herramienta(icono: ImageVector, nombre: String, activa: Boolean = false, peligro: Boolean = false, onClick: () -> Unit) {
    val c = Tf.c
    val color = if (peligro) c.goma else if (activa) c.azul else c.texto
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (activa) c.azulTinte else Color.Transparent).clickable(onClick = onClick).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icono, null, Modifier.size(23.dp), tint = color)
        Text(nombre, style = Tf.t.pie, color = color, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
    }
}

@Composable
private fun FilaTintas(actual: String, onElegir: (String) -> Unit) {
    val n = LocalNucleo.current
    val tintas by n.tintas.collectAsState()
    val c = Tf.c
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val (grafitos, liquidas) = tintas.partition { it.esGrafito }
        (liquidas + grafitos).forEach { t ->
            Column(
                Modifier.width(66.dp).clip(RoundedCornerShape(10.dp)).clickable { onElegir(t.id) }.semantics { contentDescription = nombreTinta(t) + if (t.id == actual) ", en uso" else "" }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(34.dp).border(if (t.id == actual) 2.5.dp else 1.dp, if (t.id == actual) c.azul else c.linea, CircleShape).padding(5.dp).clip(CircleShape).background(Color(t.color)))
                Text(if (t.id == "grafito:mecanico") "Mecánico" else t.nombre, style = Tf.t.pie, color = c.suave, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun FilaTamano(s: SesionEditor, pasos: List<Pair<Float, String>>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pasos.forEach { (k, nombre) -> BotonLinea(nombre, { s.escalar(k) }, Modifier.weight(1f)) }
    }
}

@Composable
private fun Paginador(s: SesionEditor) {
    val e = s.estado ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        BotonIcono(Iconos.Atras, "Página anterior", { s.irA(e.pagina - 1) }, habilitado = e.pagina > 0)
        Text("${e.pagina + 1}/${e.paginas}", style = Tf.t.etiqueta, color = Tf.c.texto)
        BotonIcono(Iconos.Adelante, "Página siguiente", { s.irA(e.pagina + 1) }, habilitado = e.pagina < e.paginas - 1)
    }
}

@Composable
private fun AvisoInsertar(onCancelar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Iconos.Insertar, null, Modifier.size(24.dp), tint = Tf.c.azul)
        Text("Toca la hoja donde quieras escribir. En un espacio vacío empieza un renglón; entre dos palabras se abre lugar.", style = Tf.t.nota, color = Tf.c.texto, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
        BotonTexto("Cancelar", onCancelar)
    }
}

@Composable
internal fun DialogoInsertar(calculoInicial: Boolean, permiteCalculo: Boolean, onAceptar: (String, Boolean) -> Unit, onCerrar: () -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue("")) }
    var calculo by remember { mutableStateOf(calculoInicial) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    AlertDialog(
        onDismissRequest = onCerrar, containerColor = Tf.c.superficie, shape = RoundedCornerShape(18.dp),
        title = { Text("Agregar", style = Tf.t.titulo, color = Tf.c.texto) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (permiteCalculo) Segmentos(listOf("texto" to "Texto", "calculo" to "Cálculo"), if (calculo) "calculo" else "texto", { calculo = it == "calculo" })
                Campo(
                    v, { v = it }, if (calculo) "x = \\frac{1}{2}" else "Escribe aquí", estilo = if (calculo) Tf.t.cuerpo.copy(fontFamily = FontFamily.Monospace) else Tf.t.cuerpo,
                    modifier = Modifier.fillMaxWidth().focusRequester(foco).clip(RoundedCornerShape(10.dp)).background(Tf.c.hundido).padding(14.dp).heightIn(max = 200.dp).testTag("insertar")
                )
                Text("Sale con la letra, el tamaño y el lápiz de este trabajo.", style = Tf.t.nota, color = Tf.c.suave)
            }
        },
        confirmButton = { BotonTexto("Agregar", { onAceptar(v.text, calculo) }, habilitado = v.text.isNotBlank(), modifier = Modifier.testTag("aceptar")) },
        dismissButton = { BotonTexto("Cancelar", onCerrar) }
    )
}

// ---------------------------------------------------------------- editor avanzado
private val PASOS = listOf(1, 2, 5, 10, 25)

@Composable
private fun ColumnScope.PanelPreciso(s: SesionEditor, onCambiar: () -> Unit) {
    val e = s.estado ?: return
    val sel = s.sel
    var paso by rememberSaveable { mutableIntStateOf(5) }
    var siguientes by rememberSaveable { mutableStateOf(false) }
    var lista by rememberSaveable { mutableStateOf(false) }
    SelectorNivel(s)
    val q = sel?.let { e.marco(it) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (sel == null) "Nada seleccionado" else "«${e.texto(sel)}»", style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (q == null) "Toca la hoja o elige en la lista" else "x ${q[0].roundToInt()}  y ${q[1].roundToInt()}  ancho ${(q[2] - q[0]).roundToInt()}  alto ${(q[5] - q[1]).roundToInt()} px",
                style = Tf.t.nota, color = Tf.c.suave
            )
        }
        if (e.paginas > 1) Paginador(s)
        BotonIcono(if (lista) Iconos.Abajo else Iconos.Renglon, if (lista) "Ocultar lista de renglones" else "Lista de renglones", { lista = !lista }, activo = lista)
    }
    AnimatedVisibility(lista) { ListaRenglones(s, e) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Cruz(sel != null) { dx, dy -> s.mover(dx * paso.toFloat(), dy * paso.toFloat(), siguientes, empujon = true) }
        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Paso en píxeles", style = Tf.t.nota, color = Tf.c.suave)
            Segmentos(PASOS.map { it.toString() to it.toString() }, paso.toString(), { paso = it.toInt() })
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.95f to "−5 %", 0.99f to "−1 %", 1.01f to "+1 %", 1.05f to "+5 %").forEach { (k, t) ->
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(9.dp)).background(Tf.c.hundido).clickable(enabled = sel != null) { s.escalar(k) }, contentAlignment = Alignment.Center) {
                        Text(t, style = Tf.t.etiqueta, color = if (sel != null) Tf.c.texto else Tf.c.tenue, maxLines = 1)
                    }
                }
            }
        }
    }
    if (s.nivel == Nivel.RENGLON) Interruptor("Mover también los de abajo", siguientes, { siguientes = it }, detalle = "El elegido y todos los que le siguen")
    if (sel != null && !lista) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Herramienta(Iconos.Editar, "Cambiar", onClick = onCambiar)
            Herramienta(Iconos.Eliminar, "Borrar", peligro = true) { s.eliminar() }
        }
        FilaTintas(tintaDe(e, sel)) { s.colorear(it) }
    }
}

/** Flechas para mover de a poco. */
@Composable
private fun Cruz(habilitada: Boolean, onMover: (Int, Int) -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(Tf.c.hundido), horizontalAlignment = Alignment.CenterHorizontally) {
        BotonIcono(Iconos.Arriba, "Subir", { onMover(0, -1) }, habilitado = habilitada)
        Row {
            BotonIcono(Iconos.Atras, "Mover a la izquierda", { onMover(-1, 0) }, habilitado = habilitada)
            Spacer(Modifier.size(width = 20.dp, height = 48.dp))
            BotonIcono(Iconos.Adelante, "Mover a la derecha", { onMover(1, 0) }, habilitado = habilitada)
        }
        BotonIcono(Iconos.Abajo, "Bajar", { onMover(0, 1) }, habilitado = habilitada)
    }
}

@Composable
private fun ListaRenglones(s: SesionEditor, e: EstadoHoja) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 190.dp).padding(vertical = 6.dp).background(Tf.c.fondo)) {
        items(e.renglones, key = { it.i }) { r ->
            val aqui = s.sel?.r == r.i
            Row(
                Modifier.fillMaxWidth().background(if (aqui) Tf.c.azulTinte else Color.Transparent)
                    .clickable { if (s.nivel != Nivel.RENGLON) { s.elegir(null); s.cambiarNivel(Nivel.RENGLON) }; s.elegir(Seleccion(Nivel.RENGLON, r.i)) }
                    .padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${r.i + 1}", style = Tf.t.etiqueta, color = Tf.c.tenue, modifier = Modifier.width(30.dp))
                Text(r.t.ifEmpty { "Trazo a mano" }, style = Tf.t.nota, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (r.encimado) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Iconos.Aviso, null, Modifier.size(17.dp), tint = Tf.c.goma)
                    Text("Encimado", style = Tf.t.pie, color = Tf.c.goma, modifier = Modifier.padding(start = 5.dp))
                }
            }
        }
    }
}
