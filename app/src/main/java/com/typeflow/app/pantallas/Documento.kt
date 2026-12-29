package com.typeflow.app.pantallas

import android.content.ActivityNotFoundException
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Formato
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Avisador
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.RayaEnMarcha
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.mismaHoja
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Un documento terminado: verlo de cerca, editarlo, exportarlo. */
@Composable
internal fun PantallaDocumento(id: Long) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val flujo = remember(id) { n.trabajos.observar(id) }
    val cargado by produceState<Pair<Boolean, Trabajo?>>(false to null, id) { flujo.collect { value = true to it } }
    val t = cargado.second
    var aviso by rememberSaveable { mutableStateOf(n.generador.aviso(id)) }
    var renombrar by rememberSaveable { mutableStateOf(false) }
    var eliminar by rememberSaveable { mutableStateOf(false) }
    var exportar by rememberSaveable { mutableStateOf(false) }
    var datos by rememberSaveable { mutableStateOf(false) }
    if (t == null) {
        Column(Modifier.fillMaxSize()) {
            Barra("Trabajo", { nav.atras() })
            if (cargado.first) Vacio("Este trabajo ya no existe", "Puede que lo hayas eliminado.", icono = Iconos.Trabajos, accion = "Ir a la biblioteca", onAccion = { nav.reemplazar(Pantalla.Trabajos) })
        }
        return
    }
    LaunchedEffect(id) { n.trabajos.abierto(id); runCatching { n.trabajos.repintar(t) } }
    val paginas = rememberPagerState { t.paginas }
    Column(Modifier.fillMaxSize()) {
        Barra(t.titulo, { nav.atras() }, if (t.paginas == 1) "1 página" else "Página ${paginas.currentPage + 1} de ${t.paginas}") {
            Menu(
                listOf(
                    OpcionMenu("Agregar contenido", Iconos.Insertar) { nav.ir(Pantalla.Editor, id.toString(), AlAbrir.TECLADO) },
                    OpcionMenu("Regenerar documento", Iconos.Reescribir) { nav.ir(if (t.tipo == Tipo.CALCULO) Pantalla.CrearCalculo else Pantalla.CrearTexto, REGENERAR + id) },
                    OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true },
                    OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.trabajos.duplicar(id)?.let { avisar("Se guardó una copia"); nav.reemplazar(Pantalla.Documento, it.toString()) } } },
                    OpcionMenu("Usar el texto en uno nuevo", Iconos.Texto) { nav.ir(if (t.tipo == Tipo.CALCULO) Pantalla.CrearCalculo else Pantalla.CrearTexto, "trabajo:$id") },
                    OpcionMenu("Copiar a Free Notes", Iconos.Nota) { alcance.launch { runCatching { n.trabajos.aNota(id) }.getOrNull()?.let { nav.ir(Pantalla.Nota, it.id.toString()) } ?: avisar("No se pudo copiar") } },
                    OpcionMenu("Datos del trabajo", Iconos.Info) { datos = true },
                    OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = true }
                )
            )
        }
        aviso?.let { Mensaje(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { aviso = null; n.generador.olvidarAviso(id) } }
        VisorPaginas(n.trabajos.paginas(t), t.modificado, paginas, Modifier.weight(1f).fillMaxWidth().background(Tf.c.hundido), Modifier.mismaHoja("hoja_$id"), n.trabajos.miniatura(t)) { p, z, ancho ->
            Motor.imagen("pagina_de_cerca", n.trabajos.escena(t).absolutePath, p, z.left.toDouble(), z.top.toDouble(), z.right.toDouble(), z.bottom.toDouble(), ancho)
        }
        Pie {
            BotonLinea("Exportar", { exportar = true }, Modifier.weight(1f))
            BotonLinea("Editar", { nav.ir(Pantalla.Editor, id.toString(), paginas.currentPage.toString()) }, Modifier.weight(0.9f))
            BotonLapiz("Escribir", { nav.ir(Pantalla.Editor, id.toString(), AlAbrir.TECLADO) }, Modifier.weight(1.35f).testTag("escribir"), Iconos.Teclado.takeIf { LocalConfiguration.current.screenWidthDp >= 400 })
        }
    }
    Encima(exportar) { PantallaExportar(t, paginas.currentPage) { exportar = false } }
    if (datos) PanelDatos(t) { datos = false }
    if (renombrar) DialogoTexto("Renombrar trabajo", t.titulo, "Título", "Renombrar", { v -> renombrar = false; alcance.launch { n.trabajos.renombrar(id, v) } }, { renombrar = false })
    if (eliminar) DialogoConfirmar("¿Eliminar «${t.titulo}»?", "Podrás recuperarlo desde la papelera durante ${Biblioteca.DIAS} días. Lo que hayas exportado a tu galería se conserva.", "Eliminar", {
        eliminar = false
        nav.atras()
        n.eliminarConAviso(t, avisar)
    }, { eliminar = false })
}

/** A la papelera, con la posibilidad de arrepentirse ahí mismo. */
internal fun Nucleo.eliminarConAviso(t: Trabajo, avisar: Avisador) {
    alcance.launch {
        biblioteca.aPapelera(listOf(Cosa.DeTrabajo(t)))
        avisar.con("Se fue a la papelera", Iconos.Eliminar, "Deshacer") { alcance.launch { biblioteca.restaurar(Biblioteca.Eliminado.DeTrabajo(t)) } }
    }
}

/** Pinta un pedazo de una página (en fracciones de su tamaño) a tantos puntos de ancho. */
internal typealias DeCerca = suspend (Int, Rect, Int) -> android.graphics.Bitmap?

/** Páginas que se pasan con el dedo y se acercan con dos (o con doble toque). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VisorPaginas(archivos: List<File>, version: Any, estado: PagerState, modifier: Modifier = Modifier, primera: Modifier = Modifier, miniatura: File? = null, deCerca: DeCerca? = null) {
    var ampliada by remember { mutableStateOf(false) }
    HorizontalPager(estado, modifier.testTag("paginas"), userScrollEnabled = !ampliada, beyondViewportPageCount = 1) { i ->
        archivos.getOrNull(i)?.let { f -> HojaAmpliable(f, version, activa = i == estado.currentPage, if (i == 0) primera else Modifier, miniatura.takeIf { i == 0 }, deCerca?.let { d -> { z, ancho -> d(i, z, ancho) } }) { ampliada = it } }
    }
}

@Composable
private fun HojaAmpliable(f: File, version: Any, activa: Boolean, marco: Modifier, miniatura: File?, deCerca: (suspend (Rect, Int) -> android.graphics.Bitmap?)?, onAmpliada: (Boolean) -> Unit) {
    val n = LocalNucleo.current
    // en pantalla basta la mitad de resolución; al acercar se carga la página completa
    var fina by remember(f, version) { mutableStateOf(false) }
    // mientras se lee la página se ve su miniatura, que ya estaba en la pantalla anterior
    val b by produceState(remember(f, version) { miniatura?.let { n.yaVista("archivo|${it.path}|$version|1") } }, f, version, fina) { value = n.pagina(f, version, if (fina) 1 else 2) ?: value }
    var escala by remember(f) { mutableFloatStateOf(1f) }
    var mov by remember(f) { mutableStateOf(Offset.Zero) }
    var caja by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(activa) { if (!activa) { escala = 1f; mov = Offset.Zero } }
    LaunchedEffect(escala > 1.01f, activa) { if (activa) onAmpliada(escala > 1.01f); if (escala > 1.3f) fina = true }

    fun poner(k: Float, m: Offset) {
        escala = k.coerceIn(1f, 6f)
        val x = caja.width * (escala - 1) / 2; val y = caja.height * (escala - 1) / 2
        mov = if (escala <= 1.01f) Offset.Zero else Offset(m.x.coerceIn(-x, x), m.y.coerceIn(-y, y))
    }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { caja = it }
            .pointerInput(f) {
                detectTapGestures(onDoubleTap = { p ->
                    if (escala > 1.01f) poner(1f, Offset.Zero)
                    else poner(2.6f, (Offset(caja.width / 2f, caja.height / 2f) - p) * 1.6f)
                })
            }
            .pointerInput(f) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        val dedos = e.changes.count { it.pressed }
                        if (dedos >= 2 || escala > 1.01f) {
                            val z = e.calculateZoom()
                            val c = e.calculateCentroid(useCurrent = false)
                            val centro = Offset(caja.width / 2f, caja.height / 2f)
                            if (c != Offset.Unspecified) {
                                val antes = escala
                                val k = (escala * z).coerceIn(1f, 6f)
                                poner(k, (mov + e.calculatePan()) + (c - centro - mov) * (1 - k / antes))
                                e.changes.forEach { it.consume() }
                            }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val im = b
        // cuando la hoja se queda quieta, lo que se ve se vuelve a pintar a esa medida: de cerca sigue nítida
        var hoja by remember { mutableStateOf(IntSize.Zero) }
        var nitido by remember(f, version) { mutableStateOf<Pair<Rect, android.graphics.Bitmap>?>(null) }
        LaunchedEffect(f, version, escala, mov, hoja, activa) {
            if (escala <= 1.01f) nitido = null
            if (deCerca == null || !activa || escala < 1.3f || hoja.width == 0) return@LaunchedEffect
            delay(170)
            val w = hoja.width * escala; val h = hoja.height * escala
            val x0 = caja.width / 2f + mov.x - w / 2; val y0 = caja.height / 2f + mov.y - h / 2
            val z = Rect((-x0 / w).coerceIn(0f, 1f), (-y0 / h).coerceIn(0f, 1f), ((caja.width - x0) / w).coerceIn(0f, 1f), ((caja.height - y0) / h).coerceIn(0f, 1f))
            if (z.width > 0.01f && z.height > 0.01f) deCerca(z, (z.width * w).toInt().coerceIn(64, 2400))?.let { nitido = z to it }
        }
        if (im == null) RayaEnMarcha(Modifier.width(74.dp).height(12.dp))
        else Box(Modifier.padding(14.dp).then(marco).aspectRatio(im.width / im.height.toFloat()).onSizeChanged { hoja = it }.graphicsLayer { scaleX = escala; scaleY = escala; translationX = mov.x; translationY = mov.y }.shadow(3.dp)) {
            Image(im.asImageBitmap(), "Página escrita a mano", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            nitido?.let { (z, bm) ->
                Canvas(Modifier.matchParentSize()) {
                    drawImage(
                        bm.asImageBitmap(), dstOffset = IntOffset((z.left * size.width).roundToInt(), (z.top * size.height).roundToInt()),
                        dstSize = IntSize((z.width * size.width).roundToInt(), (z.height * size.height).roundToInt()), filterQuality = FilterQuality.Medium
                    )
                }
            }
        }
    }
}

internal suspend fun Nucleo.pagina(f: File, version: Any?, reducir: Int): android.graphics.Bitmap? = imagen("pagina|${f.path}|$version|$reducir") {
    withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = reducir }) }
}

/** Con qué se hizo el documento. Es lo que se conserva al abrirlo y al agregarle algo. */
@Composable
private fun PanelDatos(t: Trabajo, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val mate = remember(t.mate) { runCatching { JSONObject(t.mate) }.getOrDefault(JSONObject()) }
    val geo = remember(t.margenes) { runCatching { JSONObject(t.margenes) }.getOrDefault(JSONObject()) }
    fun mm(k: String) = Math.round(geo.optDouble(k, 0.0) * 215.9 / 1700)
    // una hoja hecha con una foto mide lo que la foto
    val tamano = remember(t.margenes, t.config) {
        if (runCatching { JSONObject(t.config).getJSONObject("fondo").getString("tipo") }.getOrNull() == "foto") null
        else com.typeflow.app.nota.Papel.nombreDe(geo.optDouble("ancho", 0.0).toFloat(), geo.optDouble("alto", 0.0).toFloat())
    }
    Panel("Datos del trabajo", onCerrar) {
        Grupo {
            Fila("Tipografía", null, dato = n.trabajos.letraDe(t) + if (t.perfil == "cursiva") ", cursiva" else ", molde")
            Raya()
            Fila("Lápiz o tinta", null, dato = nombreTinta(n.tinta(t.tinta)))
            Raya()
            Fila("Hoja", null, dato = t.fondo)
            tamano?.let { Raya(); Fila("Tamaño de la hoja", null, dato = it) }
            Raya()
            Fila("Márgenes", null, dato = "${mm("izq")} izq., ${mm("der")} der., ${mm("inf")} inf. (mm)")
            if (t.tipo == Tipo.CALCULO) {
                Raya()
                Fila("Respuesta", null, dato = when (mate.optString("formato")) { Formato.SUBRAYADA -> "Subrayada"; Formato.RECUADRO -> "En recuadro"; else -> "Normal" })
                Raya()
                Fila("Símbolos", null, dato = if (mate.has("simbolos")) "Los tuyos" else "Los de la app")
            }
            Raya()
            Fila("Creado", null, dato = cuando(t.creado))
            Raya()
            Fila("Ediciones", null, dato = if (t.ediciones == 0) "Ninguna" else "${t.ediciones}, la última ${cuando(t.modificado)}")
        }
        Text("Se guarda una copia de la tipografía, los símbolos y la hoja: aunque los cambies después, este trabajo sigue igual.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 12.dp))
    }
}
