package com.typeflow.app.pantallas

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.textos
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Etiqueta
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FRASE = "Así se ve mi letra"

/** Pestaña «Mi letra»: todo lo que tiene que ver con enseñarle a la app cómo escribes. */
@Composable
internal fun PantallaMiLetra() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val perfiles by n.tipografias.todas.collectAsState()
    val simbolos by n.tipografias.simbolos.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Barra("Mi letra")
        Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = ANCHO_MAXIMO.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Grupo {
                Fila("Mis tipografías", { nav.ir(Pantalla.Tipografias) }, icono = Iconos.Tipografia, detalle = "Ver, elegir, renombrar, duplicar o borrar", dato = "${perfiles.size + 2}")
                Raya()
                Fila("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, icono = Iconos.TipografiaNueva, detalle = "De molde o cursiva, con tus propios trazos")
            }
            Seccion("Practicar", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo {
                Fila("Practicar letras", { nav.ir(Pantalla.PracticarLetras) }, icono = Iconos.Practicar, detalle = "Letras, uniones, palabras y frases")
                Raya()
                Fila("Practicar matemáticas", { nav.ir(Pantalla.PracticarMate) }, icono = Iconos.PracticarMate, detalle = "Signos, raíces, integrales y letras griegas", dato = simbolos.conteos.size.takeIf { it > 0 }?.toString())
                Raya()
                Fila("Formato de la respuesta", { nav.ir(Pantalla.FormatoRespuesta) }, icono = Iconos.Recuadro, detalle = "Cómo subrayas o encierras el resultado")
            }
            Seccion("Papel", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo { Fila("Mis fondos", { nav.ir(Pantalla.Fondos) }, icono = Iconos.Fondo, detalle = "Hojas incluidas, propias y de tus libretas") }
        }
    }
}

@Composable
internal fun PantallaTipografias() {
    val nav = LocalNavegador.current
    Column(Modifier.fillMaxSize()) {
        Barra("Mis tipografías", { nav.atras() }) { BotonIcono(Iconos.Crear, "Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }) }
        Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = ANCHO_MAXIMO.dp).padding(horizontal = 20.dp, vertical = 8.dp).navigationBarsPadding()) {
            ListaTipografias()
        }
    }
}

/** Tipografías para elegir y administrar. Es la misma lista en «Mis tipografías» y en «Ajustes de escritura». */
@Composable
internal fun ListaTipografias(onElegida: () -> Unit = {}) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val propias by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    var renombrar by remember { mutableStateOf<Perfil?>(null) }
    var eliminar by remember { mutableStateOf<Perfil?>(null) }

    fun elegir(r: RefTipografia) { n.ajustes.cambiarEstilo { it.copy(tipografia = r) }; onElegida() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Seccion("Creadas por ti")
        if (propias.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.hundido).padding(16.dp)) {
                Text("Todavía no hay ninguna. Dibuja tus letras y la app escribirá con ellas.", style = Tf.t.cuerpo, color = Tf.c.suave)
                BotonLinea("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, Modifier.padding(top = 12.dp), Iconos.TipografiaNueva)
            }
        } else propias.sortedByDescending { it.modificado }.forEach { p ->
            val ref = RefTipografia(true, p.id)
            val (hechas, total) = Practica.avance(p)
            TarjetaTipografia(
                ref, p.nombre, (if (p.esCursiva) "Cursiva" else "Molde") + if (hechas >= total) ", completa" else ", $hechas de $total muestras", estilo.tipografia == ref, estilo.tinta, p.modificado,
                vacia = p.total == 0,
                onElegir = {
                    if (p.total == 0) { avisar("«${p.nombre}» todavía no tiene letras. Practica algunas para poder usarla."); nav.ir(Pantalla.Perfil, p.id) } else elegir(ref)
                },
                menu = {
                    Menu(
                        listOf(
                            OpcionMenu("Practicar y corregir", Iconos.Practicar) { nav.ir(Pantalla.Perfil, p.id) },
                            OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = p },
                            OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.tipografias.duplicar(p.id)?.let { avisar("Se creó «${it.nombre}»") } } },
                            OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = p }
                        ), descripcion = "Opciones de ${p.nombre}"
                    )
                }
            )
        }
        if (propias.isNotEmpty()) BotonLinea("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, Modifier.fillMaxWidth(), Iconos.TipografiaNueva)
        Seccion("Incluidas", Modifier.padding(top = 8.dp))
        incluidas.forEach { nombre ->
            val ref = RefTipografia(false, nombre)
            TarjetaTipografia(ref, nombre, "Molde, escritura real de $nombre", estilo.tipografia == ref, estilo.tinta, null, vacia = false, onElegir = { elegir(ref) })
        }
    }
    renombrar?.let { p ->
        DialogoTexto("Renombrar tipografía", p.nombre, "Nombre", "Renombrar", { v -> renombrar = null; alcance.launch { n.tipografias.renombrar(p.id, v) } }, { renombrar = null })
    }
    eliminar?.let { p ->
        DialogoConfirmar(
            "¿Eliminar «${p.nombre}»?", "Se borran sus ${p.total} muestras. Los trabajos que ya hiciste con ella se conservan igual y se pueden seguir editando.", "Eliminar",
            {
                eliminar = null
                alcance.launch {
                    if (estilo.tipografia == RefTipografia(true, p.id)) n.ajustes.cambiarEstilo { it.copy(tipografia = RefTipografia.INICIAL) }
                    n.tipografias.eliminar(p.id)
                    avisar("Se eliminó «${p.nombre}»")
                }
            }, { eliminar = null }
        )
    }
}

@Composable
private fun TarjetaTipografia(
    ref: RefTipografia, nombre: String, detalle: String, elegida: Boolean, tinta: String, version: Any?, vacia: Boolean, onElegir: () -> Unit, menu: (@Composable () -> Unit)? = null
) {
    val c = Tf.c
    val n = LocalNucleo.current
    Column(
        Modifier.fillMaxWidth().clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Pieza)
            .selectable(selected = elegida, role = Role.RadioButton, onClick = onElegir)
    ) {
        TiraEscrita(n, ref, FRASE, tinta, firma = version, vacio = if (vacia) "Aún sin letras: toca para empezar" else null)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(nombre, style = Tf.t.fuerte, color = c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detalle, style = Tf.t.nota, color = c.suave)
            }
            if (elegida) Icon(Iconos.Listo, "En uso", Modifier.size(22.dp), tint = c.azul)
            if (menu != null) menu() else Spacer(Modifier.size(width = 10.dp, height = 48.dp))
        }
    }
}

// ---------------------------------------------------------------- crear
@Composable
internal fun PantallaNuevaTipografia() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val alcance = rememberCoroutineScope()
    var nombre by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("", TextRange.Zero)) }
    var estilo by rememberSaveable { mutableStateOf(Perfil.MOLDE) }
    var creando by remember { mutableStateOf(false) }
    val molde by produceState<List<com.typeflow.app.lienzo.Trazo>?>(null) { value = runCatching { n.guias(Perfil.MOLDE) }.getOrNull()?.let { g -> enFila(listOf("A", "a", "B", "b"), g) } }
    val cursiva by produceState<List<com.typeflow.app.lienzo.Trazo>?>(null) { value = runCatching { n.guiaPalabra("hola") }.getOrNull()?.first }

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra("Crear tipografía", { nav.atras() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = ANCHO_MAXIMO.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Nombre", style = Tf.t.etiqueta, color = Tf.c.suave)
            Campo(
                nombre, { nombre = it }, "Mi letra", unaLinea = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(15.dp).testTag("nombre")
            )
            Text("Tipo de letra", style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
            OpcionEstilo("Letra de molde", "26 letras, mayúsculas y minúsculas, cinco veces cada una: 260 muestras.", estilo == Perfil.MOLDE, molde) { estilo = Perfil.MOLDE }
            Spacer(Modifier.height(10.dp))
            OpcionEstilo("Letra cursiva", "Letras según su lugar en la palabra, uniones, palabras y frases. La app aprende cómo las enlazas.", estilo == Perfil.CURSIVA, cursiva) { estilo = Perfil.CURSIVA }
            Text(
                "Cada muestra se guarda al pulsar OK. Puedes salir y seguir otro día, y usar la tipografía antes de terminarla: lo que falte sale con otra letra parecida.",
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 18.dp)
            )
        }
        BotonLapiz(
            "Crear y empezar a dibujar", {
                creando = true
                alcance.launch {
                    try {
                        val p = n.tipografias.crear(nombre.text, estilo)
                        nav.reemplazar(Pantalla.Perfil, p.id)
                        nav.ir(Pantalla.Captura, p.id, Practica.grupos(estilo)[0].ejercicios[0].clave)
                    } finally { creando = false }
                }
            }, Modifier.fillMaxWidth().widthIn(max = ANCHO_MAXIMO.dp).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), ocupado = creando
        )
    }
}

/** Pone varios modelos en fila para enseñar cómo es un estilo. */
private fun enFila(signos: List<String>, g: Map<String, List<com.typeflow.app.lienzo.Trazo>>): List<com.typeflow.app.lienzo.Trazo> {
    var x = 0f
    return signos.flatMap { s ->
        val t = g[s].orEmpty()
        val caja = com.typeflow.app.lienzo.cajaDe(t) ?: return@flatMap emptyList()
        val corrido = x - caja.x0
        x += caja.ancho + 0.45f
        t.map { it.transformar { a, b -> a + corrido to b } }
    }
}

@Composable
private fun OpcionEstilo(titulo: String, detalle: String, elegida: Boolean, dibujo: List<com.typeflow.app.lienzo.Trazo>?, onClick: () -> Unit) {
    val c = Tf.c
    Row(
        Modifier.fillMaxWidth().clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Pieza)
            .selectable(selected = elegida, role = Role.RadioButton, onClick = onClick), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(width = 112.dp, height = 104.dp).background(c.papel).padding(10.dp), contentAlignment = Alignment.Center) {
            dibujo?.let { DibujoTrazos(it, Modifier.fillMaxSize(), androidx.compose.ui.graphics.Color(0xFF3A3C41), 0.10f) }
        }
        Column(Modifier.weight(1f).padding(14.dp)) {
            Text(titulo, style = Tf.t.fuerte, color = c.texto)
            Text(detalle, style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

// ---------------------------------------------------------------- una tipografía propia
@Composable
internal fun PantallaPerfil(id: String) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todas by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    val p = todas.firstOrNull { it.id == id }
    if (p == null) {
        Column(Modifier.fillMaxSize()) { Barra("Tipografía", { nav.atras() }); Vacio("Esta tipografía ya no existe", "Puede que la hayas eliminado.", icono = Iconos.Tipografia) }
        return
    }
    val ref = RefTipografia(true, id)
    var renombrar by remember { mutableStateOf(false) }
    var eliminar by remember { mutableStateOf(false) }
    val (hechas, total) = Practica.avance(p)
    Column(Modifier.fillMaxSize()) {
        Barra(p.nombre, { nav.atras() }, if (p.esCursiva) "Cursiva" else "Molde") {
            Menu(
                listOf(
                    OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true },
                    OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.tipografias.duplicar(id)?.let { avisar("Se creó «${it.nombre}»"); nav.reemplazar(Pantalla.Perfil, it.id) } } },
                    OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = true }
                )
            )
        }
        RejillaPractica(p, Modifier.weight(1f)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.animateContentSize()) {
                    if (p.total > 0) Prueba(p, ref, estilo.tinta)
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Progreso(hechas / total.toFloat(), Modifier.weight(1f))
                        Text("$hechas de $total", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(start = 12.dp))
                    }
                    val sigue = Practica.siguiente(p)
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (sigue != null) BotonLapiz(if (hechas == 0) "Empezar a dibujar" else "Continuar con «${Practica.rotulo(sigue)}»", { nav.ir(Pantalla.Captura, id, sigue.clave) }, Modifier.weight(1f))
                        if (p.total > 0) {
                            if (estilo.tipografia == ref) Etiqueta("En uso", Modifier.align(Alignment.CenterVertically), Tf.c.azul, Tf.c.azulTinte)
                            else BotonLinea("Usar", { n.ajustes.cambiarEstilo { it.copy(tipografia = ref) }; avisar("Ahora escribes con «${p.nombre}»") }, icono = Iconos.Listo)
                        }
                    }
                    Grupo(Modifier.padding(top = 16.dp)) {
                        if (p.esCursiva) {
                            Interruptor("Letras conectadas", p.conectada, { v -> alcance.launch { n.tipografias.conectar(id, v) } }, detalle = if (p.conectada) "Cada palabra se escribe sin levantar la mano" else "Letras cursivas separadas entre sí")
                            Raya()
                        }
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("Completar lo que falte con", style = Tf.t.fuerte, color = Tf.c.texto)
                            Text(if (p.esCursiva) "Números y signos sin muestra. Las letras que falten salen con la cursiva modelo." else "Letras, números y signos que todavía no practicas.", style = Tf.t.nota, color = Tf.c.suave)
                            Segmentos(incluidas.map { it to it }, p.respaldo, { v -> alcance.launch { n.tipografias.respaldar(id, v) } }, Modifier.padding(top = 10.dp))
                        }
                    }
                    if (p.esCursiva && p.conteos.keys.any { it.startsWith("union_") || it.startsWith("palabra_") || it.startsWith("frase_") }) Aprendido(p)
                }
            }
        }
    }
    if (renombrar) DialogoTexto("Renombrar tipografía", p.nombre, "Nombre", "Renombrar", { v -> renombrar = false; alcance.launch { n.tipografias.renombrar(id, v) } }, { renombrar = false })
    if (eliminar) DialogoConfirmar(
        "¿Eliminar «${p.nombre}»?", "Se borran sus ${p.total} muestras. Los trabajos que ya hiciste con ella se conservan igual y se pueden seguir editando.", "Eliminar",
        {
            eliminar = false
            nav.atras()
            n.alcance.launch {
                if (estilo.tipografia == ref) n.ajustes.cambiarEstilo { it.copy(tipografia = RefTipografia.INICIAL) }
                n.tipografias.eliminar(id)
            }
        }, { eliminar = false }
    )
}

/** Escribir lo que sea y verlo con esta letra. */
@Composable
private fun Prueba(p: Perfil, ref: RefTipografia, tinta: String) {
    val n = LocalNucleo.current
    var valor by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var texto by rememberSaveable { mutableStateOf(FRASE) }
    LaunchedEffect(valor.text) { delay(350); texto = valor.text.trim().ifEmpty { FRASE } }
    Column(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza)) {
        TiraEscrita(n, ref, texto, tinta, renglones = 2, firma = p.modificado)
        Raya()
        Campo(valor, { valor = it }, "Escribe algo para probarla", Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp), unaLinea = true)
    }
}

/** Lo que el motor sacó de las uniones, palabras y frases. Dice también cuáles conviene repetir. */
@Composable
private fun Aprendido(p: Perfil) {
    val n = LocalNucleo.current
    val datos by produceState<org.json.JSONObject?>(null, p.modificado) { value = runCatching { Motor.json("analizar_cursiva_json", n.tipografias.carpeta(p.id).absolutePath) }.getOrNull() }
    val o = datos ?: return
    val uniones = o.optInt("uniones")
    val mal = o.optJSONArray("descartadas").textos()
    val texto = "Aprendió $uniones uniones de ${o.optInt("palabras")} palabras" + (o.optJSONArray("pares").textos().take(14).joinToString(", ").let { if (it.isEmpty()) "." else ": $it." })
    Text(texto, style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 12.dp))
    if (mal.isNotEmpty()) Mensaje("No se pudieron seguir: ${mal.distinct().joinToString(", ") { "«$it»" }}. Repítelas sin levantar la mano entre letras.", Modifier.padding(top = 10.dp))
}
