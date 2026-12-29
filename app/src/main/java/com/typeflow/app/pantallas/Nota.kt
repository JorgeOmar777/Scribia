package com.typeflow.app.pantallas

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.foto.TomarFoto
import com.typeflow.app.nota.Alineado
import com.typeflow.app.nota.Ayudas
import com.typeflow.app.nota.Clase
import com.typeflow.app.nota.Elemento
import com.typeflow.app.nota.Figura
import com.typeflow.app.nota.Letrero
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.nota.Linea
import com.typeflow.app.nota.Lineado
import com.typeflow.app.nota.Pintor
import com.typeflow.app.nota.SesionNota
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.EstadoGuardado
import com.typeflow.app.ui.Fira
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.alcanceDePantalla
import com.typeflow.app.ui.pantallaBaja
import com.typeflow.app.ui.toque
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Con qué se está trabajando en la nota. Lo último que se usó de cada cosa se recuerda. */
internal class Utiles(private val n: Nucleo) {
    enum class Util { Digital, Real, Resaltador, Goma, Elegir, Texto, Figura, Linea, Mano }
    enum class Raya(val nombre: String) { Recta("Línea"), Flecha("Flecha"), Doble("Flecha doble"), Codo("Conector en escuadra"), Curva("Conector curvo") }

    var util by mutableStateOf(if (n.ajustes.utilNota("familia", "digital") == "real") Util.Real else Util.Digital); private set
    private var antes = util
    var digital by mutableStateOf(n.ajustes.utilNota("digital", "tinta:negro")); private set
    var real by mutableStateOf(n.ajustes.utilNota("real", "grafito:HB")); private set
    var marcador by mutableStateOf(n.ajustes.utilNota("marcador", "marcador:#FFE14D")); private set
    private var grosores by mutableStateOf(mapOf("digital" to leer("digital", 1.1f), "real" to leer("real", 1.1f), "marcador" to leer("marcador", 1f)))
    var gomaParte by mutableStateOf(n.ajustes.utilNota("goma_parte", "no") == "si"); private set
    var gomaTamano by mutableStateOf(leer("goma", 26f)); private set
    var recuadro by mutableStateOf(false)
    var clase by mutableStateOf(Clase.Rectangulo)
    var raya by mutableStateOf(Raya.Flecha)
    var color by mutableStateOf(0xFF24272D.toInt())
    var relleno by mutableStateOf(0)
    var lineado by mutableStateOf(Lineado.Continua)
    var orilla by mutableStateOf(5f)

    private fun leer(k: String, si: Float) = n.ajustes.utilNota("grosor_$k", si.toString()).toFloatOrNull() ?: si

    fun usar(u: Util) {
        if (u != util && util in ESCRIBEN + Util.Elegir) antes = util
        util = u
        if (u == Util.Digital || u == Util.Real) n.ajustes.guardarUtilNota("familia", if (u == Util.Real) "real" else "digital")
    }
    /** Después de poner algo se vuelve a la herramienta con la que se estaba escribiendo. */
    fun volver() { util = antes }

    /** Tinta, lápiz o resaltador en uso. */
    val punta get() = when (util) { Util.Real -> real; Util.Resaltador -> marcador; else -> digital }
    private val clave get() = when (util) { Util.Real -> "real"; Util.Resaltador -> "marcador"; else -> "digital" }
    fun elegirPunta(id: String) {
        when { id.startsWith("grafito:") -> { real = id; n.ajustes.guardarUtilNota("real", id); usar(Util.Real) }; id.startsWith("marcador:") -> { marcador = id; n.ajustes.guardarUtilNota("marcador", id) }; else -> { digital = id; n.ajustes.guardarUtilNota("digital", id); usar(Util.Digital) } }
    }
    var grosor: Float
        get() = grosores.getValue(clave)
        set(v) { grosores = grosores + (clave to v); n.ajustes.guardarUtilNota("grosor_$clave", v.toString()) }
    fun goma(parte: Boolean = gomaParte, tamano: Float = gomaTamano) { gomaParte = parte; gomaTamano = tamano; n.ajustes.guardarUtilNota("goma_parte", if (parte) "si" else "no"); n.ajustes.guardarUtilNota("grosor_goma", tamano.toString()) }

    fun figura(id: Long, capa: Int, x0: Float, y0: Float, x1: Float, y1: Float): Elemento? = when (util) {
        Util.Figura -> Figura(id, capa, clase, minOf(x0, x1), minOf(y0, y1), max(12f, kotlin.math.abs(x1 - x0)), max(12f, kotlin.math.abs(y1 - y0)), 0f, color, orilla, relleno, lineado)
        Util.Linea -> Linea(id, capa, x0, y0, x1, y1, color, orilla, lineado, raya == Raya.Doble, raya != Raya.Recta, when (raya) { Raya.Codo -> Linea.Forma.Codo; Raya.Curva -> Linea.Forma.Curva; else -> Linea.Forma.Recta })
        else -> null
    }

    companion object { val ESCRIBEN = setOf(Util.Digital, Util.Real, Util.Resaltador) }
}

@Composable
internal fun PantallaNota(id: Long, extra: String = "") {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val s = remember(id) { SesionNota(n, id, avisar) }
    var traido by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(s) {
        s.abrir()
        // viene de una grabación: su texto entra a la nota, y se puede deshacer como cualquier otra cosa
        if (extra.startsWith("audio:") && !traido && s.nota != null) { traido = true; n.audios.uno(extra.removePrefix("audio:").toLong())?.let { s.ponerTextoLargo(it.texto) } }
    }
    DisposableEffect(s) { onDispose { s.salir(nav.pila.any { it.pantalla == Pantalla.Nota && it.dato == id.toString() }) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { n.alcance.launch { s.guardar(); runCatching { s.miniaturas() } } }
    Crossfade(when { s.falla != null -> 2; s.nota != null -> 1; else -> 0 }, animationSpec = tween(160), label = "nota") { e ->
        when (e) {
            1 -> Cuaderno(s)
            2 -> Column(Modifier.fillMaxSize()) { com.typeflow.app.ui.Barra("Nota", { nav.atras() }); Vacio("No se pudo abrir", s.falla.orEmpty(), icono = Iconos.Aviso) }
            else -> Box(Modifier.fillMaxSize().background(Tf.c.hundido)) { if (s.ocupado != null) Cargando(Modifier.align(Alignment.Center), s.ocupado) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Cuaderno(s: SesionNota) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val pintando = alcanceDePantalla(s)
    val registro by remember(s) { n.trabajos.observar(s.id) }.collectAsState(s.trabajo)
    val u = remember(s) { Utiles(n) }
    var ayudas by remember { mutableStateOf(n.ajustes.ayudasNota) }
    fun ayudar(a: Ayudas) { ayudas = a; n.ajustes.ayudasNota = a }
    var soloLapiz by rememberSaveable { mutableStateOf(n.ajustes.soloLapiz) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var texto by remember { mutableStateOf<Letrero?>(null) }
    var valor by remember { mutableStateOf(TextFieldValue("")) }
    var lienzo by remember { mutableStateOf<LienzoNota?>(null) }
    var vista by remember { mutableIntStateOf(0) }                 // cambia cada vez que la hoja se mueve en la pantalla
    val quieto = LocalSinAnimacion.current
    val vista0 = remember { intArrayOf(s.indice) }                // la última hoja que se vio, para saber hacia dónde se pasa
    var camara by remember { mutableStateOf(false) }
    var renombrar by remember { mutableStateOf(false) }
    var eliminar by remember { mutableStateOf(false) }
    var exportar by remember { mutableStateOf<Trabajo?>(null) }
    var convertir by remember { mutableStateOf(false) }
    val hoja = s.hoja ?: return

    // ------------------------------------------------------------ textos
    fun cerrarTexto() {
        val l = texto ?: return
        val x = l.copy(texto = valor.text.trimEnd())
        texto = null
        lienzo?.soltarHolgura()
        alcance.launch {
            if (x.manuscrito && x.texto.isNotBlank()) { val antes = System.currentTimeMillis(); s.ponerTexto(x); if (System.currentTimeMillis() - antes > 4000) avisar("Texto escrito") } else s.ponerTexto(x)
            lienzo?.lamina?.ocultar(emptySet())
        }
        if (u.util == Utiles.Util.Texto) u.usar(Utiles.Util.Elegir)
    }
    fun abrirTexto(l: Letrero) { panel = null; texto = l; valor = TextFieldValue(l.texto, TextRange(l.texto.length)); if (l.id != 0L) lienzo?.lamina?.ocultar(setOf(l.id)); s.elegir(emptySet()) }
    fun textoNuevo(x: Float, y: Float) {
        // la hoja de ahora: el lienzo guarda esta función desde que se creó, y desde entonces pudo cambiar el papel
        val p = (s.hoja ?: return).papel
        val oscuro = Pintor.oscuro(p.color)
        val alto = 42f * 1.4f
        val ancho = (p.ancho - x - 40f).coerceIn(260f, 760f)
        // si la hoja tiene renglones, el texto se apoya en ellos desde que se empieza a escribir
        abrirTexto(s.apoyado(Letrero(0, s.capaActiva, "", x.coerceAtMost(p.ancho - 260f), y - alto / 2, ancho, alto, tamano = 42f, color = if (oscuro) 0xFFF3F4F6.toInt() else 0xFF24272D.toInt(), util = u.digital)))
    }

    // ------------------------------------------------------------ imágenes
    val elegirFotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { l: List<Uri> ->
        alcance.launch { l.forEachIndexed { i, uri -> val (x, y) = lienzo?.centroVisible() ?: (850f to 900f); s.ponerFoto(contexto, uri, x + i * 40f to y + i * 40f) }; if (l.isNotEmpty()) u.usar(Utiles.Util.Elegir) }
    }
    if (camara) {
        BackHandler { camara = false }
        Column(Modifier.fillMaxSize()) {
            com.typeflow.app.ui.Barra("Tomar foto", { camara = false })
            TomarFoto("La foto se agrega a la hoja con toda su resolución.", {}, Modifier.weight(1f), onOriginal = { f ->
                camara = false
                n.alcance.launch { val p = hoja.papel; s.ponerFoto(f, p.ancho / 2 to p.alto * 0.4f); f.delete(); u.usar(Utiles.Util.Elegir) }
            })
        }
        return
    }

    BackHandler(panel != null) { panel = null }
    BackHandler(s.seleccion.isNotEmpty() && panel == null) { s.elegir(emptySet()) }
    BackHandler(texto != null) { cerrarTexto() }

    BoxWithConstraints(Modifier.fillMaxSize().background(Tf.c.hundido)) {
        // con lugar a los lados, los paneles se abren junto a la hoja y no encima: en una tableta, o en un teléfono acostado
        val ancha = maxWidth >= 840.dp || pantallaBaja() && maxWidth >= 560.dp
        val anchoPanel = minOf(348.dp, maxWidth * 0.46f)
        val altoPanel = maxHeight * 0.46f
        Column(Modifier.fillMaxSize().imePadding()) {
            // ---------------------------------------------------- arriba
            // con el teléfono acostado y el teclado abierto, ese lugar hace falta para ver lo que se escribe
            val baja = pantallaBaja()
            if (!(baja && texto != null && WindowInsets.isImeVisible)) Row(Modifier.fillMaxWidth().background(Tf.c.fondo).windowInsetsPadding(WindowInsets.statusBars).height(if (baja) 48.dp else 54.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BotonIcono(Iconos.Atras, "Volver", { cerrarTexto(); nav.atras() })
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Renombrar") { renombrar = true }.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    Text(registro?.titulo ?: "Nota", style = Tf.t.seccion, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    EstadoGuardado(s.guardado, s.indice, s.nota?.hojas?.size ?: 1, "hoja")
                }
                BotonIcono(Iconos.Deshacer, "Deshacer", { s.deshacer() }, habilitado = s.puedeDeshacer)
                BotonIcono(Iconos.Rehacer, "Rehacer", { s.rehacer() }, habilitado = s.puedeRehacer)
                BotonIcono(Iconos.Microfono, "Audio", { panel = if (panel == "audio") null else "audio" }, activo = panel == "audio")
                if (ancha) { BotonIcono(Iconos.Hojas, "Hojas", { panel = if (panel == "hojas") null else "hojas" }, activo = panel == "hojas"); BotonIcono(Iconos.Capas, "Capas", { panel = if (panel == "capas") null else "capas" }, activo = panel == "capas") }
                Menu(
                    listOf(
                        OpcionMenu("Papel y tamaño", Iconos.Fondo) { panel = "papel" },
                        OpcionMenu("Hojas", Iconos.Hojas) { panel = "hojas" },
                        OpcionMenu("Plantillas", Iconos.Plantilla) { panel = "plantillas" },
                        OpcionMenu("Capas", Iconos.Capas) { panel = "capas" },
                        OpcionMenu("Guías y ajustes", Iconos.Regla) { panel = "guias" },
                        OpcionMenu(if (soloLapiz) "Escribir también con el dedo" else "Escribir solo con lápiz táctil", Iconos.Lapiz) {
                            soloLapiz = !soloLapiz; n.ajustes.soloLapiz = soloLapiz
                            avisar(if (soloLapiz) "Los dedos solo mueven la hoja" else "Ya puedes escribir con el dedo")
                        },
                        OpcionMenu("Exportar", Iconos.Compartir) { alcance.launch { s.guardar(); s.miniaturas(); exportar = n.trabajos.uno(s.id) } },
                        OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true },
                        OpcionMenu("Eliminar nota", Iconos.Eliminar, peligro = true) { eliminar = true }
                    )
                )
            }
            Raya()
            // ---------------------------------------------------- la hoja
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val punta = n.tinta(u.punta)
                    AndroidView(
                        factory = { c ->
                            LienzoNota(c, s.pintor, pintando).also { v ->
                                v.contentDescription = "Hoja para escribir"
                                v.alEscribir = { p, sem -> s.escribir(p, sem, u.punta, u.grosor, ayudas.formas) }
                                v.alBorrar = { ids, g -> s.borrar(ids, g) }
                                v.alBorrarParte = { ax, ay, bx, by, r, g -> s.borrarParte(ax, ay, bx, by, r, g) }
                                v.alElegir = { s.elegir(it) }
                                v.alMover = { s.mover(it) }
                                v.muestraFigura = { x0, y0, x1, y1 -> u.figura(-1, s.capaActiva, x0, y0, x1, y1) }
                                v.alDibujar = { x0, y0, x1, y1 -> u.figura(s.nuevoId(), s.capaActiva, x0, y0, x1, y1)?.let { s.poner(it); u.usar(Utiles.Util.Elegir) } }
                                v.alTocarTexto = { x, y, l -> if (texto != null) cerrarTexto() else if (l != null) abrirTexto(l) else textoNuevo(x, y) }
                                v.alTocarAudio = { m -> panel = "audio"; n.reproducir(m.audio) }
                                v.alMoverGuia = { i, en -> s.moverGuia(i, en) }
                                v.alUsarLapiz = { if (!soloLapiz) { soloLapiz = true; n.ajustes.soloLapiz = true; avisar("Detecté tu lápiz: ahora solo él escribe y los dedos mueven la hoja") } }
                                v.alCambiarVista = { v.post { vista++ } }
                                lienzo = v
                            }
                        },
                        modifier = Modifier.fillMaxSize().testTag("nota"),
                        onRelease = { it.lamina.cerrar() },
                        update = { v ->
                            v.modo = when (u.util) {
                                Utiles.Util.Digital, Utiles.Util.Real, Utiles.Util.Resaltador -> LienzoNota.Modo.Escribir
                                Utiles.Util.Goma -> if (u.gomaParte) LienzoNota.Modo.BorrarParte else LienzoNota.Modo.Borrar
                                Utiles.Util.Elegir -> if (u.recuadro) LienzoNota.Modo.Recuadro else LienzoNota.Modo.Lazo
                                Utiles.Util.Texto -> LienzoNota.Modo.Texto
                                Utiles.Util.Figura -> LienzoNota.Modo.Figura
                                Utiles.Util.Linea -> LienzoNota.Modo.Linea
                                Utiles.Util.Mano -> LienzoNota.Modo.Mano
                            }
                            v.punta = punta; v.grosor = u.grosor; v.esMarcador = u.util == Utiles.Util.Resaltador
                            v.perfil = s.pintor.punta(u.punta, u.grosor)
                            v.radioGoma = u.gomaTamano
                            v.soloLapiz = soloLapiz
                            v.ayudas = ayudas
                            v.sinAnimacion = quieto
                            if (s.indice != vista0[0]) { v.sentido = if (s.indice > vista0[0]) 1 else -1; vista0[0] = s.indice }
                            v.mostrar(hoja)
                            v.seleccion = s.seleccion
                        }
                    )
                    DisposableEffect(s) { onDispose { lienzo = null } }
                    texto?.let { l -> lienzo?.let { v -> EdicionDeTexto(v, vista, l, s.pintor.altoDeRenglon(l), valor, { valor = it }, { cerrarTexto() }) } }
                    Propuesta(s)
                    Paginador(s, Modifier.align(Alignment.BottomEnd).padding(10.dp)) { panel = "hojas" }
                    Zoom(lienzo, vista, Modifier.align(Alignment.TopEnd).padding(10.dp))
                    s.ocupado?.let { Cargando(Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Tf.c.superficie.copy(alpha = 0.92f)).padding(22.dp), it) }
                }
                if (ancha) AnimatedVisibility(panel != null, enter = slideInHorizontally(tween(210)) { it } + fadeIn(), exit = slideOutHorizontally(tween(170)) { it } + fadeOut()) {
                    Row(Modifier.width(anchoPanel).fillMaxHeight()) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Tf.c.linea))
                        Column(Modifier.fillMaxSize().background(Tf.c.fondo)) { ContenidoDelPanel(panel, s, u, ayudas, { ayudar(it) }, lienzo, { panel = it }, elegirFoto = { elegirFotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, onCamara = { camara = true }) }
                    }
                }
            }
            // ---------------------------------------------------- abajo
            if (!ancha) AnimatedVisibility(panel != null, enter = slideInVertically(tween(210)) { it } + fadeIn(tween(120)), exit = slideOutVertically(tween(170)) { it } + fadeOut()) {
                Column(Modifier.fillMaxWidth().heightIn(max = altoPanel).background(Tf.c.fondo)) { Raya(); ContenidoDelPanel(panel, s, u, ayudas, { ayudar(it) }, lienzo, { panel = it }, elegirFoto = { elegirFotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, onCamara = { camara = true }) }
            }
            Column(Modifier.fillMaxWidth().background(Tf.c.superficie)) {
                Raya()
                val fila = when { texto != null -> "texto"; s.seleccion.isNotEmpty() -> "eleccion"; else -> u.util.name }
                val ajustes: @Composable (Modifier) -> Unit = { m -> AnimatedContent(fila, m, label = "fila", transitionSpec = { (fadeIn(tween(150)) + slideInVertically(tween(170)) { it / 4 }) togetherWith fadeOut(tween(80)) }) { f ->
                    when (f) {
                        "texto" -> texto?.let { l -> FilaDeTexto(l, { texto = if (it.renglon > 0) s.apoyado(it, mover = false) else it }, { cerrarTexto() }) } ?: Spacer(Modifier.height(52.dp))
                        "eleccion" -> FilaDeEleccion(s, u, onTexto = { abrirTexto(it) }, onConvertir = { convertir = true })
                        else -> FilaDeUtil(u, s)
                    }
                } }
                // acostado hay ancho de sobra y falta alto: las herramientas y sus ajustes van en una sola fila
                if (baja && texto == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Herramientas(u, s, panel, { panel = it }, Modifier.width(352.dp))
                    Box(Modifier.width(1.dp).height(30.dp).background(Tf.c.linea))
                    ajustes(Modifier.weight(1f))
                } else {
                    ajustes(Modifier)
                    if (texto == null) {
                        Raya()
                        Herramientas(u, s, panel, { panel = it }, Modifier.align(Alignment.CenterHorizontally))
                    }
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
    if (convertir) ConvertirEscritura(s, { convertir = false })
    var exportada by remember { mutableStateOf<Trabajo?>(null) }
    if (exportar != null) exportada = exportar
    Encima(exportar != null) { exportada?.let { t -> PantallaExportar(t, s.indice) { exportar = null } } }
    if (renombrar) DialogoTexto("Renombrar", registro?.titulo ?: "", "Título", "Renombrar", { v -> renombrar = false; alcance.launch { s.renombrar(v) } }, { renombrar = false })
    if (eliminar) DialogoConfirmar("¿Eliminar esta nota?", "Podrás recuperarla desde la papelera durante ${Biblioteca.DIAS} días.", "Eliminar", { eliminar = false; nav.atras(); registro?.let { n.eliminarConAviso(it, avisar) } }, { eliminar = false })
}

/** Ofrece la figura regular que parece ser el trazo. No insiste: se quita sola, y si no se toca queda el trazo. */
@Composable
private fun BoxScope.Propuesta(s: SesionNota) {
    val o = s.propuesta
    LaunchedEffect(o) { if (o != null) { delay(5200); if (s.propuesta === o) s.rechazarPropuesta() } }
    AnimatedVisibility(o != null, Modifier.align(Alignment.TopCenter).padding(top = 12.dp), enter = scaleIn(spring(0.6f, 500f), 0.8f) + fadeIn(), exit = scaleOut(targetScale = 0.9f) + fadeOut()) {
        var ultima by remember { mutableStateOf(o) }
        if (o != null) ultima = o
        val c = Tf.c
        Row(Modifier.clip(RoundedCornerShape(20.dp)).background(c.texto.copy(alpha = 0.90f)).padding(start = 16.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("¿Cambiar por ${ultima?.nombre?.let { if (it.endsWith("a") || it == "elipse") "una $it" else "un $it" }}?", style = Tf.t.etiqueta, color = c.superficie, modifier = Modifier.padding(vertical = 11.dp))
            Text("Cambiar", style = Tf.t.etiqueta, color = c.lapiz, modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(14.dp)).clickable { s.aceptarPropuesta() }.padding(horizontal = 11.dp, vertical = 11.dp))
            Icon(Iconos.Cerrar, "Dejar mi trazo", Modifier.clip(CircleShape).clickable { s.rechazarPropuesta() }.padding(9.dp).size(16.dp), tint = c.superficie)
        }
    }
}

/** Pasar de hoja y agregar otra al final. */
@Composable
private fun Paginador(s: SesionNota, modifier: Modifier, onHojas: () -> Unit) {
    val total = s.nota?.hojas?.size ?: 1
    val c = Tf.c
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(c.superficie.copy(alpha = 0.90f)).border(1.dp, c.linea, RoundedCornerShape(18.dp)), verticalAlignment = Alignment.CenterVertically) {
        val b = Modifier.clip(CircleShape)
        if (total > 1) Icon(Iconos.Atras, "Hoja anterior", b.clickable(enabled = s.indice > 0) { s.irA(s.indice - 1) }.padding(9.dp).size(18.dp), tint = if (s.indice > 0) c.texto else c.tenue)
        if (total > 1) Text("${s.indice + 1}/$total", style = Tf.t.etiqueta, color = c.texto, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Ver las hojas", onClick = onHojas).padding(horizontal = 6.dp, vertical = 8.dp))
        val ultima = s.indice == total - 1
        Icon(if (ultima) Iconos.PaginaNueva else Iconos.Adelante, if (ultima) "Agregar hoja" else "Hoja siguiente", b.clickable { if (ultima) s.agregarHoja() else s.irA(s.indice + 1) }.padding(9.dp).size(18.dp), tint = c.texto)
    }
}

/** Mientras se acerca o se aleja dice cuánto, y al tocarlo la hoja vuelve a caber. */
@Composable
private fun Zoom(v: LienzoNota?, vista: Int, modifier: Modifier) {
    val k = v?.escala ?: return
    var antes by remember { mutableStateOf(k) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(k) { if (k != antes) { antes = k; visible = true }; delay(1700); visible = false }
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut(tween(300))) {
        Text(
            "${(k * 100 * 0.62f / (LocalDensity.current.density / 2.6f)).roundToInt()} %", style = Tf.t.etiqueta, color = Tf.c.superficie,
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Tf.c.texto.copy(alpha = 0.8f)).clickable(onClickLabel = "Ver la hoja completa") { v.acomodar(suave = true) }.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

// ---------------------------------------------------------------- escribir texto sobre la hoja
/** El cuadro de texto queda encima de la hoja, en su lugar y a su tamaño, así que lo que se teclea se ve donde va a quedar. */
@Composable
private fun EdicionDeTexto(v: LienzoNota, vista: Int, l: Letrero, renglon: Float, valor: TextFieldValue, onCambio: (TextFieldValue) -> Unit, onListo: () -> Unit) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    val d = LocalDensity.current
    val k = remember(vista) { v.escala }
    val (x, y) = remember(vista, l.x, l.y) { v.enPantalla(l.x, l.y) }
    var alto by remember { mutableIntStateOf(0) }
    LaunchedEffect(alto) { delay(120); v.asomar(com.typeflow.app.nota.Marco(l.x, l.y, l.x + l.ancho.coerceAtMost(500f), l.y + alto / v.escala + 20f)) }
    Box(Modifier.fillMaxSize().toque(onListo)) {
        BasicTextField(
            valor, onCambio, cursorBrush = SolidColor(Tf.c.azul),
            textStyle = with(d) {
                TextStyle(
                    fontFamily = when (l.fuente) { "serif" -> FontFamily.Serif; "mono" -> FontFamily.Monospace; else -> Fira }, fontWeight = if (l.negrita) FontWeight.SemiBold else FontWeight.Normal, fontStyle = if (l.cursiva) FontStyle.Italic else FontStyle.Normal,
                    // la misma separación y el mismo reparto que al pintarlo: al terminar de escribir no se mueve nada
                    fontSize = (l.tamano * k).toSp(), lineHeight = (renglon * k).toSp(), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.None), platformStyle = PlatformTextStyle(includeFontPadding = false), color = Color(if (l.manuscrito) LocalNucleo.current.tinta(l.util.ifEmpty { "grafito:HB" }).color else l.color),
                    textAlign = when (l.alineado) { Alineado.Izquierda -> TextAlign.Start; Alineado.Centro -> TextAlign.Center; Alineado.Derecha -> TextAlign.End }
                )
            },
            modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.width(with(d) { (l.ancho * k).toDp() }).background(if (l.fondo != 0) Color(l.fondo) else Color.Transparent)
                .border(1.dp, Tf.c.azul.copy(alpha = 0.6f), RoundedCornerShape(2.dp)).focusRequester(foco).testTag("texto_nota").onSizeChanged { alto = it.height }
        )
    }
}
