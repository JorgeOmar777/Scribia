package com.typeflow.app.pantallas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.ConMargenes
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Etiqueta
import com.typeflow.app.ui.Ficha
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.MarcoHoja
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.launch

/** Mis trabajos: todo lo que se ha generado, con su aspecto y su configuración. */
@Composable
internal fun PantallaTrabajos() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val todos by n.trabajos.todos.collectAsState(null)
    var filtro by rememberSaveable { mutableStateOf("") }
    var busca by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    Column(Modifier.fillMaxSize()) {
        Barra("Mis trabajos")
        val lista = todos ?: return@Column
        if (lista.isEmpty()) {
            Vacio(
                "Aquí se guarda lo que escribas", "Cada texto, cálculo y nota queda con su letra, su lápiz y su hoja, listo para seguir editándolo.",
                icono = Iconos.Trabajos, accion = "Crear texto", onAccion = { nav.ir(Pantalla.CrearTexto) }
            )
            return@Column
        }
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Iconos.Buscar, null, Modifier.size(20.dp), tint = Tf.c.suave)
            Campo(busca, { busca = it }, "Buscar por título o contenido", Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 13.dp).testTag("buscar"), unaLinea = true)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to "Todos", Tipo.TEXTO to "Textos", Tipo.CALCULO to "Matemáticas", Tipo.NOTA to "Notas").forEach { (id, nombre) -> Ficha(nombre, filtro == id, { filtro = id }) }
        }
        val q = busca.text.trim()
        val visibles = lista.filter { (filtro.isEmpty() || it.tipo == filtro) && (q.isEmpty() || it.titulo.contains(q, true) || it.texto.contains(q, true)) }
        if (visibles.isEmpty()) Vacio("Nada con esos filtros", if (q.isEmpty()) "Todavía no hay trabajos de este tipo." else "Ningún trabajo contiene «$q».", icono = Iconos.Buscar)
        else RejillaTrabajos(visibles, Modifier.weight(1f))
    }
}

@Composable
internal fun RejillaTrabajos(lista: List<Trabajo>, modifier: Modifier = Modifier) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    var renombrar by remember { mutableStateOf<Trabajo?>(null) }
    var eliminar by remember { mutableStateOf<Trabajo?>(null) }
    // debajo siempre hay una barra o un botón, que ya deja libre la zona de gestos del teléfono
    ConMargenes(modifier.fillMaxWidth(), arriba = 0.dp, abajo = 28.dp) { margenes -> LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = margenes,
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(lista, key = { it.id }) { t ->
            Column(Modifier.animateItem().clip(com.typeflow.app.ui.Hoja).clickable { nav.ir(if (t.tipo == Tipo.NOTA) Pantalla.Nota else Pantalla.Documento, t.id.toString()) }) {
                MarcoHoja(Modifier.fillMaxWidth().aspectRatio(0.9f)) {
                    ArchivoImagen(n.trabajos.miniatura(t), t.modificado, null, Modifier.fillMaxSize(), ContentScale.Crop)
                    if (t.paginas > 1) Etiqueta("${t.paginas} pág.", Modifier.align(Alignment.BottomEnd).padding(7.dp), Tf.c.texto, Tf.c.superficie)
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(top = 9.dp)) {
                        Text(t.titulo, style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(cuando(t.modificado), style = Tf.t.pie, color = Tf.c.suave, modifier = Modifier.padding(top = 3.dp))
                    }
                    Menu(
                        listOf(
                            OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = t },
                            OpcionMenu("Duplicar", Iconos.Duplicar) { alcance.launch { n.trabajos.duplicar(t.id); avisar("Se guardó una copia") } },
                            OpcionMenu("Eliminar", Iconos.Eliminar, peligro = true) { eliminar = t }
                        ), descripcion = "Opciones de ${t.titulo}"
                    )
                }
            }
        }
    } }
    renombrar?.let { t -> DialogoTexto("Renombrar", t.titulo, "Título", "Renombrar", { v -> renombrar = null; alcance.launch { n.trabajos.renombrar(t.id, v) } }, { renombrar = null }) }
    eliminar?.let { t ->
        DialogoConfirmar("¿Eliminar «${t.titulo}»?", "Ya no se podrá abrir ni editar. Lo que hayas exportado a tu galería se conserva.", "Eliminar", { eliminar = null; alcance.launch { n.trabajos.eliminar(t.id); avisar("Se eliminó") } }, { eliminar = null })
    }
}
