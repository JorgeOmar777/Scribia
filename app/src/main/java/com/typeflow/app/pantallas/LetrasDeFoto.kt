@file:OptIn(ExperimentalLayoutApi::class)

package com.typeflow.app.pantallas

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Perfil
import com.typeflow.app.foto.Cuadro
import com.typeflow.app.foto.ElegirCuadro
import com.typeflow.app.foto.Fotos
import com.typeflow.app.foto.LetrasDeFotos
import com.typeflow.app.foto.LetrasDeFotos.Signo
import com.typeflow.app.foto.Marco
import com.typeflow.app.foto.TomarFoto
import com.typeflow.app.foto.describirFalla
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.ConMargenes
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * De fotos de la letra de una persona a su tipografía: elegir o tomar las fotos, recortarlas y enderezarlas, revisar lo que se
 * reconoció y agregarlo. Lo dudoso se señala y espera a que la persona lo confirme.
 */
@Composable
internal fun PantallaLetrasDeFoto(id: String) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val alcance = rememberCoroutineScope()
    val todas by n.tipografias.todas.collectAsState()
    val p = todas.firstOrNull { it.id == id }
    if (p == null) {
        Column(Modifier.fillMaxSize()) { Barra("Letras de una foto", { nav.atras() }); Vacio("Esta tipografía ya no existe", "Puede que la hayas eliminado.", icono = Iconos.Tipografia) }
        return
    }
    val s = remember(id) { n.letrasDeFotos(id) }
    val hojas by s.hojas.collectAsState()
    val signos by s.signos.collectAsState()
    var camara by rememberSaveable { mutableStateOf(false) }
    val porRecortar = remember { mutableStateListOf<Bitmap>() }
    var abriendo by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tocado by remember { mutableStateOf<String?>(null) }
    var hoja by remember { mutableStateOf<Int?>(null) }
    var guardando by remember { mutableStateOf(false) }
    var salir by remember { mutableStateOf(false) }

    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { l: List<Uri> ->
        if (l.isEmpty()) return@rememberLauncherForActivityResult
        abriendo = true
        alcance.launch {
            for (u in l) runCatching { withContext(Dispatchers.IO) { Fotos.abrir(context, u) } }.onSuccess { porRecortar += it }.onFailure { error = describirFalla(it, "Una de las fotos no se pudo abrir.") }
            abriendo = false
        }
    }
    fun elegir() = galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val porRevisar = signos.count { it.dudoso }
    val listos = signos.count { it.sirve && !it.dudoso }
    val leyendo = hojas.any { it.estado == LetrasDeFotos.Estado.Leyendo }
    fun atras() { when { camara -> camara = false; porRecortar.isNotEmpty() -> porRecortar.removeAt(0); signos.isNotEmpty() -> salir = true; else -> { s.limpiar(); nav.atras() } } }
    BackHandler { atras() }

    fun agregar() {
        guardando = true
        n.alcance.launch {
            try {
                val m = s.muestras(p.estilo)
                val cuantas = n.tipografias.agregar(id, m, n.tipografias.buscar(id)?.variantes ?: p.variantes)
                val nuevo = n.tipografias.buscar(id) ?: p
                val faltan = Practica.faltan(nuevo).size
                avisar(
                    if (cuantas == 0) "Esos signos ya tenían todas sus variantes. No cambió nada."
                    else "Se agregaron $cuantas muestras. " + if (faltan == 0) "La tipografía está completa." else "Todavía faltan $faltan signos."
                )
                s.limpiar(); nav.atras()
            } catch (e: Exception) {
                error = describirFalla(e, "No se pudieron guardar las letras. Revisa que el teléfono tenga espacio libre.")
            } finally { guardando = false }
        }
    }

    val f = porRecortar.firstOrNull()
    if (camara && f == null) {
        Column(Modifier.fillMaxSize()) {
            Barra("Foto de tu letra", { atras() })
            TomarFoto("Acércate hasta que las letras se vean grandes, con buena luz y sin tu sombra encima.", { porRecortar += it; camara = false }, Modifier.weight(1f))
        }
        return
    }
    if (f != null) {
        RecortarHoja(f, porRecortar.size, { atras() }, { b -> porRecortar[0] = b }) { listo, texto -> porRecortar.removeAt(0); s.leer(listo, texto) }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Barra("Letras de tus fotos", { atras() }, p.nombre) { if (hojas.isNotEmpty()) { BotonIcono(Iconos.Camara, "Tomar otra foto", { camara = true }); BotonIcono(Iconos.Galeria, "Elegir más fotos", { elegir() }) } }
        error?.let { Mensaje(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), error = true) { error = null } }
        if (hojas.isEmpty()) {
            Inicio(p, abriendo, Modifier.weight(1f), { camara = true }, { elegir() })
            return@Column
        }
        // los signos, ordenados como en la tipografía; lo dudoso va primero
        val grupos = remember(signos, p) {
            val orden = Practica.grupos(Perfil.MOLDE).flatMap { g -> g.ejercicios.map { it.signo } }.withIndex().associate { it.value to it.index }
            signos.filter { !it.dudoso && it.sirve }.groupBy { it.ch }.toList().sortedBy { orden[it.first] ?: 9999 }
        }
        ConMargenes(Modifier.weight(1f).fillMaxWidth(), ancho = 920.dp) { margenes ->
            LazyVerticalGrid(
                GridCells.Adaptive(58.dp), Modifier.fillMaxSize().testTag("letras_encontradas"), contentPadding = margenes,
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "fotos") {
                    Column(Modifier.animateContentSize()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { hojas.forEach { h -> Miniatura(h) { hoja = h.id } } }
                        hojas.filter { it.aviso.isNotEmpty() || it.estado == LetrasDeFotos.Estado.SinLetras }.forEach { h ->
                            Mensaje(h.aviso.ifEmpty { "En una de las fotos no se encontraron letras. Prueba más cerca, con más luz o con una pluma más oscura." }, Modifier.padding(top = 10.dp), error = h.estado != LetrasDeFotos.Estado.Lista)
                        }
                        if (signos.isNotEmpty()) Text(
                            if (porRevisar == 0) "${signos.count { it.sirve }} signos encontrados. Toca cualquiera si está mal." else "${signos.count { it.sirve }} signos encontrados; $porRevisar necesitan que los confirmes.",
                            style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(top = 14.dp).testTag("resumen_letras")
                        )
                    }
                }
                val dudosos = signos.filter { it.dudoso }
                if (dudosos.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "t_dudas") {
                        Column(Modifier.padding(top = 12.dp)) {
                            Seccion("Por confirmar")
                            Text("No se reconocieron con seguridad. Toca cada uno para decir qué es; los que dejes así no se agregan.", style = Tf.t.nota, color = Tf.c.suave)
                        }
                    }
                    items(dudosos, key = { "d" + it.clave }) { x -> Recorte(x) { tocado = x.clave } }
                }
                grupos.forEach { (ch, l) ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "t_$ch") {
                        val clave = Practica.claveDe(ch); val ya = p.conteos[clave] ?: 0; val pide = p.variantes
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(ch, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.width(34.dp))
                            Text(
                                if (ya >= pide) "ya tiene sus $pide variantes" else "${minOf(l.size, pide - ya)} de ${pide - ya} que faltan" + if (l.size > pide - ya) ", sobran ${l.size - (pide - ya)}" else "",
                                style = Tf.t.nota, color = Tf.c.suave
                            )
                        }
                    }
                    items(l, key = { it.clave }) { x -> Recorte(x) { tocado = x.clave } }
                }
                val fuera = signos.filter { !it.sirve }
                if (fuera.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "t_fuera") { Seccion("Descartados", Modifier.padding(top = 14.dp)) }
                    items(fuera, key = { "f" + it.clave }) { x -> Recorte(x) { s.recuperar(x) } }
                }
            }
        }
        Pie {
            if (porRevisar > 0 && !leyendo) BotonLinea("Dar por buenos", { s.aceptarTodo() }, Modifier.weight(1f))
            BotonLapiz(if (leyendo) "Leyendo…" else "Agregar $listos", { agregar() }, Modifier.weight(1f).testTag("agregar_letras"), Iconos.Listo, habilitado = listos > 0 && !leyendo, ocupado = guardando || leyendo)
        }
    }

    signos.firstOrNull { it.clave == tocado }?.let { x ->
        Revisar(x, { tocado = null }, onEs = { ch -> s.corregir(x, ch); tocado = signos.firstOrNull { it.dudoso && it.clave != x.clave }?.takeIf { x.dudoso }?.clave }, onNo = { s.descartar(x); tocado = signos.firstOrNull { it.dudoso && it.clave != x.clave }?.takeIf { x.dudoso }?.clave })
    }
    hojas.firstOrNull { it.id == hoja }?.let { h -> OpcionesDeHoja(h, { hoja = null }, { t -> s.decir(h.id, t) }) { s.quitar(h.id) } }
    if (salir) DialogoConfirmar("¿Salir sin agregar?", "Las ${signos.count { it.sirve }} letras que se encontraron se pierden. Las fotos de tu galería no cambian.", "Salir", { salir = false; s.limpiar(); nav.atras() }, { salir = false })
}

/** Qué escribir en el papel y cómo, con lo que a esta tipografía le falta. */
@Composable
private fun Inicio(p: Perfil, abriendo: Boolean, modifier: Modifier, onCamara: () -> Unit, onGaleria: () -> Unit) {
    val c = Tf.c
    val context = LocalContext.current
    val avisar = LocalAvisar.current
    val lista = remember(p) { paraEscribir(p) }
    Column(modifier) {
        com.typeflow.app.ui.Desplazable(Modifier.weight(1f)) {
            Text("Escribe en una hoja lo que falta y tómale foto", style = Tf.t.titulo, color = c.texto, modifier = Modifier.padding(top = 6.dp))
            Text(
                "Con las letras separadas, en renglones y a tu tamaño normal. Mejor con pluma oscura. Sirven hojas blancas, rayadas o de cuadros, y también apuntes que ya tengas" +
                    if (p.esCursiva) ", si las letras no van unidas: las uniones se aprenden dibujándolas en la pantalla." else ".",
                style = Tf.t.cuerpo, color = c.suave, modifier = Modifier.padding(top = 6.dp)
            )
            if (lista.isNotEmpty()) {
                Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Para copiar en el papel", style = Tf.t.etiqueta, color = c.suave, modifier = Modifier.weight(1f))
                    BotonTexto("Copiar", { copiar(context, lista.joinToString("\n")); avisar("Lista copiada") })
                }
                Column(Modifier.fillMaxWidth().clip(Pieza).background(c.papel).border(1.dp, c.linea, Pieza).padding(16.dp)) {
                    lista.forEach { Text(it, style = Tf.t.cuerpo.copy(fontFamily = FontFamily.Monospace), color = androidx.compose.ui.graphics.Color(0xFF3A3C41), modifier = Modifier.padding(vertical = 3.dp)) }
                }
            }
            Text("Las fotos se leen en este teléfono. No se envían a ningún lado ni se guardan.", style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(top = 16.dp))
        }
        Pie {
            BotonLinea("Galería", onGaleria, Modifier.weight(1f), Iconos.Galeria, habilitado = !abriendo)
            BotonLapiz("Tomar foto", onCamara, Modifier.weight(1f), Iconos.Camara, ocupado = abriendo)
        }
    }
}

/** Lo que falta, en renglones cortos: «aaa bb ccccc». */
internal fun paraEscribir(p: Perfil): List<String> {
    val l = Practica.faltan(p).filter { !it.first.esTexto }
    val sale = ArrayList<String>(); var r = StringBuilder(); var antes = ""
    for ((e, k) in l) {
        val clase = e.clave.substringBefore('_')
        val t = e.signo.repeat(k)
        if (r.isNotEmpty() && (clase != antes || r.length + t.length > 24)) { sale += r.toString(); r = StringBuilder() }
        if (r.isNotEmpty()) r.append(' ')
        r.append(t); antes = clase
    }
    if (r.isNotEmpty()) sale += r.toString()
    return sale
}

/** Marcar la parte escrita con cuatro esquinas, girarla y, si se quiere, decir qué dice. */
@Composable
private fun RecortarHoja(foto: Bitmap, quedan: Int, onAtras: () -> Unit, onGirar: (Bitmap) -> Unit, onLista: (Bitmap, String) -> Unit) {
    val alcance = rememberCoroutineScope()
    var cuadro by remember(foto) { mutableStateOf(Cuadro.de(Marco(0.02f, 0.02f, 0.98f, 0.98f))) }
    var texto by rememberSaveable(foto, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var error by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Barra("Ajustar la foto", onAtras, if (quedan > 1) "Quedan $quedan" else null) {
            BotonIcono(Iconos.Girar, "Girar la foto", { ocupado = true; alcance.launch { onGirar(withContext(Dispatchers.Default) { Fotos.girar(foto) }); ocupado = false } }, habilitado = !ocupado)
        }
        Text("Lleva las esquinas a los bordes de lo escrito. Que los renglones queden derechos.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        error?.let { Mensaje(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), error = true) { error = null } }
        ElegirCuadro(foto, cuadro, { cuadro = it }, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("¿Qué dice? Es opcional, pero con eso casi no se equivoca", style = Tf.t.nota, color = Tf.c.suave)
            Campo(
                texto, { texto = it }, "Por ejemplo: a b c d e f g", Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(max = 96.dp).clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(13.dp).testTag("que_dice"),
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
            )
        }
        Pie {
            BotonLapiz("Buscar las letras", {
                ocupado = true
                alcance.launch {
                    try { onLista(withContext(Dispatchers.Default) { Fotos.enderezar(foto, cuadro) }, texto.text) } catch (e: Throwable) { error = describirFalla(e, "No se pudo recortar la foto.") } finally { ocupado = false }
                }
            }, Modifier.weight(1f).testTag("buscar_letras"), Iconos.Buscar, ocupado = ocupado)
        }
    }
}

@Composable
private fun Miniatura(h: LetrasDeFotos.Hoja, onClick: () -> Unit) {
    val c = Tf.c
    Box(Modifier.height(92.dp).clip(RoundedCornerShape(9.dp)).border(1.dp, c.linea, RoundedCornerShape(9.dp)).clickable(onClickLabel = "Opciones de la foto", onClick = onClick)) {
        Image(h.mini.asImageBitmap(), "Foto de tu letra", Modifier.height(92.dp).width((92f * h.mini.width / h.mini.height).coerceIn(56f, 170f).dp), contentScale = ContentScale.Crop)
        if (h.estado == LetrasDeFotos.Estado.Leyendo) Box(Modifier.matchParentSize().background(c.fondo.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = c.texto, strokeWidth = 2.5.dp) }
    }
}

/** Un signo recortado de la foto. La marca dice que falta confirmarlo. */
@Composable
private fun Recorte(x: Signo, onClick: () -> Unit) {
    val c = Tf.c
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(c.superficie).border(1.dp, if (x.dudoso) c.lapiz else c.linea, RoundedCornerShape(9.dp)).clickable(onClick = onClick)
            .semantics { contentDescription = if (!x.sirve) "Descartado, toca para recuperarlo" else if (x.dudoso) "¿${x.ch}? por confirmar" else "Leído como ${x.ch}" }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(x.recorte.asImageBitmap(), null, Modifier.size(46.dp), colorFilter = ColorFilter.tint(if (x.sirve) c.texto else c.tenue))
        Text(if (!x.sirve) "quitar" else if (x.dudoso) "¿${x.ch}?" else x.ch, style = Tf.t.nota, color = if (x.dudoso) c.texto else c.suave, maxLines = 1)
    }
}

/** Confirmar o corregir qué letra es. */
@Composable
private fun Revisar(x: Signo, onCerrar: () -> Unit, onEs: (String) -> Unit, onNo: () -> Unit) {
    val c = Tf.c
    val avisar = LocalAvisar.current
    var otra by remember(x.clave) { mutableStateOf(false) }
    Panel("¿Qué letra es?", onCerrar) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(150.dp).clip(Pieza).background(c.papel).border(1.dp, c.linea, Pieza), contentAlignment = Alignment.Center) {
                Image(x.recorte.asImageBitmap(), "Recorte de la foto", Modifier.size(132.dp), colorFilter = ColorFilter.tint(androidx.compose.ui.graphics.Color(0xFF33363C)))
            }
            val opciones = (listOf(x.ch) + x.otros + listOf(x.ch, x.ch).mapNotNull { s -> s.singleOrNull()?.let { ch -> (if (ch.isUpperCase()) ch.lowercase() else ch.uppercase()).takeIf { it != s } } }).distinct().filter { Practica.claveDe(it) != null }.take(6)
            FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                opciones.forEach { o ->
                    val propuesta = o == x.ch
                    Column(
                        Modifier.width(64.dp).clip(RoundedCornerShape(12.dp)).background(if (propuesta) c.azulTinte else c.superficie).border(if (propuesta) 2.dp else 1.dp, if (propuesta) c.azul else c.linea, RoundedCornerShape(12.dp))
                            .clickable { onEs(o) }.testTag("es_$o").padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(o, style = Tf.t.titulo, color = c.texto)
                        Text(clase(o), style = Tf.t.pie, color = c.suave)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotonLinea("Es otra", { otra = true }, Modifier.weight(1f), Iconos.Editar)
                BotonLinea("No es una letra", onNo, Modifier.weight(1f), Iconos.Cerrar)
            }
        }
    }
    if (otra) DialogoTexto("¿Qué signo es?", "", "Escríbelo: a, Ñ, 7, ¿…", "Es este", { t ->
        val ch = t.trim().take(1)
        if (Practica.claveDe(ch) == null) avisar("«$ch» no forma parte de una tipografía") else { otra = false; onEs(ch) }
    }, { otra = false })
}

private fun clase(s: String): String { val ch = s[0]; return if (ch.isDigit()) "número" else if (ch.isUpperCase()) "mayúsc." else if (ch.isLetter()) "minúsc." else "signo" }

@Composable
private fun OpcionesDeHoja(h: LetrasDeFotos.Hoja, onCerrar: () -> Unit, onDecir: (String) -> Unit, onQuitar: () -> Unit) {
    var texto by rememberSaveable(h.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(h.texto)) }
    Panel("Foto", onCerrar) {
        Image(h.mini.asImageBitmap(), "Foto de tu letra", Modifier.fillMaxWidth().height(190.dp).clip(Pieza), contentScale = ContentScale.Fit)
        Text("Si escribes lo que dice, se vuelve a leer con esa ayuda.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 12.dp))
        Campo(
            texto, { texto = it }, "Lo que dice la foto", Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 64.dp, max = 150.dp).clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(13.dp),
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
        )
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonLinea("Quitar la foto", { onQuitar(); onCerrar() }, Modifier.weight(1f), Iconos.Eliminar)
            BotonLapiz("Volver a leer", { onDecir(texto.text); onCerrar() }, Modifier.weight(1f), Iconos.Buscar, habilitado = h.estado != LetrasDeFotos.Estado.Leyendo)
        }
    }
}
