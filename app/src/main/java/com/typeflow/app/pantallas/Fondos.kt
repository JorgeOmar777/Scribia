package com.typeflow.app.pantallas

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Trabajos
import com.typeflow.app.foto.Cuadro
import com.typeflow.app.foto.ElegirCuadro
import com.typeflow.app.foto.ElegirMarco
import com.typeflow.app.foto.Fotos
import com.typeflow.app.foto.Marco
import com.typeflow.app.foto.TomarFoto
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.ConMargenes
import com.typeflow.app.ui.Deslizador
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Etiqueta
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.MarcoHoja
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

private const val TEXTO_HOJA = "Así cae la letra en esta hoja. Cada renglón se apoya donde le toca y nada se sale del espacio para escribir.\n\n" +
    "Los apuntes, las tareas y las cartas van a quedar con este mismo margen."

/** Mis fondos: hojas incluidas, propias y hechas con fotos de libretas. */
@Composable
internal fun PantallaFondos() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todos by n.fondos.todos.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    var abierto by rememberSaveable { mutableStateOf<String?>(null) }
    var renombrar by remember { mutableStateOf<Fondo?>(null) }
    var eliminar by remember { mutableStateOf<Fondo?>(null) }
    val (propios, incluidos) = todos.partition { it.propio }

    Column(Modifier.fillMaxSize()) {
        Barra("Mis fondos", { nav.atras() })
        ConMargenes(Modifier.weight(1f), arriba = 0.dp) { margenes -> LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.fillMaxSize().testTag("fondos"), contentPadding = margenes,
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Seccion("Creados por ti")
                    if (propios.isEmpty()) Text("Fotografía una hoja de tu libreta o diseña una a tu gusto.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(bottom = 10.dp))
                    Row(Modifier.widthIn(max = 560.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BotonLinea("Desde una foto", { nav.ir(Pantalla.FondoFoto) }, Modifier.weight(1f), Iconos.Camara)
                        BotonLinea("Hoja digital", { nav.ir(Pantalla.FondoDigital) }, Modifier.weight(1f), Iconos.Crear)
                    }
                }
            }
            items(propios, key = { it.id }) { f -> TarjetaFondo(f, f.id == estilo.fondo, Modifier.animateItem()) { abierto = f.id } }
            item(span = { GridItemSpan(maxLineSpan) }) { Seccion("Incluidos", Modifier.padding(top = 6.dp)) }
            items(incluidos, key = { it.id }) { f -> TarjetaFondo(f, f.id == estilo.fondo) { abierto = f.id } }
        } }
    }
    todos.firstOrNull { it.id == abierto }?.let { f ->
        Panel(f.nombre, { abierto = null }) {
            MarcoHoja(Modifier.fillMaxWidth(0.72f).aspectRatio(proporcion(f)).align(Alignment.CenterHorizontally)) { VistaDeHoja(f.datos, Modifier.fillMaxSize()) }
            Grupo(Modifier.padding(top = 18.dp)) {
                Fila(if (f.id == estilo.fondo) "En uso para lo que escribas" else "Usar para lo que escriba", { n.ajustes.cambiarEstilo { it.copy(fondo = f.id) }; abierto = null; avisar("Hoja elegida: ${f.nombre}") }, icono = Iconos.Listo, elegida = f.id == estilo.fondo)
                Raya()
                if (f.propio) {
                    Fila("Modificar", { abierto = null; nav.ir(if (f.esFoto) Pantalla.FondoFoto else Pantalla.FondoDigital, f.id) }, icono = Iconos.Editar)
                    Raya()
                    Fila("Renombrar", { abierto = null; renombrar = f }, icono = Iconos.Renombrar)
                    Raya()
                    Fila("Duplicar", { abierto = null; alcance.launch { n.fondos.duplicar(f.id)?.let { avisar("Se creó «${it.nombre}»") } } }, icono = Iconos.Duplicar)
                    Raya()
                    Fila("Eliminar", { abierto = null; eliminar = f }, icono = Iconos.Eliminar)
                } else Fila("Hacer mi versión", { abierto = null; nav.ir(Pantalla.FondoDigital, "copia:" + f.id) }, icono = Iconos.Duplicar, detalle = "Cambia colores, renglones y márgenes sin perder la original")
            }
        }
    }
    renombrar?.let { f -> DialogoTexto("Renombrar fondo", f.nombre, "Nombre", "Renombrar", { v -> renombrar = null; alcance.launch { n.fondos.renombrar(f.id, v) } }, { renombrar = null }) }
    eliminar?.let { f ->
        DialogoConfirmar("¿Eliminar «${f.nombre}»?", "Los trabajos que ya usan esta hoja la conservan.", "Eliminar", {
            eliminar = null
            alcance.launch {
                if (estilo.fondo == f.id) n.ajustes.cambiarEstilo { it.copy(fondo = "rayas") }
                n.fondos.eliminar(f.id)
                avisar("Se eliminó «${f.nombre}»")
            }
        }, { eliminar = null })
    }
}

private fun proporcion(f: Fondo): Float = if (f.esFoto) f.datos.optDouble("vista", 0.772).toFloat().coerceIn(0.4f, 1.8f) else 0.772f

@Composable
private fun TarjetaFondo(f: Fondo, elegida: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(com.typeflow.app.ui.Hoja).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        MarcoHoja(Modifier.fillMaxWidth().aspectRatio(0.772f), elegida) {
            MiniaturaFondo(f, Modifier.fillMaxSize())
            if (elegida) Etiqueta("En uso", Modifier.align(Alignment.BottomEnd).padding(6.dp), Tf.c.azul, Tf.c.azulTinte)
        }
        Text(f.nombre, style = Tf.t.etiqueta, color = Tf.c.texto, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp, bottom = 2.dp))
    }
}

/** La hoja con unas líneas escritas, para juzgar renglones y márgenes. */
@Composable
internal fun VistaDeHoja(datos: JSONObject, modifier: Modifier = Modifier, texto: String = TEXTO_HOJA) {
    val firma = datos.toString()
    var vista by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(firma, texto) {
        if (vista != null) delay(160)
        runCatching {
            val conf = JSONObject().put("fondo", JSONObject(firma)).put("tinta", "grafito:2B").put("semilla", 8).put("tipografia", JSONObject().put("tipo", "incluida").put("nombre", "Ian"))
            Motor.imagen("vista_estilo", "texto", texto, conf.toString(), 760, 1600)
        }.getOrNull()?.let { vista = it }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val v = vista
        if (v == null) Cargando() else Image(v.asImageBitmap(), "Muestra de la hoja escrita", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

// ---------------------------------------------------------------- hoja digital
private fun rgb(vararg v: Int) = JSONArray().apply { v.forEach { put(it) } }
private fun JSONArray?.color(): Color = if (this == null || length() < 3) Color.Gray else Color(getInt(0), getInt(1), getInt(2))

private val PAPELES = listOf("Blanco" to rgb(252, 252, 251), "Marfil" to rgb(250, 248, 241), "Crema" to rgb(248, 240, 220), "Amarillo" to rgb(250, 236, 158), "Verde" to rgb(230, 243, 226), "Azul" to rgb(228, 238, 247), "Rosa" to rgb(250, 231, 232), "Kraft" to rgb(222, 200, 166))
private val LINEAS = listOf("Azul" to rgb(138, 174, 214), "Gris" to rgb(160, 166, 176), "Verde" to rgb(134, 182, 140), "Naranja" to rgb(226, 146, 112), "Morado" to rgb(170, 156, 206), "Rojo" to rgb(222, 128, 128), "Café" to rgb(176, 150, 118))
private val MARGENES_COLOR = listOf("Rosa" to rgb(224, 118, 120), "Rojo" to rgb(208, 84, 88), "Azul" to rgb(112, 150, 200), "Gris" to rgb(160, 166, 176), "Verde" to rgb(120, 172, 128))

/** [dato]: vacío para empezar de cero, «copia:ID» para partir de otro o el id del fondo que se modifica. */
@Composable
internal fun PantallaFondoDigital(dato: String) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todos by n.fondos.todos.collectAsState()
    val base = todos.firstOrNull { it.id == dato.substringAfter(':').ifEmpty { "rayas" } }
    if (base == null) { Column(Modifier.fillMaxSize()) { Barra("Hoja digital", { nav.atras() }); if (todos.isNotEmpty()) Vacio("Esta hoja ya no existe", "Puede que la hayas eliminado.") else Cargando(Modifier.fillMaxSize()) }; return }
    val edita = dato.isNotEmpty() && !dato.startsWith("copia:")
    var texto by rememberSaveable { mutableStateOf(base.datos.toString()) }
    var guardar by rememberSaveable { mutableStateOf(false) }
    val d = remember(texto) { JSONObject(texto) }
    fun poner(vararg v: Pair<String, Any>) { texto = JSONObject(texto).apply { v.forEach { put(it.first, it.second) } }.toString() }
    fun mm(k: String) = (d.optDouble(k) / Trabajos.PX_MM).toFloat()
    fun px(v: Float) = v * Trabajos.PX_MM
    fun f(v: Float) = String.format(java.util.Locale("es", "MX"), "%.1f mm", v)
    val cuadricula = d.optDouble("cuadro") > 0
    val puntos = d.optDouble("puntos") > 0
    val milimetrica = d.optInt("mayor") > 0
    val rayada = !cuadricula && !puntos && d.optString("diseno") !in listOf("blanca", "crema", "margenes", "envejecido")

    fun guarda(nombre: String) = alcance.launch {
        runCatching { n.fondos.guardar(nombre, d, id = if (edita) dato else null) }
            .onSuccess { g -> n.ajustes.cambiarEstilo { it.copy(fondo = g.id) }; avisar("«${g.nombre}» guardada y lista para escribir"); nav.atras() }
            .onFailure { avisar(mensajeDe(it, "No se pudo guardar la hoja. Revisa que haya espacio libre.")) }
    }
    val controles: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Partir de", style = Tf.t.fuerte, color = Tf.c.texto)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                todos.filter { !it.propio }.forEach { b ->
                    val aqui = b.datos.optString("diseno") == d.optString("diseno")
                    Column(Modifier.width(78.dp).clickable { texto = b.datos.toString() }, horizontalAlignment = Alignment.CenterHorizontally) {
                        MarcoHoja(Modifier.size(width = 70.dp, height = 91.dp), aqui) { MiniaturaFondo(b, Modifier.fillMaxSize()) }
                        Text(b.nombre, style = Tf.t.pie, color = if (aqui) Tf.c.azul else Tf.c.suave, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            ElegirColor("Papel", PAPELES, d.optJSONArray("papel")) { poner("papel" to it) }
            if (cuadricula || puntos || rayada || d.optBoolean("marco")) {
                ElegirColor("Líneas", LINEAS, d.optJSONArray("linea")) { poner("linea" to it) }
                Deslizador("Intensidad de las líneas", d.optDouble("fuerza").toFloat(), 0.15f..1f, "${(d.optDouble("fuerza") * 100).roundToInt()} %", { poner("fuerza" to it.toDouble()) })
            }
            if (rayada) Deslizador("Separación de renglones", mm("separacion"), 5f..14f, f(mm("separacion")), { poner("separacion" to px(it)) })
            if ((cuadricula || puntos) && !milimetrica) {
                val k = if (cuadricula) "cuadro" else "puntos"
                Deslizador(if (cuadricula) "Tamaño del cuadro" else "Distancia entre puntos", mm(k), 3.5f..12f, f(mm(k)), { v ->
                    // la letra necesita al menos 7 mm: en cuadros chicos se escribe cada dos o cada tres
                    val salto = if (v >= 6.8f) 1 else if (v >= 4.4f) 2 else 3
                    poner(k to px(v), "salto" to salto, "separacion" to px(v) * salto)
                })
            }
            Grupo(Modifier.padding(top = 8.dp)) {
                Interruptor("Línea de margen", d.optDouble("margen") > 0, { v -> if (v) poner("margen" to 150.0, "izq" to 184.0) else poner("margen" to 0.0) })
            }
            AnimatedVisibility(d.optDouble("margen") > 0) {
                Column {
                    Deslizador("Posición de la línea", mm("margen"), 6f..60f, f(mm("margen")), { poner("margen" to px(it), "izq" to maxOf(d.optDouble("izq"), px(it) + 30)) })
                    ElegirColor("Color del margen", MARGENES_COLOR, d.optJSONArray("color_margen")) { poner("color_margen" to it) }
                }
            }
            Text("Orificios", style = Tf.t.fuerte, color = Tf.c.texto, modifier = Modifier.padding(top = 10.dp))
            Segmentos(listOf("" to "Ninguno", "tres" to "Tres", "espiral" to "Espiral"), d.optString("orificios"), { v -> if (v.isEmpty()) poner("orificios" to v) else poner("orificios" to v, "izq" to maxOf(d.optDouble("izq"), 200.0)) })
            Deslizador("Papel envejecido", d.optDouble("edad").toFloat(), 0f..1f, if (d.optDouble("edad") < 0.03) "Nuevo" else "${(d.optDouble("edad") * 100).roundToInt()} %", { poner("edad" to if (it < 0.03f) 0.0 else it.toDouble()) }, Modifier.padding(top = 8.dp))
            Deslizador("Textura del papel", d.optDouble("textura").toFloat(), 0f..2f, "${(d.optDouble("textura") * 100).roundToInt()} %", { poner("textura" to it.toDouble()) })
            Text("Espacio para escribir", style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 12.dp))
            Deslizador("Margen izquierdo", mm("izq"), 5f..75f, f(mm("izq")), { poner("izq" to px(it)) })
            Deslizador("Margen derecho", mm("der"), 5f..60f, f(mm("der")), { poner("der" to px(it)) })
            Deslizador("Altura del primer renglón", mm("primera"), 14f..80f, f(mm("primera")), { poner("primera" to px(it)) })
            Deslizador("Margen inferior", mm("inf"), 5f..70f, f(mm("inf")), { poner("inf" to px(it)) })
        }
    }
    Column(Modifier.fillMaxSize()) {
        Barra(if (edita) "Modificar hoja" else "Hoja digital", { nav.atras() }) { BotonTexto("Guardar", { if (edita) guarda(base.nombre) else guardar = true }, modifier = Modifier.testTag("guardar")) }
        VistaYControles({ m -> VistaDeHoja(d, m) }, controles)
    }
    if (guardar) DialogoTexto("Nombre de la hoja", if (dato.startsWith("copia:")) "Mi ${base.nombre.lowercase()}" else "Mi hoja", "Nombre", "Guardar", { v -> guardar = false; guarda(v) }, { guardar = false })
}

/** Vista previa fija y ajustes que se desplazan: arriba y abajo en vertical, lado a lado en pantallas anchas. */
@Composable
private fun VistaYControles(vista: @Composable (Modifier) -> Unit, controles: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val alto = maxHeight * 0.42f
        if (maxWidth > maxHeight && maxWidth >= 600.dp) Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().background(Tf.c.hundido).padding(16.dp), contentAlignment = Alignment.Center) { vista(Modifier.fillMaxSize()) }
            Box(Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp)) { controles() }
        } else Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(alto).background(Tf.c.hundido).padding(12.dp), contentAlignment = Alignment.Center) { vista(Modifier.fillMaxSize()) }
            Raya()
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp)) { controles() }
        }
    }
}

@Composable
private fun ElegirColor(titulo: String, opciones: List<Pair<String, JSONArray>>, actual: JSONArray?, onElegir: (JSONArray) -> Unit) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(titulo, style = Tf.t.fuerte, color = Tf.c.texto)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            opciones.forEach { (nombre, v) ->
                val si = v.toString() == actual?.toString()
                Box(
                    Modifier.size(42.dp).border(if (si) 2.5.dp else 1.dp, if (si) Tf.c.azul else Tf.c.linea, CircleShape).padding(4.dp).clip(CircleShape).background(v.color())
                        .clickable { onElegir(JSONArray(v.toString())) }.semantics { contentDescription = "$titulo $nombre" + if (si) ", elegido" else "" }, contentAlignment = Alignment.Center
                ) { if (si) Icon(Iconos.Listo, null, Modifier.size(18.dp), tint = Color(0xFF24272D)) }
            }
        }
    }
}

// ---------------------------------------------------------------- hoja desde una foto
private enum class Paso { Foto, Recorte, Area, Ajuste }

/** De una foto de la libreta a una hoja para escribir. Todo se calcula en el teléfono; la foto no sale de él. */
@Composable
internal fun PantallaFondoFoto(id: String) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val context = LocalContext.current
    val alcance = rememberCoroutineScope()
    val viejo = remember(id) { n.fondos.buscar(id) }
    var paso by remember { mutableStateOf(Paso.Foto) }
    var foto by remember { mutableStateOf<Bitmap?>(null) }
    var marco by remember { mutableStateOf(Marco.COMPLETO) }
    var hoja by remember { mutableStateOf<Bitmap?>(null) }
    var cambioFoto by remember { mutableStateOf(false) }
    var area by remember { mutableStateOf(Cuadro.de(Marco(0.08f, 0.08f, 0.92f, 0.94f))) }
    var datos by remember { mutableStateOf(JSONObject()) }
    var detectado by remember { mutableStateOf<Boolean?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var guardar by remember { mutableStateOf(false) }

    LaunchedEffect(viejo) {
        if (viejo == null) return@LaunchedEffect
        val d = JSONObject(viejo.datos.toString())
        runCatching { withContext(Dispatchers.IO) { Fotos.abrir(File(d.getString("imagen")), 2200) } }.onSuccess { b ->
            hoja = b
            if (!d.has("fase0")) d.put("fase0", d.optDouble("fase", 1 / d.optDouble("renglones", 26.0)))
            datos = d
            area = d.optJSONArray("area")?.let { a -> Cuadro((0 until 4).map { Offset(a.getJSONArray(it).getDouble(0).toFloat(), a.getJSONArray(it).getDouble(1).toFloat()) }) } ?: area
            paso = Paso.Ajuste
        }
    }
    fun atras() {
        when (paso) {
            Paso.Foto -> nav.atras()
            Paso.Recorte -> { foto = null; paso = Paso.Foto }
            Paso.Area -> if (viejo != null && !cambioFoto) paso = Paso.Ajuste else paso = Paso.Recorte
            Paso.Ajuste -> if (viejo != null && !cambioFoto) nav.atras() else paso = Paso.Area
        }
    }
    BackHandler { atras() }
    fun poner(vararg v: Pair<String, Any>) { datos = JSONObject(datos.toString()).apply { v.forEach { put(it.first, it.second) } } }

    /** Fija el recorte y deja la foto en un archivo temporal, que es de donde la lee el motor. */
    fun recortar() {
        val f = foto ?: return
        ocupado = true
        alcance.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val b = Fotos.recortar(f, marco, 0f)
                    val k = 2200f / maxOf(b.width, b.height)
                    val lista = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).roundToInt(), (b.height * k).roundToInt(), true) else b
                    context.cacheDir.listFiles { x -> x.name.startsWith("fondo_") }?.forEach { it.delete() }
                    val archivo = File(context.cacheDir, "fondo_${System.currentTimeMillis()}.jpg")
                    archivo.outputStream().use { lista.compress(Bitmap.CompressFormat.JPEG, 93, it) }
                    lista to archivo
                }
            }.onSuccess { (b, archivo) ->
                hoja = b
                cambioFoto = true
                datos = JSONObject().put("tipo", "foto").put("imagen", archivo.absolutePath).put("vista", b.width / b.height.toDouble())
                area = Cuadro.de(Marco(0.06f, 0.06f, 0.94f, 0.95f))
                paso = Paso.Area
            }.onFailure { avisar(mensajeDe(it, "No se pudo recortar la foto.")) }
            ocupado = false
        }
    }
    /** Con el área marcada, busca los renglones impresos para que la letra se apoye en ellos. */
    fun medir() {
        ocupado = true
        alcance.launch {
            val d = JSONObject(datos.toString()).put("area", JSONArray().also { a -> area.p.forEach { a.put(JSONArray().put(it.x.toDouble()).put(it.y.toDouble())) } })
            runCatching {
                val r = Motor.json("detectar_renglones_json", d.toString())
                detectado = r.optBoolean("encontrado")
                if (r.optBoolean("encontrado")) d.put("renglones", r.getDouble("renglones")).put("fase", r.getDouble("fase"))
                else if (!d.has("renglones")) d.put("renglones", 26.0).put("fase", 1 / 26.0)
            }.onFailure { detectado = false }
            // de aquí parte «Subir o bajar»: cero es la raya que se encontró
            d.put("fase0", d.optDouble("fase", 1 / 26.0)).put("impresos", detectado == true)
            datos = d
            paso = Paso.Ajuste
            ocupado = false
        }
    }
    fun guarda(nombre: String) {
        ocupado = true
        alcance.launch {
            runCatching { n.fondos.guardar(nombre, datos, if (cambioFoto) hoja else null, viejo?.id) }
                .onSuccess { g -> n.ajustes.cambiarEstilo { it.copy(fondo = g.id) }; avisar("«${g.nombre}» guardada y lista para escribir"); nav.atras() }
                .onFailure { avisar(mensajeDe(it, "No se pudo guardar el fondo. Revisa que haya espacio libre.")) }
            ocupado = false
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra(
            when (paso) { Paso.Foto -> "Foto de la hoja"; Paso.Recorte -> "Recortar"; Paso.Area -> "Área para escribir"; Paso.Ajuste -> "Ajustar la hoja" }, { atras() },
            if (viejo == null) "Paso ${paso.ordinal + 1} de 4" else viejo.nombre
        ) {
            if (paso == Paso.Recorte) BotonIcono(Iconos.Girar, "Girar la foto", { foto?.let { f -> alcance.launch { foto = withContext(Dispatchers.Default) { Fotos.girar(f) }; marco = Marco.COMPLETO } } })
            if (paso == Paso.Ajuste) BotonTexto("Guardar", { if (viejo != null) guarda(viejo.nombre) else guardar = true }, habilitado = !ocupado, modifier = Modifier.testTag("guardar"))
        }
        when (paso) {
            Paso.Foto -> TomarFoto("Que se vea la hoja completa y sin escribir. Si sale inclinada, después se endereza.", { foto = it; marco = Marco.COMPLETO; paso = Paso.Recorte })
            Paso.Recorte -> foto?.let { f ->
                Text("Deja solo lo que quieres ver de fondo. Arrastra las orillas o traza un recuadro nuevo.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                ElegirMarco(f, marco, { marco = it }, Modifier.weight(1f).fillMaxWidth())
                Botones("Otra foto", { foto = null; paso = Paso.Foto }, "Continuar", { recortar() }, ocupado)
            }
            Paso.Area -> hoja?.let { b ->
                Text("Pon las esquinas donde empieza y termina el espacio para el texto. Sigue la inclinación de los renglones: la letra se acomoda igual.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                ElegirCuadro(b, area, { area = it }, Modifier.weight(1f).fillMaxWidth())
                Botones("Toda la foto", { area = Cuadro.de(Marco(0.02f, 0.02f, 0.98f, 0.98f)) }, "Continuar", { medir() }, ocupado)
            }
            Paso.Ajuste -> VistaYControles({ m -> if (datos.has("imagen")) VistaDeHoja(datos, m, TEXTO_HOJA + "\n\n" + TEXTO_HOJA) }) {
                AjustesDeFoto(datos, detectado, { poner(*it) }, onArea = { paso = Paso.Area }, onFoto = { foto = null; paso = Paso.Foto })
            }
        }
    }
    if (guardar) DialogoTexto("Nombre de la hoja", "Mi libreta", "Nombre", "Guardar", { v -> guardar = false; guarda(v) }, { guardar = false })
}

@Composable
private fun Botones(uno: String, onUno: () -> Unit, dos: String, onDos: () -> Unit, ocupado: Boolean) {
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BotonLinea(uno, onUno, Modifier.weight(1f), habilitado = !ocupado)
        BotonLapiz(dos, onDos, Modifier.weight(1f).testTag("continuar"), ocupado = ocupado)
    }
}

@Composable
private fun AjustesDeFoto(d: JSONObject, detectado: Boolean?, poner: (Array<out Pair<String, Any>>) -> Unit, onArea: () -> Unit, onFoto: () -> Unit) {
    fun cambia(vararg v: Pair<String, Any>) = poner(v)
    val n = d.optDouble("renglones", 26.0).toFloat()
    val fase0 = d.optDouble("fase0", 1 / 26.0)
    // cuánto se movió la letra respecto a la raya de la foto, en renglones: medio hacia arriba o medio hacia abajo
    val corrida = ((d.optDouble("fase", fase0) - fase0) * n).toFloat().coerceIn(-0.5f, 0.5f)
    fun p(k: String, v: Double) = d.optDouble(k, v).toFloat()
    fun pc(v: Float) = "${(v * 100).roundToInt()} %"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (detectado) {
            true -> Mensaje("Encontré los renglones de tu hoja. Si la letra no se apoya en la raya, muévela con «Subir o bajar».")
            false -> Mensaje("No vi renglones impresos. Elige cuántos quieres en el área.")
            null -> Unit
        }
        Deslizador("Renglones en el área", n, 5f..60f, String.format(java.util.Locale("es", "MX"), "%.1f", n), { v ->
            // con rayas impresas la primera no se mueve al cambiar cuántas hay; sin ellas, el reparto empieza arriba
            val f0 = if (d.optBoolean("impresos", true)) fase0 else 1.0 / v
            cambia("renglones" to v.toDouble(), "fase0" to f0, "fase" to f0 + corrida / v)
        })
        Deslizador(
            "Subir o bajar", corrida, -0.5f..0.5f, (corrida * 100).roundToInt().let { if (it == 0) "En la raya" else "${kotlin.math.abs(it)} % más ${if (it < 0) "arriba" else "abajo"}" },
            { v -> cambia("fase" to fase0 + v / n) }
        )
        Text("Márgenes dentro del área", style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 10.dp))
        Deslizador("Izquierdo", p("izq", 0.02), 0f..0.35f, pc(p("izq", 0.02)), { cambia("izq" to it.toDouble()) })
        Deslizador("Derecho", p("der", 0.02), 0f..0.35f, pc(p("der", 0.02)), { cambia("der" to it.toDouble()) })
        Deslizador("Superior", p("sup", 0.0), 0f..0.4f, pc(p("sup", 0.0)), { cambia("sup" to it.toDouble()) })
        Deslizador("Inferior", p("inf", 0.0), 0f..0.4f, pc(p("inf", 0.0)), { cambia("inf" to it.toDouble()) })
        Text("Proporción real del área", style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 10.dp))
        Text("Solo cambia si la foto está muy inclinada y la letra se ve ancha o angosta.", style = Tf.t.nota, color = Tf.c.suave)
        val prop = d.optDouble("proporcion", 0.0).toFloat()
        Segmentos(listOf("0" to "Automática", "1" to "A mi gusto"), if (prop > 0f) "1" else "0", { v -> cambia("proporcion" to if (v == "0") 0.0 else 1.3) }, Modifier.padding(top = 6.dp))
        AnimatedVisibility(prop > 0f) { Deslizador("Alto entre ancho", prop.coerceAtLeast(0.4f), 0.4f..2.4f, String.format(java.util.Locale("es", "MX"), "%.2f", prop), { cambia("proporcion" to it.toDouble()) }) }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonLinea("Mover el área", onArea, Modifier.weight(1f), Iconos.Margenes)
            BotonLinea("Cambiar foto", onFoto, Modifier.weight(1f), Iconos.Camara)
        }
    }
}
