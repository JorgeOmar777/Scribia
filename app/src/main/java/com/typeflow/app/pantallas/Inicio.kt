package com.typeflow.app.pantallas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.Desplazable
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Papel
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Tf
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun PantallaInicio() {
    val nav = LocalNavegador.current
    val n = LocalNucleo.current
    val trabajos by n.trabajos.todos.collectAsState(emptyList())
    val recientes = remember(trabajos) { trabajos.sortedByDescending { maxOf(it.abierto, it.modificado) }.take(8) }
    val escaneos by n.escaneos.todos.collectAsState(emptyList())
    val perfiles by n.tipografias.todas.collectAsState()
    val simbolos by n.tipografias.simbolos.collectAsState()
    val fondos by n.fondos.todos.collectAsState()
    val error by n.errorMotor.collectAsState()
    val caminos = listOf(
        Camino("Escribir con teclado", Iconos.Teclado, "Tu letra aparece en la hoja mientras tecleas") { nav.ir(Pantalla.HojaNueva) },
        Camino("Crear texto", Iconos.Texto) { nav.ir(Pantalla.CrearTexto) },
        Camino("Crear matemáticas", Iconos.Calculo) { nav.ir(Pantalla.CrearCalculo) },
        Camino("Free Notes", Iconos.Nota) { nav.ir(Pantalla.Notas) },
        Camino("Escanear apuntes", Iconos.Camara) { nav.ir(Pantalla.Escanear, "texto") }
    )
    val miLetra: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Seccion("Mi letra", Modifier.padding(top = 22.dp, bottom = 6.dp))
            Grupo {
                Fila("Mis tipografías", { nav.ir(Pantalla.Tipografias) }, icono = Iconos.Tipografia, dato = "${perfiles.size + 2}")
                Raya()
                Fila("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, icono = Iconos.TipografiaNueva)
                Raya()
                Fila("Practicar letras", { nav.ir(Pantalla.PracticarLetras) }, icono = Iconos.Practicar, dato = avanceLetras(perfiles))
                Raya()
                Fila("Practicar matemáticas", { nav.ir(Pantalla.PracticarMate) }, icono = Iconos.PracticarMate, dato = simbolos.conteos.size.takeIf { it > 0 }?.let { if (it == 1) "1 símbolo" else "$it símbolos" })
            }
        }
    }
    val guardado: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Seccion("Guardado", Modifier.padding(top = 22.dp, bottom = 6.dp))
            Grupo {
                Fila("Biblioteca", { nav.ir(Pantalla.Trabajos) }, icono = Iconos.Trabajos, dato = trabajos.size.toString())
                Raya()
                Fila("Escaneos recientes", { nav.ir(Pantalla.Escaneos) }, icono = Iconos.Escaneo, dato = escaneos.size.toString())
                Raya()
                Fila("Mis fondos", { nav.ir(Pantalla.Fondos) }, icono = Iconos.Fondo, dato = fondos.size.toString())
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ancha = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 60.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("TypeFlow", style = Tf.t.titular, color = Tf.c.texto, modifier = Modifier.semantics { heading() })
            }
            Saludo(n)
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                error?.let { Mensaje(it, Modifier.padding(top = 16.dp), error = true) }
                Spacer(Modifier.height(18.dp))
                Caminos(caminos, enFila = ancha)
            }
            if (trabajos.isNotEmpty()) {
                Seccion("Continuar", Modifier.padding(start = 20.dp, end = 8.dp, top = 22.dp), "Ver todos", { nav.ir(Pantalla.Trabajos) })
                LazyRow(
                    Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)
                ) {
                    items(recientes, key = { it.id }) { t -> HojaReciente(t, n, Modifier.animateItem()) { nav.abrir(t) } }
                }
            }
            if (ancha) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) { miLetra(Modifier.weight(1f)); guardado(Modifier.weight(1f)) }
            else Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { miLetra(Modifier); guardado(Modifier) }
            Spacer(Modifier.height(28.dp))
        }
        // al desplazarse, la hora y la batería no deben quedar encima de la escritura
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Tf.c.fondo.copy(alpha = 0.95f)))
    }
}

private fun avanceLetras(p: List<Perfil>): String? = p.maxByOrNull { it.modificado }?.let { "${it.nombre}: ${Practica.avance(it).first} de ${Practica.avance(it).second}" }

/** Un trozo de cuaderno donde la app saluda con la letra y el lápiz que están elegidos ahora mismo. */
@Composable
private fun Saludo(n: Nucleo) {
    val nav = LocalNavegador.current
    val estilo by n.ajustes.estilo.collectAsState()
    val perfiles by n.tipografias.todas.collectAsState()
    val nombre = n.trabajos.nombreTipografia(estilo.tipografia)
    val tinta = n.tinta(estilo.tinta)
    Column(Modifier.fillMaxWidth()) {
        TiraEscrita(
            n, estilo.tipografia, "¿Qué vamos a escribir hoy?", estilo.tinta, renglones = 2, margen = 44.dp, animada = true,
            firma = perfiles.firstOrNull { it.id == estilo.tipografia.id }?.modificado, modifier = Modifier.border(1.dp, Tf.c.linea.copy(alpha = 0.6f))
        )
        Row(Modifier.fillMaxWidth().clickable { nav.ir(Pantalla.Tipografias) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Escrito con la letra ${nombre.let { if (estilo.tipografia.propia) "«$it»" else "de $it" }} y ${nombreTinta(tinta).replaceFirstChar { it.lowercase() }}",
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.weight(1f)
            )
            Text("Cambiar", style = Tf.t.etiqueta, color = Tf.c.azul)
        }
    }
}

private var yaSaludo = false

/** Escritura real del motor sobre papel rayado; el texto se apoya exactamente en las rayas. */
@Composable
internal fun TiraEscrita(
    n: Nucleo, tipografia: RefTipografia, texto: String, tinta: String, modifier: Modifier = Modifier, renglones: Int = 1,
    renglon: Dp = 30.dp, margen: Dp = 0.dp, animada: Boolean = false, firma: Any? = null, vacio: String? = null, guardar: Boolean = true, comoJson: String? = null
) {
    val quieto = LocalSinAnimacion.current
    Papel(modifier.fillMaxWidth().height(renglon * renglones + 14.dp).semantics { contentDescription = texto }, renglon, margen) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = margen + 12.dp, end = 8.dp)) {
            val px = (maxWidth.value * 62f / renglon.value).toInt().coerceAtLeast(120)
            val estado by produceState<Pair<Boolean, android.graphics.Bitmap?>>(false to null, tipografia, tinta, px, firma, texto) {
                val clave = "tira|${comoJson ?: tipografia.aTexto()}|$tinta|$px|$firma|$texto|$renglones"
                val pintar = suspend { Motor.imagen("tira_escrita", comoJson ?: refAJson(n, tipografia), texto, tinta, px, renglones) }
                value = true to if (guardar) n.imagenGuardada(clave, pintar) else n.imagen(clave, pintar)
            }
            val b = estado.second
            if (b != null) {
                val avance = remember { Animatable(if (animada && !yaSaludo && !quieto) 0f else 1f) }
                LaunchedEffect(b) {
                    if (avance.value < 1f) { yaSaludo = true; avance.animateTo(1f, tween(1500, easing = LinearEasing)) }
                }
                val alto = renglon * (b.height / 62f)
                Image(
                    b.asImageBitmap(), null, contentScale = ContentScale.FillBounds, alignment = Alignment.TopStart,
                    modifier = Modifier.width(renglon * (b.width / 62f)).height(alto).drawWithContent {
                        // aparece de izquierda a derecha y renglón por renglón, como se escribe
                        val h = size.height / renglones
                        for (i in 0 until renglones) {
                            val f = ((avance.value * renglones) - i).coerceIn(0f, 1f)
                            if (f > 0f) clipRect(0f, i * h - 6f, size.width * f, if (i == renglones - 1) size.height else (i + 1) * h + 6f) { this@drawWithContent.drawContent() }
                        }
                    }
                )
            } else if (estado.first && vacio != null) {
                Text(vacio, style = Tf.t.nota, color = Tf.c.tenue.copy(alpha = 0.9f), modifier = Modifier.padding(top = 9.dp))
            }
        }
    }
}

/** Lo mismo para una referencia de «Completar con»: una tipografía de la persona o uno de los dos modelos. */
@Composable
internal fun TiraDeReferencia(n: Nucleo, referencia: String, texto: String) {
    val propia = referencia.startsWith(Tipografias.PROPIA); val id = referencia.substringAfter(':')
    TiraEscrita(
        n, RefTipografia(propia, id), texto, "tinta:negro", firma = if (propia) n.tipografias.buscar(id)?.modificado else null,
        comoJson = if (referencia.startsWith(Tipografias.MODELO)) JSONObject().put("tipo", "modelo").put("nombre", id).toString() else null
    )
}

internal fun refAJson(n: Nucleo, r: RefTipografia): String = if (r.propia) {
    val p = n.tipografias.buscar(r.id)
    JSONObject().put("tipo", "propia").put("ruta", n.tipografias.carpeta(r.id).absolutePath).put("respaldo", p?.let { n.tipografias.referenciaParaMotor(it) }.orEmpty()).toString()
} else JSONObject().put("tipo", "incluida").put("nombre", r.id).toString()

private class Camino(val nombre: String, val icono: ImageVector, val detalle: String = "", val ir: () -> Unit)

/** Las formas de empezar, en una sola superficie dividida como una hoja doblada: arriba, a todo lo ancho, la de escribir. */
@Composable
private fun Caminos(caminos: List<Camino>, enFila: Boolean) {
    val c = Tf.c
    Column(Modifier.fillMaxWidth().clip(Pieza).background(c.superficie).border(1.dp, c.linea, Pieza)) {
        if (!enFila) {
            val k = caminos.first()
            Row(Modifier.fillMaxWidth().clickable(onClick = k.ir).padding(horizontal = 16.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(k.icono, null, Modifier.size(30.dp), tint = c.texto)
                Column(Modifier.weight(1f).padding(start = 15.dp)) {
                    Text(k.nombre, style = Tf.t.fuerte, color = c.texto)
                    Text(k.detalle, style = Tf.t.nota, color = c.suave)
                }
            }
        }
        val filas = if (enFila) listOf(caminos) else caminos.drop(1).chunked(2)
        filas.forEachIndexed { i, par ->
            if (i > 0 || !enFila) Raya()
            Row(Modifier.height(IntrinsicSize.Min)) {
                par.forEachIndexed { j, k ->
                    if (j > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(c.linea))
                    Column(Modifier.weight(1f).fillMaxHeight().clickable(onClick = k.ir).padding(horizontal = 16.dp, vertical = 17.dp)) {
                        Icon(k.icono, null, Modifier.size(28.dp), tint = c.texto)
                        Text(k.nombre, style = Tf.t.fuerte, color = c.texto, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HojaReciente(t: Trabajo, n: Nucleo, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.width(112.dp).clip(com.typeflow.app.ui.Hoja).clickable(onClick = onClick)) {
        Dibujado(Cosa.DeTrabajo(t), n, Modifier.width(112.dp).height(145.dp), 0)
        Text(t.titulo, style = Tf.t.etiqueta, color = Tf.c.texto, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text(cuando(t.modificado), style = Tf.t.pie, color = Tf.c.suave, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
    }
}

/** Imagen de un archivo del teléfono. [version] cambia cuando el archivo se volvió a escribir. */
@Composable
internal fun ArchivoImagen(f: File, version: Any?, descripcion: String?, modifier: Modifier = Modifier, escala: ContentScale = ContentScale.Fit, reducir: Int = 1, alineacion: Alignment = Alignment.TopCenter) {
    val n = LocalNucleo.current
    val b by produceState<android.graphics.Bitmap?>(null, f, version, reducir) {
        value = n.imagen("archivo|${f.path}|$version|$reducir") {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = reducir })
            }
        }
    }
    Box(modifier) { b?.let { Image(it.asImageBitmap(), descripcion, Modifier.fillMaxSize(), contentScale = escala, alignment = alineacion) } }
}

/** «hoy, 14:05», «ayer, 9:30» o «12 dic 2026». */
internal fun cuando(ms: Long, ahora: Long = System.currentTimeMillis()): String {
    val es = Locale("es", "MX")
    val a = Calendar.getInstance().apply { timeInMillis = ms }
    val b = Calendar.getInstance().apply { timeInMillis = ahora }
    fun mismo(x: Calendar, y: Calendar) = x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
    val hora = SimpleDateFormat("H:mm", es).format(Date(ms))
    if (mismo(a, b)) return "hoy, $hora"
    b.add(Calendar.DAY_OF_YEAR, -1)
    if (mismo(a, b)) return "ayer, $hora"
    return SimpleDateFormat("d MMM yyyy", es).format(Date(ms)).replace(".", "")
}

@Composable
internal fun PantallaCrear() {
    val nav = LocalNavegador.current
    Column(Modifier.fillMaxSize()) {
        Barra("Crear")
        Desplazable {
            Grupo {
                Fila("Escribir con teclado", { nav.ir(Pantalla.HojaNueva) }, icono = Iconos.Teclado, detalle = "Tu letra aparece en la hoja mientras tecleas")
                Raya()
                Fila("Texto", { nav.ir(Pantalla.CrearTexto) }, icono = Iconos.Texto, detalle = "Pega o escribe algo largo y genera las hojas completas")
                Raya()
                Fila("Matemáticas", { nav.ir(Pantalla.CrearCalculo) }, icono = Iconos.Calculo, detalle = "Fracciones, raíces, integrales, derivadas y más")
                Raya()
                Fila("Free Notes", { nav.ir(Pantalla.Notas) }, icono = Iconos.Nota, detalle = "Hoja libre para escribir y dibujar a mano")
            }
            Seccion("Desde una foto", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo {
                Fila("Escanear texto", { nav.ir(Pantalla.Escanear, "texto") }, icono = Iconos.Camara, detalle = "La cámara lo transcribe y tú lo revisas")
                Raya()
                Fila("Escanear cálculo", { nav.ir(Pantalla.Escanear, "calculo") }, icono = Iconos.Escaneo, detalle = "Copia operaciones y fórmulas de tus apuntes")
            }
        }
    }
}
