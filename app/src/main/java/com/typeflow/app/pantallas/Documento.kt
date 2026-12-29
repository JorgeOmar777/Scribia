package com.typeflow.app.pantallas

import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Formato
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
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
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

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
    LaunchedEffect(id) { n.trabajos.abierto(id) }
    val paginas = rememberPagerState { t.paginas }
    Column(Modifier.fillMaxSize()) {
        Barra(t.titulo, { nav.atras() }, if (t.paginas == 1) "1 página" else "Página ${paginas.currentPage + 1} de ${t.paginas}") {
            Menu(
                listOf(
                    OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true },
                    OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.trabajos.duplicar(id)?.let { avisar("Se guardó una copia"); nav.reemplazar(Pantalla.Documento, it.toString()) } } },
                    OpcionMenu("Usar el texto en uno nuevo", Iconos.Texto) { nav.ir(if (t.tipo == Tipo.CALCULO) Pantalla.CrearCalculo else Pantalla.CrearTexto, "trabajo:$id") },
                    OpcionMenu("Datos del trabajo", Iconos.Info) { datos = true },
                    OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = true }
                )
            )
        }
        aviso?.let { Mensaje(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { aviso = null; n.generador.olvidarAviso(id) } }
        VisorPaginas(n.trabajos.paginas(t), t.modificado, paginas, Modifier.weight(1f).fillMaxWidth().background(Tf.c.hundido))
        Pie {
            BotonLinea("Exportar", { exportar = true }, Modifier.weight(1f), Iconos.Compartir)
            BotonLapiz("Editar", { nav.ir(Pantalla.Editor, id.toString(), paginas.currentPage.toString()) }, Modifier.weight(1f), Iconos.Editar)
        }
    }
    if (exportar) PanelExportar(t, paginas.currentPage) { exportar = false }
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

/** Páginas que se pasan con el dedo y se acercan con dos (o con doble toque). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VisorPaginas(archivos: List<File>, version: Any, estado: PagerState, modifier: Modifier = Modifier) {
    var ampliada by remember { mutableStateOf(false) }
    HorizontalPager(estado, modifier.testTag("paginas"), userScrollEnabled = !ampliada, beyondViewportPageCount = 1) { i ->
        archivos.getOrNull(i)?.let { f -> HojaAmpliable(f, version, activa = i == estado.currentPage) { ampliada = it } }
    }
}

@Composable
private fun HojaAmpliable(f: File, version: Any, activa: Boolean, onAmpliada: (Boolean) -> Unit) {
    val n = LocalNucleo.current
    // en pantalla basta la mitad de resolución; al acercar se carga la página completa
    var fina by remember(f, version) { mutableStateOf(false) }
    val b by produceState<android.graphics.Bitmap?>(null, f, version, fina) { value = n.pagina(f, version, if (fina) 1 else 2) ?: value }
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
        if (im == null) CircularProgressIndicator(Modifier.size(26.dp), color = Tf.c.suave, strokeWidth = 2.dp)
        else Image(
            im.asImageBitmap(), "Página escrita a mano", contentScale = ContentScale.Fit,
            modifier = Modifier.padding(14.dp).aspectRatio(im.width / im.height.toFloat()).graphicsLayer { scaleX = escala; scaleY = escala; translationX = mov.x; translationY = mov.y }.shadow(3.dp)
        )
    }
}

internal suspend fun Nucleo.pagina(f: File, version: Any?, reducir: Int): android.graphics.Bitmap? = imagen("pagina|${f.path}|$version|$reducir") {
    withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = reducir }) }
}

// ---------------------------------------------------------------- exportar
@Composable
internal fun PanelExportar(t: Trabajo, pagina: Int, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val alta by n.ajustes.altaDefinicion.collectAsState()
    var ocupado by remember { mutableStateOf<String?>(null) }
    // corre fuera de la pantalla: cerrar el panel no deja una exportación a medias
    fun hacer(que: String, f: suspend () -> String?) {
        if (ocupado != null) return
        ocupado = que
        n.alcance.launch {
            val r = runCatching { f() }
            ocupado = null
            r.onSuccess { m -> onCerrar(); m?.let(avisar) }.onFailure { android.util.Log.e("TypeflowExportar", que, it); onCerrar(); avisar(mensajeDe(it, "No se pudo exportar. Revisa que haya espacio libre.")) }
        }
    }
    fun compartir(pdf: Boolean) = hacer(if (pdf) "Preparando el PDF" else "Preparando las imágenes") {
        val i = n.exportar.compartir(t, pdf, alta)
        try { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); null } catch (e: ActivityNotFoundException) { "No hay ninguna app para compartir." }
    }
    Panel("Exportar", onCerrar) {
        ocupado?.let {
            Row(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Tf.c.texto, strokeWidth = 2.dp)
                Text(it, style = Tf.t.cuerpo, color = Tf.c.texto, modifier = Modifier.padding(start = 14.dp))
            }
            return@Panel
        }
        Grupo {
            Fila(if (t.paginas > 1) "Guardar todas las páginas" else "Guardar imagen", { hacer("Guardando en tu galería") { val k = n.exportar.guardarPng(t, (0 until t.paginas).toList(), alta); if (k == 1) "Imagen guardada en Imágenes/Typeflow" else "$k imágenes guardadas en Imágenes/Typeflow" } }, icono = Iconos.Galeria, detalle = "PNG en tu galería")
            if (t.paginas > 1) {
                Raya()
                Fila("Guardar solo la página ${pagina + 1}", { hacer("Guardando en tu galería") { n.exportar.guardarPng(t, listOf(pagina), alta); "Página ${pagina + 1} guardada en Imágenes/Typeflow" } }, icono = Iconos.Pagina, detalle = "PNG en tu galería")
            }
            Raya()
            Fila("Guardar PDF", { hacer("Armando el PDF") { n.exportar.guardarPdf(t); "PDF guardado en Descargas/Typeflow" } }, icono = Iconos.Descargar, detalle = "Un solo archivo en Descargas")
            Raya()
            Fila("Guardar ZIP", { hacer("Armando el ZIP") { n.exportar.guardarZip(t, alta); "ZIP guardado en Descargas/Typeflow" } }, icono = Iconos.Trabajos, detalle = "Todas las páginas en PNG, en Descargas")
        }
        Grupo(Modifier.padding(top = 14.dp)) {
            Fila("Compartir PDF", { compartir(true) }, icono = Iconos.Compartir)
            Raya()
            Fila("Compartir imágenes", { compartir(false) }, icono = Iconos.Compartir)
        }
        Grupo(Modifier.padding(top = 14.dp)) { Interruptor("Imágenes en alta definición", alta, { n.ajustes.elegirAlta(it) }, detalle = "300 puntos por pulgada; tarda un poco más") }
    }
}

/** Con qué se hizo el documento. Es lo que se conserva al abrirlo y al agregarle algo. */
@Composable
private fun PanelDatos(t: Trabajo, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val mate = remember(t.mate) { runCatching { JSONObject(t.mate) }.getOrDefault(JSONObject()) }
    val geo = remember(t.margenes) { runCatching { JSONObject(t.margenes) }.getOrDefault(JSONObject()) }
    fun mm(k: String) = Math.round(geo.optDouble(k, 0.0) * 215.9 / 1700)
    Panel("Datos del trabajo", onCerrar) {
        Grupo {
            Fila("Tipografía", null, dato = t.tipografia + if (t.perfil == "cursiva") ", cursiva" else ", molde")
            Raya()
            Fila("Lápiz o tinta", null, dato = nombreTinta(n.tinta(t.tinta)))
            Raya()
            Fila("Hoja", null, dato = t.fondo)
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
