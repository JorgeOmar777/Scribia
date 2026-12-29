package com.typeflow.app.pantallas

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Guardado
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.lienzo.LienzoEditor
import com.typeflow.app.lienzo.LienzoTeclado
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.EstadoGuardado
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.alcanceDePantalla
import com.typeflow.app.ui.entrada
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Con qué se abre el editor cuando no se pide una página: el teclado, sobre una hoja nueva o al final de una ya escrita. */
internal object AlAbrir { const val TECLADO = "teclado"; const val NUEVO = "nuevo" }

/** Una hoja en blanco para escribirla con el teclado. Se crea aquí para que la pantalla aparezca de inmediato. */
@Composable
internal fun PantallaHojaNueva(lugar: Long) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    var id by rememberSaveable { mutableLongStateOf(0L) }
    var falla by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (id == 0L) runCatching { n.trabajos.crearEnBlanco(n.ajustes.estilo.value, lugar) }.onSuccess { id = it.id }.onFailure { falla = mensajeDe(it, "No se pudo preparar la hoja.") }
    }
    if (id != 0L) PantallaEditor(id, AlAbrir.NUEVO)
    else Column(Modifier.fillMaxSize()) {
        Barra("Escribir", { nav.atras() })
        val f = falla
        if (f != null) Vacio("No se pudo preparar la hoja", f, icono = Iconos.Aviso, accion = "Volver", onAccion = { nav.atras() })
        else Box(Modifier.fillMaxSize().background(Tf.c.hundido), contentAlignment = Alignment.Center) { Cargando(texto = "Preparando la hoja") }
    }
}

/**
 * Editar una hoja ya escrita. Tiene dos modos sobre el mismo documento: el teclado, para escribir como en cualquier
 * editor de texto, y el de acomodar, para mover o cambiar renglones, palabras y letras. Todo se guarda solo.
 */
@Composable
internal fun PantallaEditor(id: Long, extra: String) {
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
    val teclado = extra == AlAbrir.TECLADO || extra == AlAbrir.NUEVO
    LaunchedEffect(s) { alcance.launch { s.abrir(extra.toIntOrNull() ?: 0, teclado) } }
    DisposableEffect(s) { onDispose { s.cerrar() } }
    Editor(s, teclado, extra == AlAbrir.NUEVO)
}

/** Lo que se está escribiendo en un cuadro de texto: corregir algo o agregar algo nuevo. */
private sealed interface Escribe {
    data class Reemplazo(val texto: String) : Escribe
    data class Libre(val x: Float, val y: Float) : Escribe
    data class EnRenglon(val r: Int, val pos: Int) : Escribe
}

@Composable
private fun Editor(s: SesionEditor, directo: Boolean, recien: Boolean) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val quieto = LocalSinAnimacion.current
    var preciso by rememberSaveable { mutableStateOf(false) }
    var insertando by rememberSaveable { mutableStateOf(false) }
    var escribe by remember { mutableStateOf<Escribe?>(null) }
    var descartar by rememberSaveable { mutableStateOf(false) }
    var sinEspacio by remember { mutableStateOf(false) }
    var saliendo by remember { mutableStateOf(false) }
    val e = s.estado
    val tecleando = s.escritura != null

    /** Termina de guardar y sale. Fuera de la pantalla: si el sistema la cierra mientras guarda, termina de guardar. */
    fun salir(alDocumento: Boolean = false) {
        if (saliendo) return
        saliendo = true
        n.alcance.launch {
            // una hoja nueva en la que no se escribió nada no deja rastro
            if (recien && s.sinNada) { nav.atras(); runCatching { n.trabajos.eliminar(s.trabajo.id) }; return@launch }
            runCatching { s.guardar() }
                .onSuccess { if (recien && alDocumento) nav.reemplazar(Pantalla.Documento, s.trabajo.id.toString()) else nav.atras() }
                .onFailure { saliendo = false; sinEspacio = true }
        }
    }
    fun atras() = when { insertando -> insertando = false; tecleando && !directo -> s.cerrarTeclado(); else -> salir() }
    BackHandler { atras() }
    // cerrar la app de golpe no debe costar el trabajo hecho
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (s.guardado != Guardado.Listo) n.alcance.launch { runCatching { s.guardar() } } }

    BoxWithConstraints(Modifier.fillMaxSize().tecladoFisico(s, tecleando)) {
        // un teléfono acostado: la barra de arriba se quita para que quepa la hoja
        val bajo = maxHeight < 460.dp && tecleando
        Column(Modifier.fillMaxSize()) {
            if (!bajo) Barra(
                if (tecleando) "Escribir" else if (preciso) "Editor avanzado" else "Editar", { salir() },
                debajo = { if (e != null) EstadoGuardado(s.guardado, s.viendo, s.paginas, "página") }
            ) {
                BotonIcono(Iconos.Deshacer, "Deshacer", { s.deshacer() }, habilitado = s.deshacer)
                BotonIcono(Iconos.Rehacer, "Rehacer", { s.rehacer() }, habilitado = s.rehacer)
                Menu(
                    listOfNotNull(
                        if (tecleando) OpcionMenu("Acomodar con el dedo", Iconos.Mover) { s.cerrarTeclado() } else OpcionMenu("Escribir con el teclado", Iconos.Teclado) { insertando = false; s.abrirTeclado() },
                        if (!tecleando) OpcionMenu(if (preciso) "Volver al editor normal" else "Editor avanzado", Iconos.Precision) { preciso = !preciso; insertando = false } else null,
                        OpcionMenu("Agregar una hoja al final", Iconos.PaginaNueva) { s.agregarHoja() },
                        if (!tecleando) OpcionMenu("Regresar renglones a su lugar", Iconos.Reiniciar) { if (s.estado?.movidos == true) s.restablecer() else avisar("Ningún renglón de esta hoja se ha movido") } else null,
                        OpcionMenu("Descartar los cambios", Iconos.Deshacer, peligro = true) { if (s.cambios) descartar = true else avisar("Todavía no hay cambios") }
                    )
                )
                BotonTexto("Listo", { salir(true) }, habilitado = e != null && !saliendo, modifier = Modifier.testTag("guardar"))
            }
            if (s.falla != null) { Vacio("No se pudo abrir", s.falla.orEmpty(), icono = Iconos.Aviso, accion = "Volver", onAccion = { nav.atras() }); return@Column }
            AnimatedContent(
                tecleando, Modifier.weight(1f).fillMaxWidth(), label = "modo",
                transitionSpec = { fadeIn(tween(if (quieto) 0 else 120)) togetherWith fadeOut(tween(if (quieto) 0 else 90)) }
            ) { conTeclado ->
                if (conTeclado) Column(Modifier.fillMaxSize()) {
                    HojaConTeclado(s, Modifier.weight(1f).fillMaxWidth())
                    Subiendo(quieto) {
                        Column {
                            if (bajo) Row(Modifier.fillMaxWidth().background(Tf.c.superficie).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                BotonIcono(Iconos.Atras, "Volver", { salir() })
                                Box(Modifier.weight(1f)) { EstadoGuardado(s.guardado, s.viendo, s.paginas, "página") }
                                BotonIcono(Iconos.Deshacer, "Deshacer", { s.deshacer() }, habilitado = s.deshacer)
                                BotonIcono(Iconos.Rehacer, "Rehacer", { s.rehacer() }, habilitado = s.rehacer)
                            }
                            PanelTeclado(s, bajo) { s.cerrarTeclado() }
                        }
                    }
                } else Acomodar(s, preciso, insertando, { insertando = it }) { escribe = it }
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
    if (descartar) DialogoConfirmar(
        "¿Descartar los cambios?", if (recien) "Se borra todo lo que escribiste en esta hoja." else "El documento queda como estaba cuando lo abriste. Esto no se puede deshacer.", "Descartar",
        { descartar = false; n.alcance.launch { runCatching { s.descartar() }.onSuccess { avisar("Quedó como estaba") }.onFailure { avisar(mensajeDe(it, "No se pudieron descartar los cambios.")) } } }, { descartar = false }
    )
    if (sinEspacio) DialogoConfirmar(
        "No se pudo guardar", "Lo más probable es que falte espacio en el teléfono. Libera un poco y vuelve a intentarlo: mientras no salgas, lo que escribiste sigue aquí.", "Intentar otra vez",
        { sinEspacio = false; salir() }, { sinEspacio = false }
    )
}

/** El panel de abajo entra subiendo la primera vez que aparece. */
@Composable
private fun Subiendo(quieto: Boolean, content: @Composable () -> Unit) {
    val ver = remember { MutableTransitionState(quieto).apply { targetState = true } }
    AnimatedVisibility(ver, enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 520f)) { it } + expandVertically(spring(dampingRatio = 0.9f, stiffness = 520f), expandFrom = Alignment.Top)) { content() }
}

/** Mover o cambiar lo ya escrito: renglones, palabras y letras. */
@Composable
private fun Acomodar(s: SesionEditor, preciso: Boolean, insertando: Boolean, onInsertando: (Boolean) -> Unit, onEscribe: (Escribe) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val alLado = maxWidth > maxHeight && maxWidth >= 560.dp
        val anchoPanel = minOf(340.dp, maxWidth * 0.48f)
        // los controles nunca le quitan toda la pantalla a la hoja: si no caben, se deslizan
        val tope = maxOf(maxHeight - 200.dp, maxHeight * 0.5f)
        val hoja: @Composable (Modifier) -> Unit = { m ->
            HojaEditable(s, insertando, m, onTocarVacio = { x, y ->
                onInsertando(false)
                val h = s.estado?.hueco(x, y)
                onEscribe(if (h != null) Escribe.EnRenglon(h.first, h.second) else Escribe.Libre(x, y))
            }, onEditar = { s.sel?.let { q -> onEscribe(Escribe.Reemplazo(s.estado?.texto(q).orEmpty())) } })
        }
        val panel: @Composable ColumnScope.() -> Unit = {
            if (insertando) AvisoInsertar { onInsertando(false) }
            else if (preciso) PanelPreciso(s) { s.sel?.let { q -> onEscribe(Escribe.Reemplazo(s.estado?.texto(q).orEmpty())) } }
            else PanelNormal(s, onInsertar = { onInsertando(true) }, onEscribir = onEscribe)
        }
        if (alLado) Row(Modifier.fillMaxSize()) {
            hoja(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(anchoPanel).fillMaxHeight().background(Tf.c.superficie).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical = 8.dp), content = panel)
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

/** La hoja mientras se escribe con el teclado. */
@Composable
private fun HojaConTeclado(s: SesionEditor, modifier: Modifier) {
    val azul = Tf.c.azul.toArgb()
    val quieto = LocalSinAnimacion.current
    val im = s.imagen
    val e = s.escritura
    val aqui = e != null && s.viendo == e.pagina
    // mientras el dedo lleva el cursor la hoja no debe seguirlo: ya lo está viendo
    var conDedo by remember { mutableStateOf(false) }
    Box(modifier.background(Tf.c.hundido)) {
        AndroidView(
            factory = { ctx -> LienzoTeclado(ctx).also { v -> v.contentDescription = "Hoja para escribir"; v.sinAnimacion = quieto; v.espera = 700; v.alQuedarQuieta = { r, ancho -> s.deCerca(v, r, ancho) }; v.seguirDesde(s.encuadre); s.hoja = v } },
            modifier = Modifier.fillMaxSize().testTag("hoja"),
            update = { v ->
                v.ponerHoja(im)
                v.color = azul
                v.guias = s.guias
                val tramos = e?.seleccion.orEmpty()
                val esta = tramos.filter { it.first == s.viendo }.map { it.second }
                v.poner(if (aqui) e!!.cursor else null, esta, tramos.firstOrNull()?.first == s.viendo, tramos.lastOrNull()?.first == s.viendo, conDedo)
                v.alTocar = { x, y -> conDedo = true; s.tocar(x, y, false) }
                v.alElegirPalabra = { x, y -> conDedo = true; s.teclear("palabra", s.viendo, x.toDouble(), y.toDouble()) }
                v.alLlevar = { x, y, extender -> conDedo = true; s.tocar(x, y, extender) }
                v.alTomar = { principio -> s.teclear("tomar", principio) }
            }
        )
        LaunchedEffect(s.ultimaTecla, e?.deshacer) { conDedo = false }
        // al abrir el teclado la hoja se acerca a donde se va a escribir
        LaunchedEffect(s.util != null, s.guias != null) {
            delay(if (quieto) 60 else 260)
            val u = s.util ?: return@LaunchedEffect
            // para ajustar los márgenes hay que ver la hoja a todo lo ancho
            if (s.guias != null) s.hoja?.verTodoElAncho() else s.hoja?.acercarALaEscritura(u[0], u[1], u[2])
        }
        if (s.paginas > 1) Row(
            Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(20.dp)).background(Tf.c.superficie.copy(alpha = 0.92f)), verticalAlignment = Alignment.CenterVertically
        ) { Paginador(s) }
        if (s.pegando) Row(
            Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(RoundedCornerShape(19.dp)).background(Tf.c.texto.copy(alpha = 0.86f)).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically
        ) { Text("Escribiendo el texto…", style = Tf.t.etiqueta, color = Tf.c.superficie) }
    }
    DisposableEffect(s) { onDispose { s.encuadre = s.hoja?.comoSeVe(); s.hoja = null } }
}

@Composable
private fun HojaEditable(s: SesionEditor, insertando: Boolean, modifier: Modifier, onTocarVacio: (Float, Float) -> Unit, onEditar: () -> Unit) {
    val e = s.estado
    val im = s.imagen
    val azul = Color(0xFF2F63AE).toArgb()
    Box(modifier.background(Tf.c.hundido)) {
        AndroidView(
            factory = { ctx -> LienzoEditor(ctx).also { v -> v.contentDescription = "Hoja editable"; v.colorMarco = azul; v.alQuedarQuieta = { r, ancho -> s.deCerca(v, r, ancho) }; v.seguirDesde(s.encuadre); s.vista = v } },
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
        else if (e.renglones.isEmpty() && !insertando) Text("Esta hoja está vacía. Toca «Escribir» para empezar", style = Tf.t.nota, color = Color(0xFF6B7280), modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp))
    }
    DisposableEffect(s) { onDispose { s.encuadre = s.vista?.comoSeVe(); s.vista = null } }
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
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            // en el panel de al lado, o en un teléfono angosto, uno debajo del otro: así se leen completos
            if (maxWidth < 324.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BotonLapiz("Escribir", { s.abrirTeclado() }, Modifier.fillMaxWidth().testTag("abrir_teclado"), Iconos.Teclado)
                BotonLinea("Agregar texto", onInsertar, Modifier.fillMaxWidth(), Iconos.Insertar)
                if (e.paginas > 1) Paginador(s)
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BotonLapiz("Escribir", { s.abrirTeclado() }, Modifier.weight(1f).testTag("abrir_teclado"), Iconos.Teclado)
                BotonLinea("Agregar texto", onInsertar, Modifier.weight(1f), Iconos.Insertar)
                if (e.paginas > 1) Paginador(s)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("«${e.texto(sel)}»", style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        BotonIcono(Iconos.Reescribir, "Regenerar lo seleccionado", { s.regenerar() })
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
private fun FilaTamano(s: SesionEditor, pasos: List<Pair<Float, String>>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pasos.forEach { (k, nombre) -> BotonLinea(nombre, { s.escalar(k) }, Modifier.weight(1f)) }
    }
}

@Composable
private fun Paginador(s: SesionEditor) {
    val p = s.viendo
    Row(verticalAlignment = Alignment.CenterVertically) {
        BotonIcono(Iconos.Atras, "Página anterior", { s.irA(p - 1) }, habilitado = p > 0)
        Text("${p + 1}/${s.paginas}", style = Tf.t.etiqueta, color = Tf.c.texto)
        BotonIcono(Iconos.Adelante, "Página siguiente", { s.irA(p + 1) }, habilitado = p < s.paginas - 1)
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
        modifier = Modifier.entrada(), onDismissRequest = onCerrar, containerColor = Tf.c.superficie, shape = RoundedCornerShape(18.dp),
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
