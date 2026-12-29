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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.textos
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Contador
import com.typeflow.app.ui.Desplazable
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
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Subtitulo
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.margenInferior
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
        Desplazable {
            Grupo {
                Fila("Mis tipografías", { nav.ir(Pantalla.Tipografias) }, icono = Iconos.Tipografia, detalle = "Ver, completar, elegir, duplicar o borrar", dato = "${perfiles.size + 2}")
                Raya()
                Fila("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, icono = Iconos.TipografiaNueva, detalle = "Desde fotos de tu letra o dibujándola aquí")
                Raya()
                Fila("Comparar tipografías", { nav.ir(Pantalla.Comparar) }, icono = Iconos.Comparar, detalle = "Lado a lado: letras, variantes, espaciado y qué corregir")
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
        Desplazable(abajo = margenInferior()) {
            ListaTipografias()
        }
    }
}

/**
 * Tipografías para elegir y administrar. Es la misma lista en «Mis tipografías» y en «Ajustes de escritura»;
 * ahí va [dentro] de la sección Tipografía, con sus títulos un escalón más abajo.
 */
@Composable
internal fun ListaTipografias(dentro: Boolean = false, onElegida: () -> Unit = {}) {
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
        if (dentro) Subtitulo("Creadas por ti") else Seccion("Creadas por ti")
        if (propias.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.hundido).padding(16.dp)) {
                Text("Todavía no hay ninguna. Toma fotos de tu letra o dibújala aquí, y la app escribirá con ella.", style = Tf.t.cuerpo, color = Tf.c.suave)
                BotonLinea("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, Modifier.padding(top = 12.dp), Iconos.TipografiaNueva)
            }
        } else propias.sortedByDescending { it.modificado }.forEach { p ->
            val ref = RefTipografia(true, p.id)
            val (hechas, total) = Practica.avance(p)
            TarjetaTipografia(
                ref, p.nombre, (if (p.esCursiva) "Cursiva" else "Molde") + if (Practica.terminada(p)) ", completa" else ", $hechas de $total muestras", estilo.tipografia == ref, estilo.tinta, p.modificado,
                vacia = p.total == 0,
                onElegir = {
                    if (p.total == 0) { avisar("«${p.nombre}» todavía no tiene letras. Practica algunas para poder usarla."); nav.ir(Pantalla.Perfil, p.id) } else elegir(ref)
                },
                menu = {
                    Menu(
                        listOf(
                            OpcionMenu("Ver y completar", Iconos.Practicar) { nav.ir(Pantalla.Perfil, p.id) },
                            OpcionMenu("Agregar desde fotos", Iconos.Camara) { nav.ir(Pantalla.LetrasDeFoto, p.id) },
                            OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = p },
                            OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.tipografias.duplicar(p.id)?.let { avisar("Se creó «${it.nombre}»") } } },
                            OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = p }
                        ), descripcion = "Opciones de ${p.nombre}"
                    )
                }
            )
        }
        if (propias.isNotEmpty()) BotonLinea("Crear tipografía", { nav.ir(Pantalla.NuevaTipografia) }, Modifier.fillMaxWidth(), Iconos.TipografiaNueva)
        if (dentro) Subtitulo("Incluidas", Modifier.padding(top = 8.dp)) else Seccion("Incluidas", Modifier.padding(top = 8.dp))
        incluidas.forEach { nombre ->
            val ref = RefTipografia(false, nombre)
            TarjetaTipografia(ref, Tipografias.nombreIncluida(nombre), "Molde, escrita a mano", estilo.tipografia == ref, estilo.tinta, null, vacia = false, onElegir = { elegir(ref) })
        }
    }
    renombrar?.let { p ->
        DialogoTexto("Renombrar tipografía", p.nombre, "Nombre", "Renombrar", { v -> renombrar = null; alcance.launch { n.tipografias.renombrar(p.id, v) } }, { renombrar = null })
    }
    eliminar?.let { p ->
        DialogoConfirmar(
            "¿Eliminar «${p.nombre}»?", "Se borra con todo lo que tiene (${if (p.total == 1) "1 muestra" else "${p.total} muestras"}). Los trabajos que ya hiciste con ella se conservan igual y se pueden seguir editando.", "Eliminar",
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
    var variantes by rememberSaveable { mutableStateOf(Practica.POR_SIGNO) }
    var conFotos by rememberSaveable { mutableStateOf(true) }
    val molde by produceState<List<com.typeflow.app.lienzo.Trazo>?>(null) { value = runCatching { n.guias(Perfil.MOLDE) }.getOrNull()?.let { g -> enFila(listOf("A", "a", "B", "b"), g) } }
    val cursiva by produceState<List<com.typeflow.app.lienzo.Trazo>?>(null) { value = runCatching { n.guiaPalabra("hola") }.getOrNull()?.first }

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra("Crear tipografía", { nav.atras() })
        Desplazable(Modifier.weight(1f)) {
            Text("Nombre", style = Tf.t.etiqueta, color = Tf.c.suave)
            Campo(
                nombre, { nombre = it }, "Mi letra", unaLinea = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(15.dp).testTag("nombre")
            )
            Text("Tipo de letra", style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
            OpcionEstilo("Letra de molde", "Cada letra separada de las demás.", estilo == Perfil.MOLDE, molde) { estilo = Perfil.MOLDE }
            Spacer(Modifier.height(10.dp))
            OpcionEstilo("Letra cursiva", "Letras según su lugar en la palabra, uniones, palabras y frases. La app aprende cómo las enlazas.", estilo == Perfil.CURSIVA, cursiva) { estilo = Perfil.CURSIVA }
            Grupo(Modifier.padding(top = 18.dp)) {
                Contador("Variantes de cada signo", variantes, Practica.MINIMO..Practica.MAXIMO, { variantes = it }, detalle = "La app las alterna para que dos letras iguales nunca salgan idénticas")
            }
            Text("Cómo quieres empezar", style = Tf.t.etiqueta, color = Tf.c.suave, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
            OpcionInicio(Iconos.Camara, "Con fotos de mi letra", "Escribe en papel, toma una o varias fotos y la app separa cada letra, número y signo.", conFotos) { conFotos = true }
            Spacer(Modifier.height(10.dp))
            OpcionInicio(Iconos.Lapiz, "Dibujándola aquí", "Con el dedo o con un lápiz táctil, un signo a la vez.", !conFotos) { conFotos = false }
            Text(
                "Todo se guarda sobre la marcha. Puedes juntar las dos formas, seguir otro día y usar la tipografía antes de terminarla: lo que falte sale con la letra que elijas en «Completar con».",
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 18.dp)
            )
        }
        Pie { BotonLapiz(
            if (conFotos) "Crear y agregar fotos" else "Crear y empezar a dibujar", {
                creando = true
                alcance.launch {
                    try {
                        val p = n.tipografias.crear(nombre.text, estilo, variantes)
                        nav.reemplazar(Pantalla.Perfil, p.id)
                        if (conFotos) nav.ir(Pantalla.LetrasDeFoto, p.id) else nav.ir(Pantalla.Captura, p.id, Practica.grupos(p)[0].ejercicios[0].clave)
                    } finally { creando = false }
                }
            }, Modifier.weight(1f).testTag("crear"), ocupado = creando
        ) }
    }
}

@Composable
private fun OpcionInicio(icono: androidx.compose.ui.graphics.vector.ImageVector, titulo: String, detalle: String, elegida: Boolean, onClick: () -> Unit) {
    val c = Tf.c
    Row(
        Modifier.fillMaxWidth().clip(Pieza).background(c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) c.azul else c.linea, Pieza)
            .selectable(selected = elegida, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icono, null, Modifier.size(26.dp), tint = if (elegida) c.azul else c.suave)
        Column(Modifier.weight(1f).padding(start = 15.dp)) {
            Text(titulo, style = Tf.t.fuerte, color = c.texto)
            Text(detalle, style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(top = 2.dp))
        }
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
    val estilo by n.ajustes.estilo.collectAsState()
    val p = todas.firstOrNull { it.id == id }
    if (p == null) {
        Column(Modifier.fillMaxSize()) { Barra("Tipografía", { nav.atras() }); Vacio("Esta tipografía ya no existe", "Puede que la hayas eliminado.", icono = Iconos.Tipografia) }
        return
    }
    val ref = RefTipografia(true, id)
    var renombrar by remember { mutableStateOf(false) }
    var eliminar by remember { mutableStateOf(false) }
    var elegirReferencia by remember { mutableStateOf(false) }
    var fuente by remember { mutableStateOf(false) }
    var filtro by rememberSaveable { mutableStateOf<Avance?>(null) }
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
        val lista = Practica.necesarios(p)
        fun cuantos(a: Avance) = lista.count { Practica.estado(p, it) == a }
        RejillaPractica(p, Modifier.weight(1f), filtro, completar = true) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.animateContentSize()) {
                    if (p.total > 0) Prueba(p, ref, estilo.tinta)
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Progreso(hechas / total.toFloat(), Modifier.weight(1f))
                        Text("$hechas de $total", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(start = 12.dp))
                    }
                    // cómo va cada signo necesario; tocar uno deja en la rejilla solo esos
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Avance.Completo to "completos", Avance.Incompleto to "a medias", Avance.Pendiente to "sin empezar").forEach { (a, t) ->
                            Cuenta(cuantos(a), t, a, filtro == a, Modifier.weight(1f)) { filtro = if (filtro == a) null else a }
                        }
                    }
                    val sigue = Practica.siguiente(p)
                    if (sigue != null) {
                        BotonLapiz(if (hechas == 0) "Empezar a dibujar" else "Completar: sigue «${Practica.rotulo(sigue)}»", { nav.ir(Pantalla.Captura, id, sigue.clave + COMPLETAR) }, Modifier.fillMaxWidth().padding(top = 14.dp).testTag("completar"), Iconos.Lapiz)
                        BotonLinea("Agregar desde fotos", { nav.ir(Pantalla.LetrasDeFoto, id) }, Modifier.fillMaxWidth().padding(top = 10.dp), Iconos.Camara)
                    }
                    if (p.total > 0) {
                        if (estilo.tipografia == ref) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Iconos.Listo, null, Modifier.size(20.dp), tint = Tf.c.azul); Text("Es la letra con la que escribes ahora", style = Tf.t.nota, color = Tf.c.azul, modifier = Modifier.padding(start = 8.dp)) }
                        else BotonLinea("Escribir con esta letra", { n.ajustes.cambiarEstilo { it.copy(tipografia = ref) }; avisar("Ahora escribes con «${p.nombre}»") }, Modifier.fillMaxWidth().padding(top = 10.dp), icono = Iconos.Listo)
                    }
                    Grupo(Modifier.padding(top = 16.dp)) {
                        Contador("Variantes de cada signo", p.variantes, Practica.MINIMO..Practica.MAXIMO, { v -> alcance.launch { n.tipografias.variantes(id, v) } }, detalle = "Con menos, las que ya tengas se conservan")
                        Raya()
                        if (p.esCursiva) {
                            Interruptor("Letras conectadas", p.conectada, { v -> alcance.launch { n.tipografias.conectar(id, v) } }, detalle = if (p.conectada) "Cada palabra se escribe sin levantar la mano" else "Letras cursivas separadas entre sí")
                            Raya()
                        }
                        Fila("Completar con", { elegirReferencia = true }, detalle = "De aquí salen los signos que falten, y la guía al dibujarlos", dato = n.tipografias.nombreDe(n.tipografias.referencia(p)))
                        if (p.total > 0) {
                            Raya()
                            Fila("Comparar", { nav.ir(Pantalla.Comparar, id) }, detalle = "Con otra tipografía o letra por letra, para ver qué conviene corregir")
                            Raya()
                            Fila("Usar en otras apps", { fuente = true }, detalle = "Crea un archivo de fuente (.ttf) con tu letra")
                        }
                    }
                    if (p.esCursiva && p.conteos.keys.any { it.startsWith("union_") || it.startsWith("palabra_") || it.startsWith("frase_") }) Aprendido(p)
                }
            }
        }
    }
    if (elegirReferencia) PanelCompletarCon(p) { elegirReferencia = false }
    if (fuente) PanelFuente(p) { fuente = false }
    if (renombrar) DialogoTexto("Renombrar tipografía", p.nombre, "Nombre", "Renombrar", { v -> renombrar = false; alcance.launch { n.tipografias.renombrar(id, v) } }, { renombrar = false })
    if (eliminar) DialogoConfirmar(
        "¿Eliminar «${p.nombre}»?", "Se borra con todo lo que tiene (${if (p.total == 1) "1 muestra" else "${p.total} muestras"}). Los trabajos que ya hiciste con ella se conservan igual y se pueden seguir editando.", "Eliminar",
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

/** Cuántos signos van completos, a medias o sin empezar. */
@Composable
private fun Cuenta(n: Int, texto: String, a: Avance, elegida: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Tf.c
    val tono = when (a) { Avance.Completo -> c.texto; Avance.Incompleto -> c.lapiz; Avance.Pendiente -> c.tenue }
    Column(
        modifier.clip(RoundedCornerShape(11.dp)).background(if (elegida) c.azulTinte else c.superficie).border(1.dp, if (elegida) c.azul else c.linea, RoundedCornerShape(11.dp))
            .clickable(onClickLabel = if (elegida) "Ver todos" else "Ver solo estos", onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 14.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(tono))
            Text("$n", style = Tf.t.seccion, color = c.texto, modifier = Modifier.padding(start = 8.dp))
        }
        Text(texto, style = Tf.t.nota, color = c.suave, maxLines = 1)
    }
}

/**
 * «Completar con»: de qué letra salen los signos que faltan y la guía al dibujarlos. Se elige entre las tipografías de la persona;
 * mientras no tenga otra, entre los dos modelos, que no se usan en ningún otro lugar.
 */
@Composable
internal fun PanelCompletarCon(p: Perfil, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val alcance = rememberCoroutineScope()
    val actual = n.tipografias.referencia(p)
    val propias = n.tipografias.paraCompletar(p)
    // lo que ya estaba elegido sigue a la vista aunque ahora haya otras opciones
    val modelos = listOf(Tipografias.MODELO + Perfil.MOLDE, Tipografias.MODELO + Perfil.CURSIVA)
    val opciones = propias.map { Tipografias.PROPIA + it.id }.ifEmpty { modelos }.let { l -> if (actual in l) l else l + actual }
    Panel("Completar con", onCerrar) {
        Text(
            if (propias.isEmpty()) "Todavía no tienes otra tipografía, así que puedes apoyarte en uno de estos dos modelos." else "Los signos que falten en «${p.nombre}» se escriben con la letra que elijas, y al dibujarlos la verás de guía.",
            style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(bottom = 12.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            opciones.forEach { o ->
                val elegida = o == actual
                Column(
                    Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(if (elegida) 2.dp else 1.dp, if (elegida) Tf.c.azul else Tf.c.linea, Pieza)
                        .selectable(selected = elegida, role = Role.RadioButton) { alcance.launch { n.tipografias.respaldar(p.id, o); onCerrar() } }
                ) {
                    TiraDeReferencia(n, o, FRASE)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(n.tipografias.nombreDe(o), style = Tf.t.fuerte, color = Tf.c.texto, modifier = Modifier.weight(1f))
                        if (elegida) Icon(Iconos.Listo, "Elegida", Modifier.size(20.dp), tint = Tf.c.azul)
                    }
                }
            }
        }
    }
}

/** Escribir lo que sea y verlo con esta letra. */
@Composable
private fun Prueba(p: Perfil, ref: RefTipografia, tinta: String) {
    val n = LocalNucleo.current
    var valor by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var texto by rememberSaveable { mutableStateOf(FRASE) }
    LaunchedEffect(valor.text) { delay(350); texto = valor.text.trim().ifEmpty { FRASE } }
    Column(Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza)) {
        TiraEscrita(n, ref, texto, tinta, renglones = 2, firma = p.modificado, guardar = false)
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
