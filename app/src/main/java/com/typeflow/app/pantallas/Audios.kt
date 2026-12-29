package com.typeflow.app.pantallas

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.audio.Grabadora
import com.typeflow.app.audio.Onda
import com.typeflow.app.audio.ServicioAudio
import com.typeflow.app.audio.Transcrita
import com.typeflow.app.audio.reloj
import com.typeflow.app.datos.Audio
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.fragmento
import com.typeflow.app.datos.plano
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.nota.LienzoNota
import com.typeflow.app.nota.MarcaDeAudio
import com.typeflow.app.nota.SesionNota
import com.typeflow.app.ui.Avisador
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.ConMargenes
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- grabar
/**
 * Lo que hay que llamar para grabar: pide el permiso si hace falta y empieza. Solo lo hace un botón que la persona toca.
 * El primer dato es la nota a la que acompaña y el segundo, su hoja.
 */
@Composable
internal fun recordarGrabar(): (Long, String) -> Unit {
    val n = LocalNucleo.current
    val contexto = LocalContext.current
    val avisar = LocalAvisar.current
    var para by remember { mutableStateOf(0L to "") }
    var negado by remember { mutableStateOf(false) }
    fun hay(p: String) = ContextCompat.checkSelfPermission(contexto, p) == PackageManager.PERMISSION_GRANTED
    fun empezar() {
        n.alcance.launch {
            runCatching {
                n.reproductor.pausar()
                n.grabadora.empezar(n.audios.nombreNuevo(), para.first, para.second)
                ServicioAudio.acompanar(contexto.applicationContext)
            }.onFailure { avisar(mensajeDe(it, "No se pudo empezar a grabar.")) }
        }
    }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (hay(Manifest.permission.RECORD_AUDIO)) empezar() else negado = true }
    if (negado) DialogoConfirmar("TypeFlow necesita el micrófono", "Sin ese permiso no se puede grabar. Se activa en los ajustes de la app, en Permisos.", "Abrir ajustes", {
        negado = false
        runCatching { contexto.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", contexto.packageName, null))) }
    }, { negado = false })
    return { trabajo, hoja ->
        para = trabajo to hoja
        val faltan = buildList {
            if (!hay(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            // para ver que se está grabando aunque se cambie de app
            if (Build.VERSION.SDK_INT >= 33 && !hay(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (faltan.isEmpty() || (Manifest.permission.RECORD_AUDIO !in faltan && n.ajustes.dato("aviso_pedido", "") == "si")) empezar()
        else { n.ajustes.guardarDato("aviso_pedido", "si"); pedir.launch(faltan.toTypedArray()) }
    }
}

/** El punto rojo que dice que el micrófono está abierto. Late mientras graba; en pausa se queda quieto y sin color. */
@Composable
internal fun PuntoGrabando(grabando: Boolean, lado: Dp = 11.dp) {
    val k = if (grabando && !LocalSinAnimacion.current) rememberInfiniteTransition(label = "grabando").animateFloat(1f, 0.35f, infiniteRepeatable(tween(760), RepeatMode.Reverse), label = "late").value else 1f
    val c by animateColorAsState(if (grabando) Tf.c.goma else Tf.c.tenue, tween(200), label = "punto")
    Box(Modifier.size(lado).graphicsLayer { alpha = k }.clip(CircleShape).background(c))
}

internal fun Grabadora.Estado.nombreDeFase() = when (fase) { Grabadora.Fase.Grabando -> "Grabando"; Grabadora.Fase.Pausada -> "En pausa"; Grabadora.Fase.Guardando -> "Guardando"; else -> "Detenida" }

/** La grabación en curso: qué está haciendo, cuánto lleva, qué se oye, y cómo pausarla o terminarla. */
@Composable
internal fun PanelGrabando(modifier: Modifier = Modifier) {
    val n = LocalNucleo.current
    val e by n.grabadora.estado.collectAsState()
    val onda by n.grabadora.onda.collectAsState()
    val c = Tf.c
    Column(modifier.fillMaxWidth().testTag("grabando")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PuntoGrabando(e.fase == Grabadora.Fase.Grabando)
            Text(e.nombreDeFase(), style = Tf.t.fuerte, color = if (e.fase == Grabadora.Fase.Grabando) c.goma else c.suave, modifier = Modifier.weight(1f).padding(start = 9.dp))
            Text(reloj(e.ms), style = Tf.t.titulo, color = c.texto, modifier = Modifier.testTag("tiempo_grabacion"))
        }
        OndaEnVivo(onda, e.fase == Grabadora.Fase.Grabando, Modifier.fillMaxWidth().height(54.dp).padding(vertical = 6.dp))
        if (e.callada) Text("Otra app está usando el micrófono: por ahora no se oye nada.", style = Tf.t.nota, color = c.goma, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (e.fase == Grabadora.Fase.Pausada) BotonLinea("Continuar", { n.grabadora.seguir() }, Modifier.weight(1f), Iconos.Microfono)
            else BotonLinea("Pausar", { n.grabadora.pausar() }, Modifier.weight(1f), Iconos.Pausa, habilitado = e.activa)
            BotonLapiz("Detener", { n.grabadora.terminar() }, Modifier.weight(1f), Iconos.Parar, habilitado = e.activa, ocupado = e.fase == Grabadora.Fase.Guardando)
        }
    }
}

@Composable
private fun OndaEnVivo(onda: FloatArray, viva: Boolean, modifier: Modifier) {
    val color by animateColorAsState(if (viva) Tf.c.goma else Tf.c.tenue, tween(200), label = "onda")
    Canvas(modifier.semantics { contentDescription = "Volumen de lo que se está grabando" }) {
        val paso = size.width / Grabadora.VISTA; val g = paso * 0.56f
        for (i in onda.indices) {
            val x = size.width - (onda.size - i) * paso; val h = (onda[i] * size.height).coerceAtLeast(g)
            drawRoundRect(color.copy(alpha = 0.35f + 0.65f * i / Grabadora.VISTA), Offset(x, (size.height - h) / 2), Size(g, h), CornerRadius(g / 2))
        }
    }
}

/** Franja que acompaña a cualquier pantalla mientras se graba: nunca se graba sin que se vea. */
@Composable
internal fun FranjaGrabando(onAbrir: () -> Unit) {
    val n = LocalNucleo.current
    val e by n.grabadora.estado.collectAsState()
    val c = Tf.c
    Row(Modifier.fillMaxWidth().background(c.superficie).clickable(onClickLabel = "Ver la grabación", onClick = onAbrir).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PuntoGrabando(e.fase == Grabadora.Fase.Grabando, 10.dp)
        Text(e.nombreDeFase(), style = Tf.t.etiqueta, color = if (e.fase == Grabadora.Fase.Grabando) c.goma else c.suave, modifier = Modifier.padding(start = 8.dp))
        Text(reloj(e.ms), style = Tf.t.etiqueta, color = c.texto, modifier = Modifier.weight(1f).padding(start = 8.dp))
        if (e.fase == Grabadora.Fase.Pausada) BotonIcono(Iconos.Microfono, "Continuar la grabación", { n.grabadora.seguir() }, Modifier.height(42.dp)) else BotonIcono(Iconos.Pausa, "Pausar la grabación", { n.grabadora.pausar() }, Modifier.height(42.dp), habilitado = e.activa)
        BotonIcono(Iconos.Parar, "Detener la grabación", { n.grabadora.terminar() }, Modifier.height(42.dp), habilitado = e.activa, tinte = c.goma)
    }
}

// ---------------------------------------------------------------- onda y reproductor
/** El contorno de la grabación. Lo ya oído va en azul; al tocar o arrastrar se va a ese momento. */
@Composable
internal fun OndaDeAudio(a: Audio, fraccion: Float, onIr: ((Float) -> Unit)?, modifier: Modifier) {
    val n = LocalNucleo.current
    val c = Tf.c
    val barras by produceState<FloatArray?>(null, a.archivo) { value = withContext(Dispatchers.IO) { runCatching { Onda.barras(n.audios.onda(a.archivo), 90) }.getOrNull() } }
    val ir by rememberUpdatedState(onIr)
    var llevando by remember { mutableFloatStateOf(-1f) }
    val aqui = if (llevando >= 0) llevando else fraccion
    Canvas(
        modifier.then(if (onIr == null) Modifier else Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                fun f(x: Float) = (x / size.width).coerceIn(0f, 1f)
                llevando = f(d.position.x)
                drag(d.id) { it.consume(); llevando = f(it.position.x) }
                ir?.invoke(llevando); llevando = -1f
            }
        }).semantics { contentDescription = "Avance de la grabación"; progressBarRangeInfo = ProgressBarRangeInfo(aqui, 0f..1f); if (onIr != null) setProgress { ir?.invoke(it); true } }
    ) {
        val b = barras
        val g = 3.dp.toPx(); val m = size.height / 2
        if (b == null) { drawRoundRect(c.linea, Offset(0f, m - g / 2), Size(size.width, g), CornerRadius(g)); drawRoundRect(c.azul, Offset(0f, m - g / 2), Size(size.width * aqui, g), CornerRadius(g)) }
        else {
            val paso = size.width / b.size; val w = paso * 0.58f
            for (i in b.indices) { val h = (b[i] * size.height * 0.94f).coerceAtLeast(w); drawRoundRect(if ((i + 0.5f) / b.size <= aqui) c.azul else c.tenue.copy(alpha = 0.55f), Offset(i * paso, m - h / 2), Size(w, h), CornerRadius(w / 2)) }
        }
        if (onIr != null) { val x = size.width * aqui; drawCircle(c.azul, 6.dp.toPx(), Offset(x, m)); drawCircle(c.superficie, 2.4.dp.toPx(), Offset(x, m)) }
    }
}

@Composable
internal fun BotonSonar(suena: Boolean, onClick: () -> Unit, lado: Dp = 44.dp, nombre: String = "") {
    Box(Modifier.size(lado).clip(CircleShape).background(Tf.c.azulTinte).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = (if (suena) "Pausar" else "Reproducir") + if (nombre.isEmpty()) "" else " $nombre" }, contentAlignment = Alignment.Center) {
        AnimatedContent(suena, label = "sonar", transitionSpec = { fadeIn(tween(110)) togetherWith fadeOut(tween(80)) }) { Icon(if (it) Iconos.Pausa else Iconos.Sonar, null, Modifier.size(lado * 0.52f), tint = Tf.c.azul) }
    }
}

/** Reproductor completo: onda, tiempos, saltos de diez segundos, velocidad y volumen. */
@Composable
internal fun ReproductorCompleto(a: Audio, modifier: Modifier = Modifier, onIr: () -> Unit = {}) {
    val n = LocalNucleo.current
    val e by n.reproductor.estado.collectAsState()
    val aqui = e.audio == a.id
    val ms = if (aqui) e.ms else 0L
    val total = if (aqui && e.total > 0) e.total else a.duracion
    val c = Tf.c
    Column(modifier) {
        OndaDeAudio(a, if (total > 0) ms / total.toFloat() else 0f, { f -> if (aqui) n.reproductor.irA((f * total).toLong()) else n.reproductor.tocar(a, (f * total).toLong()); onIr() }, Modifier.fillMaxWidth().height(58.dp).testTag("onda"))
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(reloj(ms), style = Tf.t.nota, color = c.texto, modifier = Modifier.weight(1f).testTag("tiempo_oido"))
            AnimatedVisibility(aqui && ms > 0, enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
                Icon(Iconos.Parar, "Detener y volver al principio", Modifier.clip(CircleShape).clickable(role = Role.Button) { n.reproductor.detener() }.padding(9.dp).size(20.dp), tint = c.suave)
            }
            Text(reloj(total), style = Tf.t.nota, color = c.suave, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            var velocidades by remember { mutableStateOf(false) }
            Box(Modifier.width(56.dp)) {
                Text(rotulo(e.velocidad), style = Tf.t.etiqueta, color = c.azul, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { velocidades = true }.semantics { contentDescription = "Velocidad, ${rotulo(e.velocidad)}" }.padding(horizontal = 10.dp, vertical = 12.dp))
                DropdownMenu(velocidades, { velocidades = false }, containerColor = c.superficie, shape = RoundedCornerShape(12.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v -> Text(rotulo(v), style = Tf.t.fuerte, color = if (v == e.velocidad) c.azul else c.texto, modifier = Modifier.width(120.dp).clickable { velocidades = false; n.reproductor.velocidad(v) }.padding(horizontal = 18.dp, vertical = 10.dp)) }
                }
            }
            Salto(Iconos.Antes, "Retroceder 10 segundos") { if (aqui) n.reproductor.saltar(-10_000) }
            BotonSonar(aqui && e.suena, { onIr(); n.reproductor.alternar(a) }, 60.dp)
            Salto(Iconos.Despues, "Avanzar 10 segundos") { if (aqui) n.reproductor.saltar(10_000) }
            var volumen by remember { mutableStateOf(false) }
            Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
                BotonIcono(Iconos.Volumen, "Volumen", { volumen = true })
                DropdownMenu(volumen, { volumen = false }, containerColor = c.superficie, shape = RoundedCornerShape(12.dp)) {
                    Deslizador("Volumen", e.volumen, 0f..1f, "${(e.volumen * 100).toInt()} %", { n.reproductor.volumen(it) }, Modifier.width(240.dp).padding(horizontal = 18.dp, vertical = 6.dp))
                }
            }
        }
    }
}
private fun rotulo(v: Float) = (if (v % 1f == 0f) v.toInt().toString() else v.toString().trimEnd('0')) + "×"

@Composable
private fun Salto(icono: ImageVector, nombre: String, onClick: () -> Unit) = Box(Modifier.size(50.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = nombre }, contentAlignment = Alignment.Center) {
    Icon(icono, null, Modifier.size(31.dp), tint = Tf.c.texto); Text("10", style = Tf.t.pie.copy(fontSize = Tf.t.pie.fontSize * 0.72f), color = Tf.c.texto, modifier = Modifier.padding(top = 5.dp))
}

// ---------------------------------------------------------------- lista
/** Qué se puede decir de una grabación en un renglón: cuánto dura, cuándo se hizo y si ya tiene texto. */
@Composable
internal fun detalleDe(a: Audio): String {
    val n = LocalNucleo.current
    val t by n.transcriptor.estado.collectAsState()
    val cola by n.transcriptor.cola.collectAsState()
    val x = t?.takeIf { it.audio == a.id }
    val estado = when {
        x != null -> ", pasando a texto ${(x.hecho * 100).toInt()} %"
        cola.any { it.first == a.id } -> ", en espera para pasar a texto"
        a.estado == Transcrita.LISTA || a.estado == Transcrita.DUDOSA -> ", con texto"
        a.estado == Transcrita.A_MEDIAS -> ", texto a medias"
        else -> ""
    }
    return "${reloj(a.duracion)}, ${cuando(a.creado)}$estado"
}

@Composable
internal fun FilaDeAudio(a: Audio, onAbrir: () -> Unit, modifier: Modifier = Modifier, junto: String? = null, buscado: String = "", opciones: List<OpcionMenu> = emptyList()) {
    val n = LocalNucleo.current
    val e by n.reproductor.estado.collectAsState()
    val aqui = e.audio == a.id
    val c = Tf.c
    Column(modifier.fillMaxWidth().clickable(onClickLabel = "Abrir", onClick = onAbrir)) {
        Row(Modifier.padding(start = 4.dp, top = 10.dp, bottom = if (aqui) 2.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonSonar(aqui && e.suena, { n.reproductor.alternar(a) }, nombre = a.nombre)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.nombre, style = Tf.t.fuerte, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (a.favorito) Icon(Iconos.EstrellaLlena, "Favorita", Modifier.padding(start = 6.dp).size(15.dp), tint = c.lapiz)
                }
                Text(detalleDe(a), style = Tf.t.nota, color = c.suave, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (junto != null) Text(junto, style = Tf.t.nota, color = c.azul, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (buscado.isNotBlank()) fragmento(a.texto, buscado)?.let { Text(it, style = Tf.t.nota, color = c.texto, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (opciones.isNotEmpty()) Menu(opciones, descripcion = "Opciones de ${a.nombre}")
        }
        AnimatedVisibility(aqui, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(start = 62.dp, end = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(reloj(e.ms), style = Tf.t.pie, color = c.azul, modifier = Modifier.width(42.dp))
                OndaDeAudio(a, if (e.total > 0) e.ms / e.total.toFloat() else 0f, { f -> n.reproductor.irA((f * e.total).toLong()) }, Modifier.weight(1f).height(30.dp))
            }
        }
    }
}

/** Un campo para buscar dentro de una lista. */
@Composable
internal fun Buscador(valor: String, onCambio: (String) -> Unit, ayuda: String, modifier: Modifier = Modifier) {
    var v by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(valor)) }
    Row(modifier.fillMaxWidth().clip(Pieza).background(Tf.c.hundido).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Iconos.Buscar, null, Modifier.size(20.dp), tint = Tf.c.suave)
        com.typeflow.app.ui.Campo(v, { v = it; onCambio(it.text) }, ayuda, Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 13.dp).testTag("buscar_en_lista"), unaLinea = true)
        if (valor.isNotEmpty()) Icon(Iconos.Cerrar, "Borrar la búsqueda", Modifier.clip(CircleShape).clickable { v = androidx.compose.ui.text.input.TextFieldValue(""); onCambio("") }.padding(8.dp).size(16.dp), tint = Tf.c.suave)
    }
}

/** El apartado Audio de Free Notes: todas las grabaciones y el botón para hacer otra. */
@Composable
internal fun ApartadoAudio(modifier: Modifier) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val todas by n.audios.todos.collectAsState(null)
    val trabajos by n.trabajos.todos.collectAsState(emptyList())
    val grabando by n.grabadora.estado.collectAsState()
    val grabar = recordarGrabar()
    var buscado by rememberSaveable { mutableStateOf("") }
    val dialogo = recordarOpcionesDeAudio()
    Column(modifier) {
        val l = todas
        if (l == null) Box(Modifier.weight(1f))
        else if (l.isEmpty() && grabando.fase == Grabadora.Fase.Nada) Vacio("Graba una explicación y léela después", "Aquí se guardan tus clases, juntas y conferencias. Puedes oírlas cuantas veces quieras y pasarlas a texto sin que salgan de tu teléfono.", Modifier.weight(1f), Iconos.Microfono)
        else ConMargenes(Modifier.weight(1f).fillMaxWidth(), arriba = 6.dp, abajo = 20.dp, ancho = 720.dp) { margenes ->
            val f = buscado.trim().plano()
            val visibles = if (f.isEmpty()) l else l.filter { f in it.nombre.plano() || f in it.texto.plano() }
            LazyColumn(Modifier.fillMaxSize().testTag("grabaciones"), contentPadding = margenes) {
                if (l.size > 4 || buscado.isNotEmpty()) item(key = "buscar") { Buscador(buscado, { buscado = it }, "Buscar por nombre o por lo que se dijo", Modifier.padding(bottom = 6.dp)) }
                if (visibles.isEmpty() && l.isNotEmpty()) item(key = "nada") { Text("Ninguna grabación dice «${buscado.trim()}».", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(vertical = 22.dp)) }
                items(visibles, key = { it.id }) { a ->
                    Column(Modifier.animateItem()) {
                        FilaDeAudio(a, { nav.ir(Pantalla.Audio, a.id.toString()) }, junto = trabajos.firstOrNull { it.id == a.trabajoId }?.let { "En «${it.titulo}»" }, buscado = buscado, opciones = dialogo.opciones(a))
                        Raya()
                    }
                }
            }
        }
        com.typeflow.app.ui.Pie {
            AnimatedContent(grabando.fase != Grabadora.Fase.Nada, Modifier.weight(1f), label = "grabar", transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(110)) }) { si ->
                if (si) PanelGrabando() else BotonLapiz("Nueva grabación", { grabar(0, "") }, Modifier.fillMaxWidth().testTag("nueva_grabacion"), Iconos.Microfono)
            }
        }
    }
    dialogo.Dialogos()
}

/** Lo que se le puede hacer a una grabación desde cualquier lista. */
internal class OpcionesDeAudio(private val n: Nucleo, private val avisar: Avisador, private val contexto: android.content.Context) {
    var renombrar by mutableStateOf<Audio?>(null)
    var asociar by mutableStateOf<Audio?>(null)
    var exportar by mutableStateOf<Audio?>(null)
    var eliminar by mutableStateOf<Audio?>(null)
    var alEliminar: () -> Unit = {}

    fun opciones(a: Audio) = listOf(
        OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = a },
        OpcionMenu(if (a.favorito) "Quitar de favoritas" else "Marcar como favorita", if (a.favorito) Iconos.EstrellaLlena else Iconos.Estrella) { n.alcance.launch { n.audios.favorito(a.id, !a.favorito) } },
        OpcionMenu(if (a.trabajoId == 0L) "Asociar a una nota" else "Cambiar la nota asociada", Iconos.Enlazar) { asociar = a },
        OpcionMenu("Exportar", Iconos.Compartir) { exportar = a },
        OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = a }
    )

    @Composable
    fun Dialogos() {
        renombrar?.let { a -> DialogoTexto("Renombrar grabación", a.nombre, "Nombre", "Renombrar", { v -> renombrar = null; n.alcance.launch { n.audios.renombrar(a.id, v) } }, { renombrar = null }) }
        eliminar?.let { a -> DialogoConfirmar("¿Eliminar «${a.nombre}»?", "Se va a la papelera con su texto. Podrás recuperarla durante ${Biblioteca.DIAS} días.", "Eliminar", { eliminar = null; alEliminar(); n.eliminarAudio(a, avisar) }, { eliminar = null }) }
        asociar?.let { a ->
            ElegirTrabajo("¿A qué acompaña?", { asociar = null }, quitar = if (a.trabajoId != 0L) "Dejarla suelta" else null) { t ->
                asociar = null
                n.alcance.launch { n.audios.asociar(a.id, t?.id ?: 0); avisar.con(if (t == null) "Ya no está asociada" else "Asociada a «${t.titulo}»", Iconos.Enlazar) }
            }
        }
        exportar?.let { a -> PanelExportarAudio(a) { exportar = null } }
    }
}
@Composable
internal fun recordarOpcionesDeAudio(): OpcionesDeAudio { val n = LocalNucleo.current; val avisar = LocalAvisar.current; val c = LocalContext.current; return remember { OpcionesDeAudio(n, avisar, c) } }

/** A la papelera, con la posibilidad de arrepentirse ahí mismo. */
internal fun Nucleo.eliminarAudio(a: Audio, avisar: Avisador) {
    alcance.launch {
        reproductor.soltar(a.id)
        transcriptor.cancelar(a.id)
        biblioteca.audioAPapelera(a.id)
        avisar.con("Se fue a la papelera", Iconos.Eliminar, "Deshacer") { alcance.launch { biblioteca.restaurar(Biblioteca.Eliminado.DeAudio(a)) } }
    }
}

// ---------------------------------------------------------------- dentro de una nota
/** Las grabaciones de esta nota, sin salir de ella: se oyen mientras se escribe. */
@Composable
internal fun PanelAudioDeNota(s: SesionNota, lienzo: LienzoNota?, modifier: Modifier) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todas by n.audios.todos.collectAsState(emptyList())
    val grabando by n.grabadora.estado.collectAsState()
    val grabar = recordarGrabar()
    val dialogo = recordarOpcionesDeAudio()
    var traer by remember { mutableStateOf(false) }
    val suyas = todas.filter { it.trabajoId == s.id }
    val hoja = s.hoja
    fun poner(a: Audio) {
        val (x, y) = lienzo?.centroVisible() ?: (850f to 700f)
        s.poner(MarcaDeAudio(s.nuevoId(), s.capaActiva, a.id, a.nombre, x - 190f, y - 39f))
        avisar("La grabación quedó en la hoja: tócala para oírla")
    }
    Column(modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp)) {
        if (grabando.fase != Grabadora.Fase.Nada) PanelGrabando(Modifier.padding(bottom = 8.dp))
        else Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonLapiz("Grabar", { grabar(s.id, hoja?.id.orEmpty()) }, Modifier.weight(1f).testTag("nueva_grabacion"), Iconos.Microfono)
            BotonLinea("Traer otra", { traer = true }, Modifier.weight(1f), Iconos.Enlazar)
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            if (suyas.isEmpty() && grabando.fase == Grabadora.Fase.Nada) item { Text("Lo que grabes aquí se queda junto a esta nota, y también en el apartado Audio.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(vertical = 10.dp)) }
            items(suyas, key = { it.id }) { a ->
                val k = s.nota?.hojas?.indexOfFirst { it.id == a.hoja } ?: -1
                FilaDeAudio(
                    a, { nav.ir(Pantalla.Audio, a.id.toString()) }, junto = if (k >= 0 && (s.nota?.hojas?.size ?: 1) > 1) "Hoja ${k + 1}" else null,
                    opciones = listOfNotNull(
                        OpcionMenu("Poner en la hoja", Iconos.Insertar) { poner(a) },
                        if (a.texto.isNotBlank()) OpcionMenu("Insertar su texto", Iconos.Letra) { alcance.launch { s.ponerTextoLargo(a.texto) } } else null,
                        if (hoja != null && a.hoja != hoja.id) OpcionMenu("Asociar a esta hoja", Iconos.Pagina) { alcance.launch { n.audios.asociar(a.id, s.id, hoja.id) } } else null
                    ) + dialogo.opciones(a)
                )
            }
            item { BotonTexto("Ver todas mis grabaciones", { nav.ir(Pantalla.Notas, "audio") }) }
        }
    }
    if (traer) com.typeflow.app.ui.Panel("Traer una grabación", { traer = false }) {
        val otras = todas.filter { it.trabajoId != s.id }
        if (otras.isEmpty()) Text("No hay otras grabaciones.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(vertical = 18.dp))
        otras.forEach { a ->
            FilaDeAudio(a, { traer = false; alcance.launch { n.audios.asociar(a.id, s.id, hoja?.id.orEmpty()); avisar("«${a.nombre}» ahora acompaña a esta nota") } })
            Raya()
        }
    }
    dialogo.Dialogos()
}
