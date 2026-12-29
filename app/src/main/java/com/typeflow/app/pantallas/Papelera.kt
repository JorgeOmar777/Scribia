package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Biblioteca.Eliminado
import com.typeflow.app.datos.Cosa
import com.typeflow.app.ui.ANCHO_LECTURA
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.margenInferior
import kotlinx.coroutines.launch

/** Lo eliminado, mientras todavía se puede recuperar. */
@Composable
internal fun PantallaPapelera() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val cosas by n.biblioteca.papelera.collectAsState(null)
    var abierta by remember { mutableStateOf<String?>(null) }
    var borrar by remember { mutableStateOf<List<Eliminado>>(emptyList()) }
    fun restaurar(e: Eliminado) { n.alcance.launch { n.biblioteca.restaurar(e); avisar.con("«${e.nombre}» está de vuelta", Iconos.Restaurar) } }
    Column(Modifier.fillMaxSize()) {
        Barra("Papelera", { nav.atras() }) {
            cosas?.takeIf { it.isNotEmpty() }?.let { l -> BotonTexto("Vaciar", { borrar = l }, peligro = true) }
        }
        val lista = cosas ?: return@Column
        if (lista.isEmpty()) { Vacio("La papelera está vacía", "Lo que elimines espera aquí ${Biblioteca.DIAS} días por si cambias de opinión.", icono = Iconos.Eliminar); return@Column }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 12.dp, bottom = margenInferior())) {
                items(lista, key = { it.clave }) { e ->
                    Column(Modifier.animateItem().testTag("eliminado_${e.nombre}")) {
                        val carpeta = e as? Eliminado.DeCarpeta
                        Row(
                            Modifier.fillMaxWidth().then(if (carpeta != null && carpeta.trabajos.isNotEmpty()) Modifier.clickable { abierta = if (abierta == e.clave) null else e.clave } else Modifier).padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (e) {
                                is Eliminado.DeCarpeta -> Dibujado(Cosa.DeCarpeta(e.c), n, Modifier.width(48.dp).height(56.dp), e.trabajos.size)
                                is Eliminado.DeTrabajo -> Dibujado(Cosa.DeTrabajo(e.t), n, Modifier.width(48.dp).height(56.dp), 0)
                                is Eliminado.DeAudio -> Box(Modifier.width(48.dp).height(56.dp), contentAlignment = Alignment.Center) { Icon(Iconos.Microfono, null, Modifier.size(28.dp), tint = Tf.c.suave) }
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(e.nombre, style = Tf.t.fuerte, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(descripcion(e), "se eliminó ${cuando(e.cuando)}").joinToString(", ").replaceFirstChar { it.uppercase() }, style = Tf.t.nota, color = Tf.c.suave)
                                Text(quedan(e.cuando), style = Tf.t.pie, color = Tf.c.tenue, modifier = Modifier.padding(top = 2.dp))
                            }
                            BotonIcono(Iconos.Restaurar, "Restaurar «${e.nombre}»", { restaurar(e) })
                            BotonIcono(Iconos.Eliminar, "Eliminar «${e.nombre}» para siempre", { borrar = listOf(e) }, tinte = Tf.c.goma)
                        }
                        AnimatedVisibility(abierta == e.clave && carpeta != null) {
                            Column(Modifier.padding(start = 62.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                carpeta?.trabajos.orEmpty().forEach { t ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(t.titulo, style = Tf.t.nota, color = Tf.c.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        BotonTexto("Sacar solo este", { n.alcance.launch { n.biblioteca.rescatar(t); avisar.con("«${t.titulo}» está de vuelta", Iconos.Restaurar) } })
                                    }
                                }
                            }
                        }
                        Raya()
                    }
                }
            }
        }
    }
    if (borrar.isNotEmpty()) {
        val l = borrar
        val uno = l.singleOrNull()
        DialogoConfirmar(
            if (uno != null) "¿Eliminar «${uno.nombre}» para siempre?" else "¿Vaciar la papelera?",
            if (uno is Eliminado.DeCarpeta && uno.trabajos.isNotEmpty()) "Se borra con todo lo que tiene dentro y ya no se podrá recuperar." else if (uno != null) "Ya no se podrá recuperar." else "Se borran ${l.size} elementos y ya no se podrán recuperar.",
            "Eliminar para siempre", { borrar = emptyList(); n.alcance.launch { l.forEach { n.biblioteca.eliminar(it) }; avisar(if (uno != null) "Eliminado para siempre" else "Papelera vacía") } }, { borrar = emptyList() }
        )
    }
}

private fun descripcion(e: Eliminado): String? = when (e) {
    is Eliminado.DeCarpeta -> "carpeta" + listOfNotNull(
        e.trabajos.size.takeIf { it > 0 }?.let { if (it == 1) "1 documento" else "$it documentos" }, e.subcarpetas.takeIf { it > 0 }?.let { if (it == 1) "1 subcarpeta" else "$it subcarpetas" }
    ).joinToString(" y ").let { if (it.isEmpty()) " vacía" else " con $it" }
    is Eliminado.DeTrabajo -> nombreDeTipo(e.t).lowercase()
    is Eliminado.DeAudio -> "grabación"
}

private fun quedan(cuando: Long): String {
    val d = Biblioteca.DIAS - ((System.currentTimeMillis() - cuando) / 86_400_000L).toInt()
    return if (d <= 0) "Se borra hoy" else if (d == 1) "Se borra mañana" else "Se borra en $d días"
}
