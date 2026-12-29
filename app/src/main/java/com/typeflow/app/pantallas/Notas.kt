package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Vacio
import kotlinx.coroutines.launch

/** Free Notes: por un lado las notas y libretas, por otro las grabaciones. Los dos apartados pesan lo mismo. */
@Composable
internal fun PantallaNotas(apartado: String = "") {
    val nav = LocalNavegador.current
    var cual by rememberSaveable { mutableStateOf(apartado.ifEmpty { "notas" }) }
    Column(Modifier.fillMaxSize()) {
        Barra("Free Notes", { nav.atras() })
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Segmentos(listOf("notas" to "Notas", "audio" to "Audio"), cual, { cual = it }, Modifier.widthIn(max = 460.dp).padding(horizontal = 20.dp, vertical = 6.dp), iconos = listOf(Iconos.Nota, Iconos.Microfono))
        }
        AnimatedContent(cual, Modifier.weight(1f), label = "apartado", transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(90)) }) { c ->
            if (c == "audio") ApartadoAudio(Modifier.fillMaxSize()) else ApartadoNotas(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ApartadoNotas(modifier: Modifier) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todos by n.trabajos.todos.collectAsState(null)
    val carpetas by n.biblioteca.carpetas.collectAsState(emptyList())
    val dialogo = remember { DialogosDeCosas() }
    var creando by remember { mutableStateOf(false) }
    fun nueva() {
        if (creando) return
        creando = true
        alcance.launch {
            runCatching { n.trabajos.crearNota() }.onSuccess { nav.ir(Pantalla.Nota, it.id.toString()) }.onFailure { avisar(mensajeDe(it, "No se pudo crear la nota.")) }
            creando = false
        }
    }
    Column(modifier) {
        val notas = todos?.filter { it.tipo == Tipo.NOTA }
        when {
            notas == null -> Box(Modifier.weight(1f))
            notas.isEmpty() -> Vacio("Una hoja libre para lo que quieras", "Escribe y dibuja con el dedo o con lápiz táctil, pon fotos, figuras y textos, y guarda junto a ellos lo que se dijo en clase.", Modifier.weight(1f), Iconos.Nota)
            else -> RejillaTrabajos(notas, Modifier.weight(1f).padding(top = 8.dp))
        }
        Pie {
            BotonLinea("Libreta", { dialogo.nuevaLibretaEn = 0L }, Modifier.weight(0.8f), Iconos.Libreta)
            BotonLapiz("Nueva nota", { nueva() }, Modifier.weight(1.4f).testTag("nueva"), Iconos.PaginaNueva, ocupado = creando)
        }
    }
    Dialogos(dialogo, carpetas)
}
