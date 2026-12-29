@file:OptIn(ExperimentalFoundationApi::class)

package com.typeflow.app.pantallas

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Arbol
import com.typeflow.app.datos.Caida
import com.typeflow.app.datos.Carpeta
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Orden
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.datos.plano
import com.typeflow.app.ui.Avisador
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.DibujoCarpeta
import com.typeflow.app.ui.DibujoLibreta
import com.typeflow.app.ui.ElegirTinte
import com.typeflow.app.ui.Etiqueta
import com.typeflow.app.ui.Ficha
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.MarcoHoja
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.Navegador
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Tintes
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.mismaHoja
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val FAVORITOS = "favoritos"
private const val RECIENTES = "recientes"
private const val LIBRETAS = "libretas"

/** Lo que se lleva en el dedo y dónde caería si se soltara ahora. */
private class Arrastre {
    var cosas by mutableStateOf<List<Cosa>>(emptyList())
    /** En coordenadas de la ventana. */
    var dedo by mutableStateOf(Offset.Zero)
    var moviendo by mutableStateOf(false)
    var caida by mutableStateOf<Caida>(Caida.Nada)
    /** Carpeta sobre la que está; -1 si ninguna. */
    val sobre get() = (caida as? Caida.Dentro)?.carpeta ?: -1L
    var inicio = Offset.Zero
    /** Píxeles por cuadro que corre la lista cuando el dedo está cerca de una orilla. */
    var corre by mutableFloatStateOf(0f)

    /** Dónde está en la ventana cada cosa que se ve y cada destino fijo (el camino de arriba, el árbol de carpetas). */
    val piezas = HashMap<String, Pair<Rect, Cosa>>()
    val destinos = HashMap<String, Pair<Rect, Long>>()

    val activo get() = cosas.isNotEmpty()
    fun lleva(c: Cosa) = moviendo && cosas.any { it.clave == c.clave }
    fun soltar() { cosas = emptyList(); moviendo = false; caida = Caida.Nada; corre = 0f }
}

/** Todo lo guardado: carpetas, libretas, notas y documentos, que se acomodan arrastrándolos. */
@Composable
internal fun PantallaBiblioteca() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val vibrar = LocalHapticFeedback.current
    val hojas by n.trabajos.todos.collectAsState(null)
    val dirs by n.biblioteca.carpetas.collectAsState(null)
    var lugar by rememberSaveable { mutableLongStateOf(0L) }
    var filtro by rememberSaveable { mutableStateOf("") }
    var buscando by rememberSaveable { mutableStateOf(false) }
    var busca by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var orden by remember { mutableStateOf(n.ajustes.ordenBiblioteca) }
    var enLista by remember { mutableStateOf(n.ajustes.enLista) }
    var elegidas by remember { mutableStateOf(emptySet<String>()) }
    var nuevo by rememberSaveable { mutableStateOf(false) }
    val dialogo = remember { DialogosDeCosas() }
    val llevar = remember { Arrastre() }
    val rejilla = rememberLazyGridState()
    val densidad = LocalDensity.current

    val trabajos = hojas ?: emptyList()
    val carpetas = dirs ?: emptyList()
    val q = busca.text.trim()
    val general = q.isNotEmpty() || filtro.isNotEmpty()         // se buscan cosas en toda la biblioteca, no en una carpeta
    val audios by n.audios.todos.collectAsState(emptyList())
    val sonidos = remember(audios, q, filtro) { if (q.isEmpty() || filtro.isNotEmpty()) emptyList() else q.plano().let { f -> audios.filter { f in it.nombre.plano() || f in it.texto.plano() } } }
    val visibles: List<Cosa> = remember(trabajos, carpetas, lugar, filtro, q, orden) {
        val cs = carpetas.map { Cosa.DeCarpeta(it) }
        val ts = trabajos.map { Cosa.DeTrabajo(it) }
        val f = q.plano()
        when {
            q.isNotEmpty() -> Arbol.ordenar(cs.filter { filtro.isEmpty() && f in it.nombre.plano() } + ts.filter { cumple(it.t, filtro) && (f in it.nombre.plano() || f in it.t.texto.plano()) }, if (orden == Orden.Mio) Orden.Modificado else orden)
            filtro == RECIENTES -> ts.sortedByDescending { maxOf(it.t.abierto, it.modificado) }.take(30)
            filtro == FAVORITOS -> Arbol.ordenar((cs + ts).filter { it.favorito }, if (orden == Orden.Mio) Orden.Modificado else orden)
            filtro.isNotEmpty() -> Arbol.ordenar(ts.filter { cumple(it.t, filtro) }, if (orden == Orden.Mio) Orden.Modificado else orden)
            else -> Arbol.ordenar((cs + ts).filter { it.lugar == lugar }, orden)
        }
    }
    val ruta = remember(carpetas, lugar) { Arbol.ruta(carpetas, lugar) }
    LaunchedEffect(dirs) { if (dirs != null && lugar != 0L && carpetas.none { it.id == lugar }) lugar = 0L }
    LaunchedEffect(visibles) { val hay = visibles.map { it.clave }.toSet(); if (!hay.containsAll(elegidas)) elegidas = elegidas intersect hay }

    fun subir() { lugar = ruta.dropLast(1).lastOrNull()?.id ?: 0L }
    fun abrir(c: Cosa) = when (c) {
        is Cosa.DeCarpeta -> { lugar = c.id; filtro = ""; buscando = false; busca = TextFieldValue("") }
        is Cosa.DeTrabajo -> nav.abrir(c.t)
    }
    fun elegir(c: Cosa) { elegidas = if (c.clave in elegidas) elegidas - c.clave else elegidas + c.clave }

    BackHandler(lugar != 0L && !general) { subir() }
    BackHandler(general || buscando) { filtro = ""; buscando = false; busca = TextFieldValue("") }
    BackHandler(elegidas.isNotEmpty()) { elegidas = emptySet() }

    // ------------------------------------------------------------ arrastrar
    fun apuntar() {
        val p = llevar.dedo
        val fijo = llevar.destinos.values.firstOrNull { it.first.contains(p) }
        val nueva = if (fijo != null) { if (Caida.cabe(llevar.cosas, fijo.second, carpetas)) Caida.Dentro(fijo.second) else Caida.Nada }
        else llevar.piezas.values.firstOrNull { it.first.contains(p) }?.let { (r, c) -> Caida.sobre(llevar.cosas, c, if (enLista) (p.y - r.top) / r.height else (p.x - r.left) / r.width, carpetas, general) } ?: Caida.Nada
        if (nueva != llevar.caida && nueva is Caida.Dentro) vibrar.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        llevar.caida = nueva
        val orilla = with(densidad) { 74.dp.toPx() }
        val alto = rejilla.layoutInfo.viewportSize.height
        val y = p.y - arribaDeLaRejilla(llevar)
        llevar.corre = if (alto <= 0 || fijo != null) 0f else (if (y < orilla) y - orilla else if (y > alto - orilla) y - (alto - orilla) else 0f).coerceIn(-orilla, orilla) * 0.16f
    }
    fun soltar() {
        val cosas = llevar.cosas
        val caida = llevar.caida
        val movio = llevar.moviendo
        llevar.soltar()
        if (!movio) { cosas.firstOrNull()?.let { if (elegidas.isEmpty()) elegidas = setOf(it.clave) }; return }
        when (caida) {
            is Caida.Dentro -> n.alcance.launch {
                val k = n.biblioteca.mover(cosas, caida.carpeta)
                elegidas = emptySet()
                if (k > 0) avisar.con(
                    (if (k == 1) "Movido a " else "$k cosas movidas a ") + (carpetas.firstOrNull { it.id == caida.carpeta }?.let { "«${it.nombre}»" } ?: "la biblioteca"), Iconos.Carpeta, "Deshacer"
                ) { n.alcance.launch { n.biblioteca.regresar(cosas) } }
            }
            is Caida.Junto -> Caida.acomodar(visibles, cosas, caida)?.let { nuevoOrden ->
                val antes = orden
                val como = visibles
                n.alcance.launch {
                    n.biblioteca.acomodar(nuevoOrden)
                    orden = Orden.Mio; n.ajustes.ordenBiblioteca = Orden.Mio
                    elegidas = emptySet()
                    if (antes != Orden.Mio) avisar.con("Ahora se ve en tu orden", null, "Deshacer") { orden = antes; n.ajustes.ordenBiblioteca = antes; n.alcance.launch { n.biblioteca.regresar(como) } }
                }
            }
            Caida.Nada -> Unit
        }
    }
    val alApuntar by rememberUpdatedState { apuntar() }
    val alSoltar by rememberUpdatedState { soltar() }          // con ::soltar no se actualizaría: dos referencias a la misma función son iguales aunque hayan visto cosas distintas
    // cerca de la orilla, la lista corre sola para llegar a lo que no se ve
    LaunchedEffect(llevar.corre != 0f) {
        while (llevar.corre != 0f && rejilla.scrollBy(llevar.corre) != 0f) { withFrameNanos { }; alApuntar() }
    }

    var origen by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { origen = it.positionInWindow() }.pointerInput(Unit) {
            // el gesto empieza en la pieza (una pulsación larga) y desde ahí lo sigue la pantalla entera
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull() ?: continue
                    llevar.dedo = c.position + origen
                    if (!llevar.activo) { llevar.inicio = llevar.dedo; continue }
                    if (e.changes.none { it.pressed }) { e.changes.forEach { it.consume() }; alSoltar(); continue }
                    if (!llevar.moviendo && (llevar.dedo - llevar.inicio).getDistance() > viewConfiguration.touchSlop * 1.4f) llevar.moviendo = true
                    if (llevar.moviendo) alApuntar()
                    e.changes.forEach { it.consume() }
                }
            }
        }
    ) {
        val ancha = maxWidth >= 860.dp
        Row(Modifier.fillMaxSize()) {
            if (ancha) {
                Lateral(carpetas, trabajos, lugar, filtro, llevar, onLugar = { lugar = it; filtro = ""; buscando = false; busca = TextFieldValue("") }, onFiltro = { filtro = it }, onPapelera = { nav.ir(Pantalla.Papelera) })
                Box(Modifier.width(1.dp).fillMaxHeight().background(Tf.c.linea))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(elegidas.isNotEmpty(), transitionSpec = { fadeIn(tween(130)) togetherWith fadeOut(tween(90)) }, label = "barra") { eligiendo ->
                    if (eligiendo) BarraDeEleccion(visibles.filter { it.clave in elegidas }, { elegidas = emptySet() }, { elegidas = visibles.map { it.clave }.toSet() }, dialogo, n, alcance, avisar)
                    else Barra(
                        when { filtro == FAVORITOS -> "Favoritos"; filtro == RECIENTES -> "Recientes"; lugar != 0L && !general -> ruta.lastOrNull()?.nombre ?: "Biblioteca"; else -> "Biblioteca" },
                        if (lugar != 0L && !general) ({ subir() }) else null
                    ) {
                        BotonIcono(Iconos.Buscar, "Buscar", { buscando = !buscando; if (!buscando) busca = TextFieldValue("") }, activo = buscando)
                        BotonIcono(if (enLista) Iconos.Cuadricula else Iconos.Lista, if (enLista) "Ver en cuadrícula" else "Ver en lista", { enLista = !enLista; n.ajustes.enLista = enLista })
                        Menu(
                            Orden.entries.map { o -> OpcionMenu(o.nombre, if (o == orden) Iconos.Listo else Iconos.Vacio) { orden = o; n.ajustes.ordenBiblioteca = o } } +
                                OpcionMenu("Papelera", Iconos.Eliminar) { nav.ir(Pantalla.Papelera) }, descripcion = "Ordenar y más"
                        )
                    }
                }
                AnimatedVisibility(buscando) { CampoBuscar(busca) { busca = it } }
                AnimatedVisibility(lugar != 0L && !general) { Migas(ruta, llevar) { lugar = it } }
                if (hojas != null && dirs != null && (trabajos.isNotEmpty() || carpetas.isNotEmpty())) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    buildList {
                        add("" to "Todo")
                        if (!ancha) { add(RECIENTES to "Recientes"); add(FAVORITOS to "Favoritos") }
                        add(Tipo.NOTA to "Notas"); add(LIBRETAS to "Libretas"); add(Tipo.TEXTO to "Textos"); add(Tipo.CALCULO to "Matemáticas")
                    }.forEach { (id, nombre) -> Ficha(nombre, filtro == id, { filtro = id }) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        hojas == null || dirs == null -> Unit
                        trabajos.isEmpty() && carpetas.isEmpty() -> Vacio(
                            "Aquí se guarda lo que escribas", "Cada nota, texto y cálculo queda con su letra, su lápiz y su hoja. Puedes ordenarlos en carpetas y libretas.",
                            icono = Iconos.Trabajos
                        )
                        visibles.isEmpty() && sonidos.isEmpty() -> Vacio(
                            when { q.isNotEmpty() -> "Nada con «$q»"; filtro == FAVORITOS -> "Sin favoritos todavía"; filtro.isNotEmpty() -> "Todavía no hay de este tipo"; else -> "Carpeta vacía" },
                            when { q.isNotEmpty() -> "Se busca en los títulos, en lo que está escrito y en lo que se dijo en tus grabaciones."; filtro == FAVORITOS -> "Marca con una estrella lo que abres seguido."; filtro.isNotEmpty() -> "Aparecerán aquí cuando los crees."; else -> "Crea algo aquí o arrastra hasta ella lo que quieras guardar." },
                            icono = if (q.isNotEmpty()) Iconos.Buscar else Iconos.Carpeta
                        )
                        else -> Column(Modifier.fillMaxSize()) {
                            if (sonidos.isNotEmpty()) {
                                com.typeflow.app.ui.Subtitulo("Grabaciones", Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                                androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(horizontal = 16.dp).heightIn(max = if (visibles.isEmpty()) 2000.dp else 232.dp)) {
                                    items(sonidos.size, key = { sonidos[it].id }) { i -> FilaDeAudio(sonidos[i], { nav.ir(Pantalla.Audio, sonidos[i].id.toString()) }, buscado = q); Raya() }
                                }
                                if (visibles.isNotEmpty()) com.typeflow.app.ui.Subtitulo("Notas y documentos", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp))
                            }
                            if (visibles.isNotEmpty()) Box(Modifier.weight(1f)) {
                                Contenido(visibles, enLista, rejilla, llevar, elegidas, carpetas, trabajos, general, n, onAbrir = { if (elegidas.isEmpty()) abrir(it) else elegir(it) }, onLevantar = { c ->
                                    vibrar.performHapticFeedback(HapticFeedbackType.LongPress)
                                    llevar.inicio = llevar.dedo
                                    llevar.cosas = if (c.clave in elegidas) visibles.filter { it.clave in elegidas } else listOf(c)
                                }, opciones = { c -> opcionesDe(c, dialogo, n, n.alcance, avisar) })
                            }
                        }
                    }
                }
                Pie { BotonLapiz("Nuevo", { nuevo = true }, Modifier.weight(1f).testTag("nuevo"), Iconos.Crear) }
            }
        }
        // lo que va en el dedo
        if (llevar.moviendo) llevar.cosas.firstOrNull()?.let { c ->
            val k by animateFloatAsState(if (llevar.sobre >= 0) 0.62f else 0.86f, spring(stiffness = 500f), label = "levantado")
            Box(
                Modifier.offset { IntOffset((llevar.dedo.x - origen.x - 62.dp.toPx()).roundToInt(), (llevar.dedo.y - origen.y - 104.dp.toPx()).roundToInt()) }.width(124.dp)
                    .graphicsLayer { scaleX = k; scaleY = k; rotationZ = -3f; alpha = 0.93f }
            ) {
                Box(if (c is Cosa.DeCarpeta) Modifier else Modifier.shadow(12.dp, com.typeflow.app.ui.Hoja)) { Dibujado(c, n, Modifier.fillMaxWidth().aspectRatio(0.9f), 0) }
                if (llevar.cosas.size > 1) Etiqueta("${llevar.cosas.size}", Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp), Color.White, Tf.c.azul)
            }
        }
    }
    if (nuevo) PanelNuevo({ nuevo = false }, if (general) 0L else lugar, onCarpeta = { dialogo.nuevaCarpetaEn = if (general) 0L else lugar }, onLibreta = { dialogo.nuevaLibretaEn = if (general) 0L else lugar })
    Dialogos(dialogo, carpetas) { elegidas = emptySet() }
}

private fun arribaDeLaRejilla(a: Arrastre) = a.destinos[REJILLA]?.first?.top ?: a.piezas.values.minOfOrNull { it.first.top } ?: 0f
private const val REJILLA = "rejilla"

private fun cumple(t: Trabajo, filtro: String) = when (filtro) {
    "", RECIENTES, FAVORITOS -> true
    LIBRETAS -> t.esLibreta
    Tipo.NOTA -> t.tipo == Tipo.NOTA && !t.esLibreta
    else -> t.tipo == filtro
}

internal fun Navegador.abrir(t: Trabajo) = ir(if (t.tipo == Tipo.NOTA) Pantalla.Nota else Pantalla.Documento, t.id.toString())

@Composable
private fun CampoBuscar(valor: TextFieldValue, onCambio: (TextFieldValue) -> Unit) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (valor.text.isEmpty()) runCatching { foco.requestFocus() } }
    Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Iconos.Buscar, null, Modifier.size(20.dp), tint = Tf.c.suave)
        Campo(valor, onCambio, "Buscar por nombre o contenido", Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 13.dp).focusRequester(foco).testTag("buscar"), unaLinea = true)
        if (valor.text.isNotEmpty()) Icon(Iconos.Cerrar, "Borrar la búsqueda", Modifier.clip(CircleShape).clickable { onCambio(TextFieldValue("")) }.padding(6.dp).size(18.dp), tint = Tf.c.suave)
    }
}

/** El camino hasta la carpeta abierta. Cada paso se puede tocar, y también recibe lo que se suelte encima. */
@Composable
private fun Migas(ruta: List<Carpeta>, llevar: Arrastre, onIr: (Long) -> Unit) {
    val estado = rememberScrollState()
    LaunchedEffect(ruta.size) { estado.animateScrollTo(estado.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(estado).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        val pasos = listOf(0L to "Biblioteca") + ruta.map { it.id to it.nombre }
        pasos.forEachIndexed { i, (id, nombre) ->
            val ultima = i == pasos.lastIndex
            val fondo by animateColorAsState(if (llevar.sobre == id && !ultima) Tf.c.azulTinte else Color.Transparent, label = "miga")
            if (i > 0) Icon(Iconos.Adelante, null, Modifier.size(13.dp), tint = Tf.c.tenue)
            Text(
                nombre, style = Tf.t.etiqueta, color = if (ultima) Tf.c.texto else Tf.c.azul, maxLines = 1,
                modifier = Modifier.then(if (ultima) Modifier else Modifier.destino(llevar, "miga$id", id)).clip(RoundedCornerShape(8.dp)).background(fondo).clickable(enabled = !ultima) { onIr(id) }.padding(horizontal = 7.dp, vertical = 9.dp)
            )
        }
    }
}

/** Marca un lugar fijo de la pantalla donde se puede soltar algo para llevarlo a la carpeta [id]. */
@Composable
private fun Modifier.destino(llevar: Arrastre, clave: String, id: Long): Modifier {
    DisposableEffect(clave) { onDispose { llevar.destinos.remove(clave) } }
    return onGloballyPositioned { llevar.destinos[clave] = it.boundsInWindow() to id }
}

// ---------------------------------------------------------------- lateral de tableta
@Composable
private fun Lateral(carpetas: List<Carpeta>, trabajos: List<Trabajo>, lugar: Long, filtro: String, llevar: Arrastre, onLugar: (Long) -> Unit, onFiltro: (String) -> Unit, onPapelera: () -> Unit) {
    Column(Modifier.width(250.dp).fillMaxHeight().background(Tf.c.superficie).verticalScroll(rememberScrollState()).padding(top = 58.dp, bottom = 20.dp)) {
        Rama("Biblioteca", Iconos.Trabajos, 0, lugar == 0L && filtro.isEmpty(), llevar.sobre == 0L, Modifier.destino(llevar, "arbol0", 0L), dato = trabajos.size.toString()) { onLugar(0L) }
        Rama("Recientes", Iconos.Reciente, 0, filtro == RECIENTES, false) { onFiltro(RECIENTES) }
        Rama("Favoritos", Iconos.Estrella, 0, filtro == FAVORITOS, false) { onFiltro(FAVORITOS) }
        Rama("Papelera", Iconos.Eliminar, 0, false, false) { onPapelera() }
        if (carpetas.isNotEmpty()) Subtitulo("Carpetas", Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp))
        ArbolDeCarpetas(carpetas) { c, nivel, abierta, onAbrir ->
            Rama(
                c.nombre, Iconos.Carpeta, nivel, lugar == c.id && filtro.isEmpty(), llevar.sobre == c.id, Modifier.destino(llevar, "arbol${c.id}", c.id), tinte = Tintes.de(c.color),
                abierta = abierta, onAbrir = onAbrir
            ) { onLugar(c.id) }
        }
    }
}

/** Recorre las carpetas como un árbol que se despliega. */
@Composable
internal fun ArbolDeCarpetas(carpetas: List<Carpeta>, todoAbierto: Boolean = false, rama: @Composable (Carpeta, Int, Boolean?, () -> Unit) -> Unit) {
    var abiertas by rememberSaveable { mutableStateOf(listOf<Long>()) }
    Column { Nivel(carpetas, 0L, 0, if (todoAbierto) null else abiertas, { c -> abiertas = if (c in abiertas) abiertas - c else abiertas + c }, rama) }
}

/** Una altura del árbol y lo que cuelga de ella. [abiertas] nulo: todo desplegado. */
@Composable
private fun Nivel(carpetas: List<Carpeta>, padre: Long, hondo: Int, abiertas: List<Long>?, alternar: (Long) -> Unit, rama: @Composable (Carpeta, Int, Boolean?, () -> Unit) -> Unit) {
    Arbol.ordenar(carpetas.filter { it.padre == padre }.map { Cosa.DeCarpeta(it) }, Orden.Nombre).forEach { x ->
        val c = x.c
        val tiene = carpetas.any { it.padre == c.id }
        val si = abiertas == null || c.id in abiertas
        rama(c, hondo, if (tiene && abiertas != null) si else null) { alternar(c.id) }
        if (tiene) AnimatedVisibility(si, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Column { Nivel(carpetas, c.id, hondo + 1, abiertas, alternar, rama) } }
    }
}

@Composable
internal fun Rama(
    nombre: String, icono: androidx.compose.ui.graphics.vector.ImageVector, nivel: Int, aqui: Boolean, encima: Boolean, modifier: Modifier = Modifier, tinte: Color = Tf.c.suave,
    dato: String? = null, abierta: Boolean? = null, onAbrir: () -> Unit = {}, habilitada: Boolean = true, onClick: () -> Unit
) {
    val c = Tf.c
    val fondo by animateColorAsState(if (encima) c.lapizTinte else if (aqui) c.azulTinte else Color.Transparent, tween(120), label = "rama")
    Row(
        modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(fondo).clickable(enabled = habilitada, onClick = onClick).heightIn(min = 44.dp).padding(start = (10 + nivel * 16).dp, end = 4.dp).graphicsLayer { alpha = if (habilitada) 1f else 0.4f },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icono, null, Modifier.size(21.dp), tint = if (aqui) c.azul else tinte)
        Text(nombre, style = Tf.t.fuerte, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 9.dp))
        if (dato != null) Text(dato, style = Tf.t.pie, color = c.suave, modifier = Modifier.padding(end = 8.dp))
        if (abierta != null) {
            val giro by animateFloatAsState(if (abierta) 90f else 0f, label = "giro")
            Icon(Iconos.Adelante, if (abierta) "Cerrar $nombre" else "Abrir $nombre", Modifier.clip(CircleShape).clickable(onClick = onAbrir).padding(9.dp).size(16.dp).graphicsLayer { rotationZ = giro }, tint = c.suave)
        }
    }
}

// ---------------------------------------------------------------- las piezas
@Composable
private fun Contenido(
    visibles: List<Cosa>, enLista: Boolean, rejilla: LazyGridState, llevar: Arrastre, elegidas: Set<String>, carpetas: List<Carpeta>, trabajos: List<Trabajo>, conRuta: Boolean, n: Nucleo,
    onAbrir: (Cosa) -> Unit, onLevantar: (Cosa) -> Unit, opciones: (Cosa) -> List<OpcionMenu>
) {
    val dentro = remember(carpetas, trabajos) { (carpetas.map { it.padre } + trabajos.map { it.lugar }).groupingBy { it }.eachCount() }
    DisposableEffect(Unit) { onDispose { llevar.destinos.remove(REJILLA) } }
    com.typeflow.app.ui.ConMargenes(Modifier.fillMaxSize().onGloballyPositioned { val r = it.boundsInWindow(); llevar.destinos[REJILLA] = Rect(r.left, r.top, r.left, r.top) to -1L }, arriba = 4.dp, abajo = 26.dp) { margenes ->
        LazyVerticalGrid(
            if (enLista) GridCells.Fixed(1) else GridCells.Adaptive(150.dp), Modifier.fillMaxSize().testTag("rejilla"), rejilla, contentPadding = margenes, userScrollEnabled = !llevar.moviendo,
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(if (enLista) 0.dp else 16.dp)
        ) {
            items(visibles, key = { it.clave }) { c ->
                DisposableEffect(c.clave) { onDispose { llevar.piezas.remove(c.clave) } }
                val elegida = c.clave in elegidas
                val levantada = llevar.lleva(c)
                val a by animateFloatAsState(if (levantada) 0.28f else 1f, label = "hueco")
                val k by animateFloatAsState(if (llevar.sobre == c.id && c is Cosa.DeCarpeta) 1.07f else if (llevar.activo && !llevar.moviendo && llevar.cosas.any { it.clave == c.clave }) 0.95f else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "atrae")
                val junto = (llevar.caida as? Caida.Junto)?.takeIf { it.clave == c.clave }
                Box(
                    Modifier.animateItem().onGloballyPositioned { llevar.piezas[c.clave] = it.boundsInWindow() to c }.graphicsLayer { alpha = a; scaleX = k; scaleY = k }
                        .testTag("cosa_${c.nombre}").semantics { selected = elegida }
                ) {
                    val toque = Modifier.combinedClickable(onLongClickLabel = "Mover o elegir", onLongClick = { onLevantar(c) }, onClick = { onAbrir(c) })
                    val donde = if (conRuta) Arbol.ruta(carpetas, c.lugar).joinToString(" › ") { it.nombre }.ifEmpty { null } else null
                    if (enLista) Renglon(c, n, toque, dentro[c.id] ?: 0, elegida, elegidas.isNotEmpty(), donde, opciones(c)) else Tarjeta(c, n, toque, dentro[c.id] ?: 0, elegida, elegidas.isNotEmpty(), donde, opciones(c))
                    if (junto != null) Marca(enLista, junto.despues)
                }
            }
        }
    }
}

/** Raya que enseña dónde va a quedar lo que se está moviendo. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.Marca(enLista: Boolean, despues: Boolean) {
    val color = Tf.c.azul
    // se dibuja sobre la pieza entera: en una lista que se desplaza no hay un alto al cual estirarse
    androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
        val g = 4.dp.toPx(); val r = androidx.compose.ui.geometry.CornerRadius(g / 2)
        if (enLista) drawRoundRect(color, Offset(0f, if (despues) size.height - g / 2 else -g / 2), androidx.compose.ui.geometry.Size(size.width, g), r)
        else drawRoundRect(color, Offset(if (despues) size.width + 8.dp.toPx() - g / 2 else -8.dp.toPx() - g / 2, 0f), androidx.compose.ui.geometry.Size(g, size.height), r)
    }
}

@Composable
private fun Tarjeta(c: Cosa, n: Nucleo, toque: Modifier, dentro: Int, elegida: Boolean, eligiendo: Boolean, donde: String?, opciones: List<OpcionMenu>) {
    Column(Modifier.clip(com.typeflow.app.ui.Hoja).then(toque)) {
        Box {
            Dibujado(c, n, Modifier.fillMaxWidth().aspectRatio(0.9f), dentro)
            if (c is Cosa.DeTrabajo && c.t.paginas > 1 && !c.t.esLibreta) Etiqueta("${c.t.paginas} pág.", Modifier.align(Alignment.BottomEnd).padding(7.dp), Tf.c.texto, Tf.c.superficie)
            if (c.favorito) Icon(Iconos.EstrellaLlena, "Favorito", Modifier.align(Alignment.TopEnd).padding(7.dp).size(17.dp), tint = Tf.c.lapiz)
            if (eligiendo) Palomita(elegida, Modifier.align(Alignment.TopStart).padding(7.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 9.dp)) {
                Text(c.nombre, style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (c is Cosa.DeCarpeta) cuantas(dentro) else cuando(c.modificado), style = Tf.t.pie, color = Tf.c.suave, modifier = Modifier.padding(top = 3.dp))
                if (donde != null) Text(donde, style = Tf.t.pie, color = Tf.c.tenue, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Menu(opciones, descripcion = "Opciones de ${c.nombre}")
        }
    }
}

@Composable
private fun Renglon(c: Cosa, n: Nucleo, toque: Modifier, dentro: Int, elegida: Boolean, eligiendo: Boolean, donde: String?, opciones: List<OpcionMenu>) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(toque).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (eligiendo) Palomita(elegida, Modifier.padding(end = 10.dp))
            Dibujado(c, n, Modifier.width(48.dp).height(56.dp), dentro)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(c.nombre, style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(if (c is Cosa.DeCarpeta) cuantas(dentro) else (c as Cosa.DeTrabajo).t.let { nombreDeTipo(it) }, if (c is Cosa.DeCarpeta) null else cuando(c.modificado), donde).joinToString(", "),
                    style = Tf.t.nota, color = Tf.c.suave, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (c.favorito) Icon(Iconos.EstrellaLlena, "Favorito", Modifier.padding(horizontal = 4.dp).size(17.dp), tint = Tf.c.lapiz)
            Menu(opciones, descripcion = "Opciones de ${c.nombre}")
        }
        Raya()
    }
}

private fun cuantas(n: Int) = when (n) { 0 -> "Vacía"; 1 -> "1 elemento"; else -> "$n elementos" }
internal fun nombreDeTipo(t: Trabajo) = when { t.esLibreta -> "Libreta"; t.tipo == Tipo.NOTA -> "Nota"; t.tipo == Tipo.CALCULO -> "Matemáticas"; else -> "Texto" }

@Composable
private fun Palomita(si: Boolean, modifier: Modifier = Modifier) {
    val k by animateFloatAsState(if (si) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "palomita")
    Box(modifier.size(24.dp).clip(CircleShape).background(if (si) Tf.c.azul else Tf.c.superficie.copy(alpha = 0.9f)).border(1.5.dp, if (si) Tf.c.azul else Tf.c.tenue, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Iconos.Listo, null, Modifier.size(16.dp).graphicsLayer { scaleX = k; scaleY = k }, tint = Color.White)
    }
}

/** Cuadrícula sencilla, sin carpetas ni arrastre: para listas de un solo tipo dentro de otras pantallas. */
@Composable
internal fun RejillaTrabajos(lista: List<Trabajo>, modifier: Modifier = Modifier) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val carpetas by n.biblioteca.carpetas.collectAsState(emptyList())
    val dialogo = remember { DialogosDeCosas() }
    com.typeflow.app.ui.ConMargenes(modifier.fillMaxWidth(), arriba = 0.dp, abajo = 28.dp) { margenes ->
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = margenes, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(lista, key = { it.id }) { t ->
                val c = Cosa.DeTrabajo(t)
                Box(Modifier.animateItem()) {
                    Tarjeta(c, n, Modifier.clickable { nav.abrir(t) }, 0, false, false, Arbol.ruta(carpetas, t.lugar).joinToString(" › ") { it.nombre }.ifEmpty { null }, opcionesDe(c, dialogo, n, n.alcance, avisar))
                }
            }
        }
    }
    Dialogos(dialogo, carpetas)
}

/** El aspecto de cada cosa: una carpeta de cartón, la portada de una libreta o la primera hoja. */
@Composable
internal fun Dibujado(c: Cosa, n: Nucleo, modifier: Modifier, dentro: Int) = when (c) {
    is Cosa.DeCarpeta -> DibujoCarpeta(Tintes.de(c.c.color), modifier, minOf(dentro, 3))
    is Cosa.DeTrabajo -> if (c.t.esLibreta) DibujoLibreta(Tintes.de(c.t.portada), c.t.titulo, modifier)
    else MarcoHoja(if (c.t.tipo == Tipo.NOTA) modifier else modifier.mismaHoja("hoja_${c.t.id}")) { ArchivoImagen(n.trabajos.miniatura(c.t), c.t.modificado, null, Modifier.fillMaxSize(), ContentScale.Crop) }
}

// ---------------------------------------------------------------- acciones
/** Qué ventana está abierta y sobre qué cosa. */
internal class DialogosDeCosas {
    var renombrar by mutableStateOf<Cosa?>(null)
    var eliminar by mutableStateOf<List<Cosa>>(emptyList())
    var mover by mutableStateOf<List<Cosa>>(emptyList())
    var color by mutableStateOf<Cosa?>(null)
    var nuevaCarpetaEn by mutableStateOf<Long?>(null)
    var nuevaLibretaEn by mutableStateOf<Long?>(null)
}

private fun opcionesDe(c: Cosa, d: DialogosDeCosas, n: Nucleo, alcance: CoroutineScope, avisar: Avisador): List<OpcionMenu> = buildList {
    add(OpcionMenu("Renombrar", Iconos.Renombrar) { d.renombrar = c })
    add(OpcionMenu("Mover a…", Iconos.Carpeta) { d.mover = listOf(c) })
    add(OpcionMenu(if (c.favorito) "Quitar de favoritos" else "Agregar a favoritos", if (c.favorito) Iconos.EstrellaLlena else Iconos.Estrella) { alcance.launch { n.biblioteca.favorito(c, !c.favorito) } })
    if (c is Cosa.DeCarpeta) add(OpcionMenu("Cambiar color", Iconos.Paleta) { d.color = c })
    if (c is Cosa.DeTrabajo && c.t.tipo == Tipo.NOTA) add(OpcionMenu(if (c.t.esLibreta) "Cambiar portada" else "Poner portada", Iconos.Paleta) { d.color = c })
    add(OpcionMenu("Duplicar", Iconos.Duplicar) {
        alcance.launch {
            when (c) { is Cosa.DeCarpeta -> n.biblioteca.duplicarCarpeta(c.id); is Cosa.DeTrabajo -> n.trabajos.duplicar(c.id) }
            avisar.con("Se guardó una copia", Iconos.Duplicar)
        }
    })
    add(OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { d.eliminar = listOf(c) })
}

@Composable
private fun BarraDeEleccion(cosas: List<Cosa>, onCerrar: () -> Unit, onTodo: () -> Unit, d: DialogosDeCosas, n: Nucleo, alcance: CoroutineScope, avisar: Avisador) {
    Barra(if (cosas.size == 1) "1 elegido" else "${cosas.size} elegidos") {
        BotonIcono(Iconos.TodoElegido, "Elegir todo", onTodo)
        BotonIcono(Iconos.Carpeta, "Mover a otra carpeta", { d.mover = cosas }, habilitado = cosas.isNotEmpty())
        val falta = cosas.any { !it.favorito }
        BotonIcono(if (falta) Iconos.Estrella else Iconos.EstrellaLlena, if (falta) "Agregar a favoritos" else "Quitar de favoritos", { alcance.launch { cosas.forEach { n.biblioteca.favorito(it, falta) }; avisar(if (falta) "En favoritos" else "Fuera de favoritos") }; onCerrar() })
        BotonIcono(Iconos.Eliminar, "Eliminar", { d.eliminar = cosas }, tinte = Tf.c.goma)
        BotonIcono(Iconos.Cerrar, "Dejar de elegir", onCerrar)
    }
}

@Composable
internal fun Dialogos(d: DialogosDeCosas, carpetas: List<Carpeta>, alTerminar: () -> Unit = {}) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = n.alcance
    d.renombrar?.let { c ->
        DialogoTexto("Renombrar", c.nombre, "Nombre", "Renombrar", { v ->
            d.renombrar = null
            alcance.launch { if (c is Cosa.DeCarpeta) n.biblioteca.cambiarCarpeta(c.id, nombre = v) else n.trabajos.renombrar(c.id, v) }
        }, { d.renombrar = null })
    }
    if (d.eliminar.isNotEmpty()) {
        val cosas = d.eliminar
        val uno = cosas.singleOrNull()
        var tiene by remember(cosas) { mutableStateOf<Pair<Int, Int>?>(null) }
        LaunchedEffect(cosas) { tiene = cosas.filterIsInstance<Cosa.DeCarpeta>().map { n.biblioteca.contenido(it.id) }.fold(0 to 0) { a, b -> a.first + b.first to a.second + b.second } }
        val (sub, hojas) = tiene ?: (0 to 0)
        val lleno = sub + hojas > 0
        DialogoConfirmar(
            if (uno != null) "¿Eliminar «${uno.nombre}»?" else "¿Eliminar ${cosas.size} elementos?",
            (if (lleno) "Se va con todo lo que tiene dentro: " + listOfNotNull(contar(hojas, "documento", "documentos"), contar(sub, "subcarpeta", "subcarpetas")).joinToString(" y ") + ". " else "") + "Podrás recuperarlo desde la papelera durante ${com.typeflow.app.datos.Biblioteca.DIAS} días.",
            "Eliminar", {
                d.eliminar = emptyList()
                alcance.launch {
                    n.biblioteca.aPapelera(cosas)
                    alTerminar()
                    avisar.con(if (uno != null) "Se fue a la papelera" else "${cosas.size} elementos en la papelera", Iconos.Eliminar, "Deshacer") {
                        alcance.launch { cosas.forEach { n.biblioteca.restaurar(if (it is Cosa.DeCarpeta) com.typeflow.app.datos.Biblioteca.Eliminado.DeCarpeta(it.c, 0, emptyList()) else com.typeflow.app.datos.Biblioteca.Eliminado.DeTrabajo((it as Cosa.DeTrabajo).t)) } }
                    }
                }
            }, { d.eliminar = emptyList() }
        )
    }
    if (d.mover.isNotEmpty()) PanelMover(d.mover, carpetas, { d.mover = emptyList() }) { destino, nombre ->
        val cosas = d.mover
        d.mover = emptyList()
        alcance.launch {
            val k = n.biblioteca.mover(cosas, destino)
            alTerminar()
            if (k > 0) avisar.con("Movido a $nombre", Iconos.Carpeta, "Deshacer") { alcance.launch { n.biblioteca.regresar(cosas) } }
        }
    }
    d.color?.let { c ->
        Panel(if (c is Cosa.DeCarpeta) "Color de la carpeta" else "Portada", { d.color = null }) {
            val actual = if (c is Cosa.DeCarpeta) c.c.color else (c as Cosa.DeTrabajo).t.portada
            ElegirTinte(actual, conNinguna = c is Cosa.DeTrabajo && c.t.esLibreta) { color ->
                d.color = null
                alcance.launch { if (c is Cosa.DeCarpeta) n.biblioteca.cambiarCarpeta(c.id, color = color) else n.trabajos.portada(c.id, color) }
            }
        }
    }
    d.nuevaCarpetaEn?.let { donde ->
        var color by remember { mutableStateOf("") }
        DialogoTexto("Nueva carpeta", "", "Nombre de la carpeta", "Crear", { v ->
            d.nuevaCarpetaEn = null
            alcance.launch { n.biblioteca.crearCarpeta(v, donde, color); avisar.con("Carpeta creada", Iconos.Carpeta) }
        }, { d.nuevaCarpetaEn = null }, extra = { ElegirTinte(color, compacto = true) { color = it } })
    }
    d.nuevaLibretaEn?.let { donde ->
        var color by remember { mutableStateOf(Tintes.PORTADAS.random()) }
        var creando by remember { mutableStateOf(false) }
        DialogoTexto("Nueva libreta", "", "Nombre de la libreta", "Crear", { v ->
            if (!creando) {
                creando = true
                alcance.launch {
                    runCatching { n.trabajos.crearNota(donde, v.trim(), color) }
                        .onSuccess { d.nuevaLibretaEn = null; nav.ir(Pantalla.Nota, it.id.toString()) }
                        .onFailure { d.nuevaLibretaEn = null; avisar(com.typeflow.app.motor.mensajeDe(it, "No se pudo crear la libreta.")) }
                }
            }
        }, { d.nuevaLibretaEn = null }, extra = { ElegirTinte(color, compacto = true) { color = it } })
    }
}

private fun contar(n: Int, uno: String, varios: String) = when (n) { 0 -> null; 1 -> "1 $uno"; else -> "$n $varios" }

@Composable
private fun PanelMover(cosas: List<Cosa>, carpetas: List<Carpeta>, onCerrar: () -> Unit, onMover: (Long, String) -> Unit) {
    val n = LocalNucleo.current
    val alcance = rememberCoroutineScope()
    var nombrar by remember { mutableStateOf(false) }
    val desde = cosas.map { it.lugar }.distinct().singleOrNull()
    Panel(if (cosas.size == 1) "Mover «${cosas[0].nombre}»" else "Mover ${cosas.size} elementos", onCerrar) {
        fun cabe(id: Long) = id != desde && cosas.none { it is Cosa.DeCarpeta && !Arbol.puedeMover(carpetas, it.id, id) }
        Rama("Biblioteca", Iconos.Trabajos, 0, false, false, habilitada = cabe(0L), dato = if (desde == 0L) "Aquí está" else null) { onMover(0L, "la biblioteca") }
        ArbolDeCarpetas(carpetas, todoAbierto = true) { c, nivel, _, _ ->
            Rama(c.nombre, Iconos.Carpeta, nivel + 1, false, false, tinte = Tintes.de(c.color), habilitada = cabe(c.id), dato = if (desde == c.id) "Aquí está" else null) { onMover(c.id, "«${c.nombre}»") }
        }
        Raya(Modifier.padding(vertical = 8.dp))
        Rama("Nueva carpeta", Iconos.CarpetaNueva, 0, false, false) { nombrar = true }
    }
    if (nombrar) DialogoTexto("Nueva carpeta", "", "Nombre de la carpeta", "Crear y mover", { v ->
        nombrar = false
        alcance.launch { val id = n.biblioteca.crearCarpeta(v, desde ?: 0L); onMover(id, "«${v.trim()}»") }
    }, { nombrar = false })
}

@Composable
private fun PanelNuevo(onCerrar: () -> Unit, lugar: Long, onCarpeta: () -> Unit, onLibreta: () -> Unit) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = n.alcance
    Panel("Nuevo", onCerrar) {
        Grupo {
            Fila("Nota", {
                onCerrar()
                alcance.launch { runCatching { n.trabajos.crearNota(lugar) }.onSuccess { nav.ir(Pantalla.Nota, it.id.toString()) }.onFailure { avisar(com.typeflow.app.motor.mensajeDe(it, "No se pudo crear la nota.")) } }
            }, icono = Iconos.Nota, detalle = "Hoja libre para escribir y dibujar a mano")
            Raya()
            Fila("Libreta", { onCerrar(); onLibreta() }, icono = Iconos.Libreta, detalle = "Con portada, para juntar muchas hojas")
            Raya()
            Fila("Escribir con teclado", { onCerrar(); nav.ir(Pantalla.HojaNueva, lugar.toString()) }, icono = Iconos.Teclado, detalle = "Tu letra aparece en la hoja mientras tecleas")
            Raya()
            Fila("Texto", { onCerrar(); nav.ir(Pantalla.CrearTexto, "", lugar.toString()) }, icono = Iconos.Texto, detalle = "Pega o escribe algo largo y genera las hojas completas")
            Raya()
            Fila("Matemáticas", { onCerrar(); nav.ir(Pantalla.CrearCalculo, "", lugar.toString()) }, icono = Iconos.Calculo, detalle = "Fracciones, raíces, integrales y más")
        }
        Spacer(Modifier.height(12.dp))
        Grupo { Fila("Carpeta", { onCerrar(); onCarpeta() }, icono = Iconos.CarpetaNueva, detalle = if (lugar == 0L) "Para agrupar por materia o proyecto" else "Dentro de la que está abierta") }
    }
}
