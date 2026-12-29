package com.typeflow.app.pantallas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Escaneo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.foto.ElegirMarco
import com.typeflow.app.foto.Escaner
import com.typeflow.app.foto.Fotos
import com.typeflow.app.foto.Marco
import com.typeflow.app.foto.TomarFoto
import com.typeflow.app.foto.describirFalla
import com.typeflow.app.datos.legible
import com.typeflow.app.ui.ANCHO_LECTURA
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.margenInferior
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Foto → recuadro → transcripción. La lectura la hace Gemini; todo lo demás ocurre en el teléfono. */
@Composable
internal fun PantallaEscanear(calculo: Boolean) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val alcance = rememberCoroutineScope()
    val estado by n.escaner.estado.collectAsState()
    var foto by remember { mutableStateOf<Bitmap?>(null) }
    var marco by remember { mutableStateOf(Marco.COMPLETO) }
    var error by remember { mutableStateOf<String?>(null) }
    var pedido by rememberSaveable { mutableStateOf(false) }
    val leyendo = estado as? Escaner.Estado.Leyendo

    LaunchedEffect(estado) {
        if (!pedido) return@LaunchedEffect
        when (val e = estado) {
            is Escaner.Estado.Listo -> { pedido = false; n.escaner.atendido(); nav.reemplazar(Pantalla.VerEscaneo, e.id.toString(), "nuevo") }
            is Escaner.Estado.Error -> { pedido = false; error = e.mensaje; n.escaner.atendido() }
            else -> Unit
        }
    }
    fun atras() { if (foto != null && leyendo == null) { foto = null; error = null } else nav.atras() }
    BackHandler { atras() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Barra(if (foto == null) (if (calculo) "Escanear cálculo" else "Escanear texto") else "Marcar qué leer", { atras() }) {
                foto?.let { f -> BotonIcono(Iconos.Girar, "Girar la foto", { alcance.launch { foto = withContext(Dispatchers.Default) { Fotos.girar(f) }; marco = Marco.COMPLETO } }, habilitado = leyendo == null) }
            }
            val f = foto
            if (f == null) TomarFoto(if (calculo) "Que se vean completas las operaciones, con buena luz y sin sombras." else "Que se vean completos los renglones, con buena luz y sin sombras.", { foto = it; marco = Marco.COMPLETO; error = null })
            else {
                Text("Arrastra sobre la foto para enmarcar solo lo que quieres leer.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                error?.let { Mensaje(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), error = true) { error = null } }
                ElegirMarco(f, marco, { marco = it }, Modifier.weight(1f).fillMaxWidth())
                Text("Esta parte de la foto se envía a Google Gemini para leerla. No se guarda.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                Pie {
                    BotonLinea("Otra foto", { foto = null; error = null }, Modifier.weight(1f), Iconos.Camara)
                    BotonLapiz("Leer", {
                        error = null
                        try {
                            val zona = Fotos.recortar(f, marco)
                            pedido = true
                            n.escaner.leer(zona, calculo)
                        } catch (e: Throwable) { error = describirFalla(e, "No se pudo recortar la foto.") }
                    }, Modifier.weight(1f).testTag("leer"), Iconos.Escaneo)
                }
            }
        }
        if (leyendo != null) Column(
            Modifier.fillMaxSize().background(Tf.c.fondo.copy(alpha = 0.93f)).clickable(enabled = false, onClick = {}), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(Modifier.size(34.dp), color = Tf.c.texto, strokeWidth = 3.dp, trackColor = Tf.c.linea)
            Text(leyendo.mensaje, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 18.dp))
            Text("El resultado queda guardado aunque salgas de aquí.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 4.dp))
            BotonTexto("Cancelar", { pedido = false; n.escaner.cancelar() }, Modifier.padding(top = 14.dp))
        }
    }
}

// ---------------------------------------------------------------- historial
@Composable
internal fun PantallaEscaneos() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val alcance = rememberCoroutineScope()
    val lista by n.escaneos.todos.collectAsState(null)
    var vaciar by rememberSaveable { mutableStateOf(false) }
    var renombrar by remember { mutableStateOf<Escaneo?>(null) }
    var eliminar by remember { mutableStateOf<Escaneo?>(null) }
    Column(Modifier.fillMaxSize()) {
        Barra("Escaneos recientes", { nav.atras() }) {
            if (!lista.isNullOrEmpty()) Menu(listOf(OpcionMenu("Borrar todo el historial", Iconos.Eliminar, peligro = true) { vaciar = true }))
        }
        val l = lista ?: return@Column
        if (l.isEmpty()) {
            Vacio("Aquí quedan tus transcripciones", "Cada foto que leas con la cámara se guarda sola, para volver a abrirla sin escanear otra vez.", icono = Iconos.Escaneo, accion = "Escanear texto", onAccion = { nav.ir(Pantalla.Escanear, Tipo.TEXTO) })
            return@Column
        }
        LazyColumn(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = ANCHO_LECTURA).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = margenInferior()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(l, key = { it.id }) { e ->
                Row(
                    Modifier.animateItem().fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).clickable { nav.ir(Pantalla.VerEscaneo, e.id.toString()) }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (e.tipo == Tipo.CALCULO) Iconos.Calculo else Iconos.Texto, if (e.tipo == Tipo.CALCULO) "Cálculo" else "Texto", Modifier.size(24.dp), tint = Tf.c.suave)
                    Column(Modifier.weight(1f).padding(start = 15.dp)) {
                        Text(e.titulo, style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val resto = resumen(e)
                        if (resto.isNotEmpty()) Text(resto, style = Tf.t.nota, color = Tf.c.suave, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(cuando(e.creado) + if (e.corregido != null) ", corregido" else "", style = Tf.t.pie, color = Tf.c.tenue, modifier = Modifier.padding(top = 4.dp))
                    }
                    Menu(
                        listOf(
                            OpcionMenu("Copiar", Iconos.Copiar) { copiar(context, e.texto); avisar("Texto copiado") },
                            OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = e },
                            OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = e }
                        ), descripcion = "Opciones de ${e.titulo}"
                    )
                }
            }
        }
    }
    renombrar?.let { e -> DialogoTexto("Renombrar", e.titulo, "Título", "Renombrar", { v -> renombrar = null; alcance.launch { n.escaneos.renombrar(e.id, v) } }, { renombrar = null }) }
    eliminar?.let { e -> DialogoConfirmar("¿Eliminar esta transcripción?", "«${e.titulo}» se borra del historial. Los trabajos que hiciste con ella no cambian.", "Eliminar", { eliminar = null; alcance.launch { n.escaneos.eliminar(e.id) } }, { eliminar = null }) }
    if (vaciar) DialogoConfirmar("¿Borrar todo el historial?", "Se eliminan ${lista?.size ?: 0} transcripciones. No se puede deshacer.", "Borrar todo", { vaciar = false; alcance.launch { n.escaneos.vaciar(); avisar("Historial borrado") } }, { vaciar = false })
}

/** Lo que sigue después del título, en una línea. */
private fun resumen(e: Escaneo): String {
    val t = (if (e.tipo == Tipo.CALCULO) e.texto.lines().joinToString("\n") { legible(it) } else e.texto).replace(Regex("\\s+"), " ").trim()
    val inicio = e.titulo.trimEnd('…')
    return (if (t.startsWith(inicio)) t.removePrefix(inicio) else t).trim().trimStart('.', ',', ';', ':').trim()
}

internal fun copiar(context: Context, texto: String) = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Typeflow", texto))

/** Una transcripción guardada: corregirla, copiarla o escribirla a mano. Abrirla no gasta otra lectura. */
@Composable
internal fun PantallaVerEscaneo(id: Long, recien: Boolean) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val alcance = rememberCoroutineScope()
    var e by remember(id) { mutableStateOf<Escaneo?>(null) }
    var buscado by remember(id) { mutableStateOf(false) }
    var valor by rememberSaveable(id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var listo by rememberSaveable(id) { mutableStateOf(false) }
    var original by rememberSaveable { mutableStateOf(false) }
    var aviso by rememberSaveable { mutableStateOf(recien) }
    var renombrar by remember { mutableStateOf(false) }
    var eliminar by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        val x = n.escaneos.uno(id)
        e = x
        if (!listo && x != null) { valor = TextFieldValue(x.texto); listo = true }
        buscado = true
    }
    val x = e
    if (x == null) {
        Column(Modifier.fillMaxSize()) { Barra("Transcripción", { nav.atras() }); if (buscado) Vacio("Esta transcripción ya no existe", "Puede que la hayas eliminado.", icono = Iconos.Escaneo) }
        return
    }
    val texto by rememberUpdatedState(valor.text)
    // cada corrección se guarda sola: al teclear, con una pausa corta, y siempre al salir
    LaunchedEffect(valor.text) { if (listo && valor.text != x.texto) { delay(500); n.escaneos.corregir(id, valor.text); e = n.escaneos.uno(id) } }
    DisposableEffect(id) { onDispose { if (listo) n.alcance.launch { n.escaneos.corregir(id, texto) } } }
    val calculo = x.tipo == Tipo.CALCULO

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra(x.titulo, { nav.atras() }, (if (calculo) "Cálculo, " else "Texto, ") + cuando(x.creado)) {
            BotonIcono(Iconos.Copiar, "Copiar", { copiar(context, if (original) x.original else valor.text); avisar("Texto copiado") })
            Menu(
                buildList {
                    add(OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true })
                    add(OpcionMenu(if (calculo) "Usar como texto" else "Usar como cálculo", if (calculo) Iconos.Texto else Iconos.Calculo) { alcance.launch { n.escaneos.corregir(id, valor.text); nav.ir(if (calculo) Pantalla.CrearTexto else Pantalla.CrearCalculo, "escaneo:$id") } })
                    if (valor.text != x.original) add(OpcionMenu("Volver al original", Iconos.Reiniciar) { valor = TextFieldValue(x.original); original = false })
                    add(OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = true })
                }
            )
        }
        if (aviso) Mensaje("Ya quedó guardado en Escaneos recientes. Revisa que no falte nada; tus correcciones también se guardan solas.", Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { aviso = false }
        if (valor.text != x.original) Segmentos(listOf("0" to "Corregido", "1" to "Original"), if (original) "1" else "0", { original = it == "1" }, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp).background(Tf.c.superficie)) {
            val alto = maxHeight
            val estilo = Tf.t.cuerpo.copy(fontSize = 17.sp, lineHeight = 27.sp, fontFamily = if (calculo) FontFamily.Monospace else Tf.t.cuerpo.fontFamily)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (original && valor.text != x.original) Text(x.original, style = estilo, color = Tf.c.suave, modifier = Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp))
                else Campo(
                    valor, { valor = it }, "La transcripción quedó vacía", Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth().heightIn(min = alto).padding(horizontal = 20.dp, vertical = 18.dp).testTag("transcripcion"), estilo,
                    teclado = KeyboardOptions(capitalization = if (calculo) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = false)
                )
            }
        }
        Pie { BotonLapiz(
            if (calculo) "Escribir este cálculo a mano" else "Escribir este texto a mano",
            { alcance.launch { n.escaneos.corregir(id, valor.text); nav.ir(if (calculo) Pantalla.CrearCalculo else Pantalla.CrearTexto, "escaneo:$id") } },
            Modifier.weight(1f).testTag("usar"), Iconos.Lapiz, habilitado = valor.text.isNotBlank()
        ) }
    }
    if (renombrar) DialogoTexto("Renombrar", x.titulo, "Título", "Renombrar", { v -> renombrar = false; alcance.launch { n.escaneos.renombrar(id, v); e = n.escaneos.uno(id) } }, { renombrar = false })
    if (eliminar) DialogoConfirmar("¿Eliminar esta transcripción?", "Se borra del historial. Los trabajos que hiciste con ella no cambian.", "Eliminar", { eliminar = false; listo = false; nav.atras(); n.alcance.launch { n.escaneos.eliminar(id) } }, { eliminar = false })
}
