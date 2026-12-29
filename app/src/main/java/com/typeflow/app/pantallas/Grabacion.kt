package com.typeflow.app.pantallas

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.R
import com.typeflow.app.audio.Paquetes
import com.typeflow.app.audio.ServicioAudio
import com.typeflow.app.audio.TextoConTiempos
import com.typeflow.app.audio.Transcrita
import com.typeflow.app.datos.Audio
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.datos.plano
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Una grabación abierta: oírla, pasarla a texto, corregir ese texto y usarlo en los apuntes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PantallaAudio(id: Long) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val flujo = remember(id) { n.audios.observar(id) }
    val cargada by produceState<Pair<Boolean, Audio?>>(false to null, id) { flujo.collect { value = true to it } }
    val a = cargada.second?.takeIf { it.borrado == 0L }
    if (a == null) {
        Column(Modifier.fillMaxSize()) { Barra("Grabación", { nav.atras() }); if (cargada.first) Vacio("Esta grabación ya no existe", "Puede que esté en la papelera.", icono = Iconos.Microfono) }
        return
    }
    val trabajo by produceState<Trabajo?>(null, a.trabajoId) { value = if (a.trabajoId == 0L) null else n.trabajos.uno(a.trabajoId) }
    val haciendo by n.transcriptor.estado.collectAsState()
    val cola by n.transcriptor.cola.collectAsState()
    val ocupada = haciendo?.audio == id || cola.any { it.first == id }
    val dialogo = recordarOpcionesDeAudio().also { it.alEliminar = { nav.atras() } }
    var transcribir by rememberSaveable { mutableStateOf(false) }
    var insertar by rememberSaveable { mutableStateOf(false) }
    var borrarTexto by remember { mutableStateOf(false) }
    var hoja by remember { mutableStateOf<HojaDeTranscripcion?>(null) }
    val conTexto = a.texto.isNotBlank() && !ocupada
    val escribiendo = WindowInsets.isImeVisible

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra(a.nombre, { nav.atras() }, "Grabada ${cuando(a.creado)}") {
            Menu(dialogo.opciones(a) + listOfNotNull(
                if (conTexto) OpcionMenu("Volver a pasar a texto", Iconos.Transcribir) { transcribir = true } else null,
                if (conTexto) OpcionMenu("Quitar el texto", Iconos.Goma, peligro = true) { borrarTexto = true } else null
            ))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val ancha = maxWidth >= 760.dp
            @Composable fun arriba(m: Modifier) = Column(m) {
                trabajo?.let { t ->
                    Row(Modifier.padding(bottom = 6.dp).clickable(onClickLabel = "Abrir") { nav.abrir(t) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Iconos.Enlazar, null, Modifier.size(16.dp), tint = Tf.c.azul); Text("Acompaña a «${t.titulo}»", style = Tf.t.nota, color = Tf.c.azul, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                ReproductorCompleto(a) { hoja?.seguir = true }
            }
            @Composable fun texto(m: Modifier) = Box(m) {
                when {
                    ocupada -> EnCamino(a, Modifier.fillMaxSize())
                    a.texto.isBlank() -> SinTexto(a, Modifier.fillMaxSize()) { transcribir = true }
                    else -> Column(Modifier.fillMaxSize()) {
                        if (a.estado == Transcrita.A_MEDIAS) Mensaje("Este texto llega hasta la mitad: se interrumpió antes de terminar.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        if (a.estado == Transcrita.DUDOSA) Mensaje("Hubo partes que casi no se entendieron. Lo subrayado es lo más dudoso: tócalo, óyelo y corrígelo.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        EditorDeTexto(a, Modifier.weight(1f)) { hoja = it }
                    }
                }
            }
            if (ancha) Row(Modifier.fillMaxSize()) {
                arriba(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp))
                Box(Modifier.width(1.dp).fillMaxHeight().background(Tf.c.linea))
                texto(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                // al escribir con el teclado abierto, el espacio es para el texto
                AnimatedVisibility(!escribiendo) { arriba(Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) }
                Raya()
                texto(Modifier.weight(1f).fillMaxWidth())
            }
        }
        if (conTexto) {
            if (escribiendo) Row(Modifier.fillMaxWidth().background(Tf.c.superficie).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val e by n.reproductor.estado.collectAsState()
                BotonTexto("Oír desde aquí", { hoja?.editor?.momentoDelCursor()?.takeIf { it >= 0 }?.let { n.reproductor.tocar(a, (it - 400).coerceAtLeast(0)) } })
                Box(Modifier.weight(1f))
                BotonIcono(Iconos.Antes, "Repetir los últimos segundos", { n.reproductor.saltar(-4_000) })
                BotonIcono(if (e.suena) Iconos.Pausa else Iconos.Sonar, if (e.suena) "Pausar" else "Reproducir", { n.reproductor.alternar(a) }, tinte = Tf.c.azul)
            } else Pie {
                val c = LocalContext.current
                BotonLinea("Copiar", { copiar(c, a.texto); avisar("Texto copiado") }, Modifier.weight(0.8f), Iconos.Copiar)
                BotonLapiz("Usar en mis apuntes", { insertar = true }, Modifier.weight(1.5f), Iconos.Insertar)
            }
        }
    }
    dialogo.Dialogos()
    if (transcribir) PanelTranscribir(a) { transcribir = false }
    if (insertar) PanelInsertarTexto(a, trabajo) { insertar = false }
    if (borrarTexto) DialogoConfirmar("¿Quitar el texto?", "La grabación se conserva y puedes volver a pasarla a texto cuando quieras. Se pierden las correcciones que hiciste.", "Quitar", { borrarTexto = false; n.alcance.launch { n.audios.quitarTranscripcion(id) } }, { borrarTexto = false })
}

internal fun copiar(c: Context, t: String) = (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("TypeFlow", t))

/** El texto con los momentos al margen. Lo que se corrige se guarda solo; el sonido nunca cambia. */
@Composable
private fun EditorDeTexto(a: Audio, modifier: Modifier, alCrear: (HojaDeTranscripcion?) -> Unit) {
    val n = LocalNucleo.current
    val c = Tf.c
    val e by n.reproductor.estado.collectAsState()
    var vista by remember { mutableStateOf<HojaDeTranscripcion?>(null) }
    var pendiente by remember { mutableStateOf<TextoConTiempos?>(null) }
    val actual by rememberUpdatedState(a)
    fun guardar() { pendiente?.let { t -> pendiente = null; n.alcance.launch { n.audios.transcripcion(actual.id, t) } } }
    LaunchedEffect(pendiente) { if (pendiente != null) { delay(700); guardar() } }
    DisposableEffect(a.id) { onDispose { guardar(); alCrear(null) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { guardar() }
    LaunchedEffect(e.ms, e.suena, e.audio, vista) { vista?.editor?.enMomento(if (e.audio == a.id && (e.suena || e.ms > 0)) e.ms else -1) }
    AndroidView(
        factory = { x ->
            HojaDeTranscripcion(x, ResourcesCompat.getFont(x, R.font.fira_sans_regular)!!).also { h ->
                h.editor.contentDescription = "Texto de la grabación"
                h.editor.poner(TextoConTiempos.deJson(a.transcripcion))
                h.editor.alCambiar = { pendiente = it }
                h.editor.alTocarMomento = { ms -> h.seguir = true; n.reproductor.tocar(actual, ms) }
                vista = h; alCrear(h)
            }
        },
        modifier = modifier.fillMaxWidth().testTag("transcripcion"),
        update = { h -> h.editor.colores(c.texto.toArgb(), c.tenue.toArgb(), c.azul.toArgb(), c.lapiz.copy(alpha = 0.42f).toArgb(), c.goma.copy(alpha = 0.75f).toArgb()) }
    )
}

@Composable
private fun SinTexto(a: Audio, modifier: Modifier, onTranscribir: () -> Unit) {
    val n = LocalNucleo.current
    val d by n.paquetes.descarga.collectAsState()
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val x = d
            if (x != null) { EstadoDeDescarga(x); return@Column }
            Text(if (a.estado == Transcrita.NADA) "No se entendió nada que se pueda escribir" else "Lee lo que se dijo", style = Tf.t.seccion, color = Tf.c.texto, textAlign = TextAlign.Center)
            Text(
                if (a.estado == Transcrita.NADA) "La grabación se escuchó completa. Puede que nadie hablara, que se oiga muy lejos o que esté en otro idioma. La grabación sigue aquí."
                else "TypeFlow escucha la grabación dentro de tu teléfono y la convierte en un texto que puedes corregir y llevar a tus apuntes.",
                style = Tf.t.cuerpo, color = Tf.c.suave, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp)
            )
            BotonLapiz(if (a.estado == Transcrita.NADA) "Probar otra vez" else "Transcribir", onTranscribir, Modifier.testTag("transcribir"), Iconos.Transcribir)
        }
    }
}

@Composable
private fun EstadoDeDescarga(d: Paquetes.Descarga) {
    val n = LocalNucleo.current
    Text(if (d.revisando) "Revisando el paquete" else "Descargando el paquete de ${n.paquetes.uno(d.id)?.nombre?.lowercase() ?: "voz"}", style = Tf.t.seccion, color = Tf.c.texto, textAlign = TextAlign.Center)
    if (d.total > 0) {
        Progreso(d.hecho / d.total.toFloat(), Modifier.fillMaxWidth().padding(top = 16.dp))
        Text("${d.hecho / 1_000_000} de ${d.total / 1_000_000} MB. Solo hace falta esta vez.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 8.dp))
    }
    if (!d.revisando) BotonTexto("Cancelar", { n.paquetes.cancelar() }, Modifier.padding(top = 8.dp))
}

/** Mientras se transcribe: cuánto falta y lo que se lleva entendido, que va creciendo. */
@Composable
private fun EnCamino(a: Audio, modifier: Modifier) {
    val n = LocalNucleo.current
    val e by n.transcriptor.estado.collectAsState()
    val x = e?.takeIf { it.audio == a.id }
    val c = Tf.c
    Column(modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp).testTag("transcribiendo")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (x == null) "En espera de que termine otra" else "Escuchando la grabación", style = Tf.t.fuerte, color = c.texto)
                    if (x != null) Text(if (x.falta > 0) "Faltan unos ${ServicioAudio.falta(x.falta)}. Puedes salir de aquí: sigue solo." else "Todo ocurre en tu teléfono.", style = Tf.t.nota, color = c.suave)
                }
                BotonTexto("Detener", { n.transcriptor.cancelar(a.id) })
            }
            if (x != null) Progreso(x.hecho, Modifier.fillMaxWidth().padding(top = 10.dp))
        }
        if (x != null && x.texto.texto.isNotBlank()) AndroidView(
            factory = { k -> HojaDeTranscripcion(k, ResourcesCompat.getFont(k, R.font.fira_sans_regular)!!).also { h -> h.editor.isFocusable = false; h.editor.isFocusableInTouchMode = false; h.editor.alTocarMomento = { ms -> n.reproductor.tocar(a, ms) } } },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            update = { h -> h.editor.colores(c.texto.toArgb(), c.tenue.toArgb(), c.azul.toArgb(), c.lapiz.copy(alpha = 0.42f).toArgb(), c.goma.copy(alpha = 0.75f).toArgb()); h.editor.poner(x.texto) }
        )
    }
}

/** En qué idioma está la grabación y, si falta su paquete, qué se va a bajar, cuánto pesa y de dónde viene. */
@Composable
internal fun PanelTranscribir(a: Audio, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val listos by n.paquetes.listos.collectAsState()
    var idioma by rememberSaveable { mutableStateOf(n.audios.idioma) }
    val p = n.paquetes.uno(idioma) ?: n.paquetes.todos.first()
    val seguir = a.estado == Transcrita.A_MEDIAS && a.idioma == idioma && a.texto.isNotBlank()
    val traer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { onCerrar(); n.alcance.launch { runCatching { n.paquetes.importar(u) }.onSuccess { n.transcriptor.empezar(a, it.id) }.onFailure { avisar(mensajeDe(it, "No se pudo usar ese archivo.")) } } }
    }
    val contexto = LocalContext.current.applicationContext
    fun empezar(continuar: Boolean) { onCerrar(); n.transcriptor.empezar(a, p.id, continuar); ServicioAudio.acompanar(contexto) }
    Panel("Pasar a texto", onCerrar) {
        Subtitulo("¿En qué idioma hablan?", Modifier.padding(bottom = 6.dp))
        Grupo {
            n.paquetes.todos.forEachIndexed { i, x ->
                if (i > 0) Raya()
                Fila(x.nombre, { idioma = x.id }, detalle = if (x.id in listos) "Listo para usarse sin Internet" else "Se baja una vez, ${x.megas} MB", elegida = x.id == p.id)
            }
        }
        if (p.id in listos) {
            Text("La grabación no sale de tu teléfono. Con ruido de fondo o si se habla lejos del micrófono puede haber errores: después puedes corregir todo.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(vertical = 14.dp))
            if (a.texto.isNotBlank() && !seguir) Text("El texto que ya tiene se cambia por el nuevo.", style = Tf.t.nota, color = Tf.c.goma, modifier = Modifier.padding(bottom = 12.dp))
            if (seguir) { BotonLapiz("Continuar donde se quedó", { empezar(true) }, Modifier.fillMaxWidth(), Iconos.Transcribir); BotonTexto("Empezar de nuevo", { empezar(false) }, Modifier.fillMaxWidth()) }
            else BotonLapiz("Transcribir", { empezar(false) }, Modifier.fillMaxWidth().testTag("empezar_transcripcion"), Iconos.Transcribir)
            BotonTexto("Quitar el paquete de ${p.nombre.lowercase()} (${p.megas} MB)", { n.paquetes.quitar(p.id) }, Modifier.fillMaxWidth(), peligro = true)
        } else {
            val red = remember(idioma) { n.paquetes.red() }
            Text(
                "Para entender ${p.nombre.lowercase()} hace falta un paquete de ${p.megas} MB. Se baja una sola vez de Hugging Face, un sitio público de modelos; después funciona sin Internet y tus grabaciones nunca salen del teléfono." +
                    when (red) { Paquetes.Red.Medida -> " Ahora mismo usas datos móviles."; Paquetes.Red.No -> " Ahora mismo no hay conexión."; else -> "" },
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(vertical = 14.dp)
            )
            BotonLapiz("Descargar y transcribir", {
                onCerrar()
                n.paquetes.bajar(p.id) { e -> if (e == null) { n.transcriptor.empezar(a, p.id); ServicioAudio.acompanar(contexto) } else avisar(e) }
                ServicioAudio.acompanar(contexto)
            }, Modifier.fillMaxWidth(), Iconos.Descargar, habilitado = red != Paquetes.Red.No)
            BotonTexto("Ya tengo el archivo", { traer.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth())
        }
    }
}

/** A dónde llevar el texto. La grabación se queda donde está. */
@Composable
private fun PanelInsertarTexto(a: Audio, trabajo: Trabajo?, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    var elegir by remember { mutableStateOf(false) }
    if (elegir) {
        ElegirTrabajo("¿En qué nota?", { onCerrar() }, soloNotas = true) { t -> onCerrar(); t?.let { nav.ir(Pantalla.Nota, it.id.toString(), "audio:${a.id}") } }
        return
    }
    Panel("Usar en mis apuntes", onCerrar) {
        Grupo {
            if (trabajo?.tipo == Tipo.NOTA) { Fila("Insertar en «${trabajo.titulo}»", { onCerrar(); nav.ir(Pantalla.Nota, trabajo.id.toString(), "audio:${a.id}") }, icono = Iconos.Insertar, detalle = "La nota a la que acompaña"); Raya() }
            Fila("Insertar en una nota", { elegir = true }, icono = Iconos.Nota, detalle = "Queda como texto que puedes editar y mover")
            Raya()
            Fila("Nota nueva", {
                onCerrar()
                n.alcance.launch { runCatching { n.trabajos.crearNota(titulo = a.nombre) }.onSuccess { t -> if (a.trabajoId == 0L) n.audios.asociar(a.id, t.id); nav.ir(Pantalla.Nota, t.id.toString(), "audio:${a.id}") }.onFailure { avisar(mensajeDe(it, "No se pudo crear la nota.")) } }
            }, icono = Iconos.PaginaNueva, detalle = "Con el nombre de la grabación")
            Raya()
            Fila("Documento con mi letra", { onCerrar(); nav.ir(Pantalla.CrearTexto, "audio:${a.id}") }, icono = Iconos.Texto, detalle = "Se abre como texto nuevo, listo para escribirse a mano")
        }
        Text("La grabación y su texto original siguen en Audio.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 12.dp))
    }
}

/** Elegir una nota, libreta o documento. Con [quitar], también se puede no elegir ninguno. */
@Composable
internal fun ElegirTrabajo(titulo: String, onCerrar: () -> Unit, soloNotas: Boolean = false, quitar: String? = null, onElegir: (Trabajo?) -> Unit) {
    val n = LocalNucleo.current
    val todos by n.trabajos.todos.collectAsState(null)
    val carpetas by n.biblioteca.carpetas.collectAsState(emptyList())
    var busca by rememberSaveable { mutableStateOf("") }
    Panel(titulo, onCerrar) {
        val l = todos?.filter { !soloNotas || it.tipo == Tipo.NOTA } ?: return@Panel
        if (l.size > 6) Buscador(busca, { busca = it }, "Buscar por nombre", Modifier.padding(bottom = 8.dp))
        val f = busca.trim().plano()
        val visibles = l.filter { f.isEmpty() || f in it.titulo.plano() }.sortedByDescending { maxOf(it.abierto, it.modificado) }
        if (visibles.isEmpty()) Text(if (l.isEmpty()) "Todavía no hay ninguna." else "Ninguna se llama así.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(vertical = 18.dp))
        Grupo {
            quitar?.let { q -> Fila(q, { onElegir(null) }, icono = Iconos.Cerrar); if (visibles.isNotEmpty()) Raya() }
            visibles.take(60).forEachIndexed { i, t ->
                if (i > 0) Raya()
                Fila(t.titulo, { onElegir(t) }, icono = if (t.esLibreta) Iconos.Libreta else if (t.tipo == Tipo.NOTA) Iconos.Nota else if (t.tipo == Tipo.CALCULO) Iconos.Calculo else Iconos.Texto, detalle = (com.typeflow.app.datos.Arbol.ruta(carpetas, t.lugar).lastOrNull()?.nombre?.let { "$it, " } ?: "") + cuando(t.modificado))
            }
        }
    }
}

/** Qué se lleva: el sonido, el texto o los dos. Un PDF no puede sonar, así que ahí no se ofrece. */
@Composable
internal fun PanelExportarAudio(a: Audio, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    fun hacer(mal: String, f: suspend () -> String?) { onCerrar(); n.alcance.launch { runCatching { f() }.onSuccess { m -> m?.let(avisar) }.onFailure { android.util.Log.e("TypeflowExportar", mal, it); avisar(mensajeDe(it, mal)) } } }
    fun lanzar(i: Intent): String? = try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null } catch (e: ActivityNotFoundException) { "No hay ninguna app para compartir." }
    val texto = a.texto.isNotBlank()
    Panel("Exportar «${a.nombre}»", onCerrar) {
        Subtitulo("El sonido", Modifier.padding(bottom = 6.dp))
        Grupo {
            Fila("Guardar el audio", { hacer("No se pudo guardar el audio.") { n.exportar.guardarAudio(a, n.audios.archivo(a)); "Audio guardado en Descargas/Typeflow" } }, icono = Iconos.Descargar, detalle = "M4A, con su calidad original")
            Raya()
            Fila("Compartir el audio", { hacer("No se pudo compartir.") { lanzar(n.exportar.compartirAudio(a, n.audios.archivo(a))) } }, icono = Iconos.Compartir)
        }
        if (texto) {
            Subtitulo("El texto", Modifier.padding(top = 16.dp, bottom = 6.dp))
            Grupo {
                Fila("Guardar el texto", { hacer("No se pudo guardar el texto.") { n.exportar.guardarTexto(a.nombre, "txt", a.texto); "Texto guardado en Descargas/Typeflow" } }, icono = Iconos.Texto, detalle = "TXT, solo lo que se dijo")
                Raya()
                Fila("Con el momento de cada párrafo", { hacer("No se pudo guardar el texto.") { n.exportar.guardarTexto(a.nombre, "txt", TextoConTiempos.deJson(a.transcripcion).conMomentos()); "Texto guardado en Descargas/Typeflow" } }, icono = Iconos.Reciente, detalle = "TXT")
                Raya()
                Fila("Subtítulos", { hacer("No se pudieron guardar.") { n.exportar.guardarTexto(a.nombre, "srt", TextoConTiempos.deJson(a.transcripcion).srt(a.duracion)); "Subtítulos guardados en Descargas/Typeflow" } }, icono = Iconos.Transcribir, detalle = "SRT, para un video")
                Raya()
                Fila("Compartir el texto", { hacer("No se pudo compartir.") { lanzar(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, a.nombre).putExtra(Intent.EXTRA_TEXT, a.texto), "Compartir «${a.nombre}»")) } }, icono = Iconos.Compartir)
            }
            Subtitulo("Los dos juntos", Modifier.padding(top = 16.dp, bottom = 6.dp))
            Grupo { Fila("Guardar audio y texto", { hacer("No se pudo guardar.") { n.exportar.guardarAudioYTexto(a, n.audios.archivo(a), TextoConTiempos.deJson(a.transcripcion)); "ZIP guardado en Descargas/Typeflow" } }, icono = Iconos.Trabajos, detalle = "ZIP con el M4A, el TXT y los subtítulos") }
        }
    }
}
