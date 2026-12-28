package com.typeflow.app.pantallas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.typeflow.app.BuildConfig
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PantallaAjustes() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val tema by n.ajustes.tema.collectAsState()
    val alta by n.ajustes.altaDefinicion.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    var soloLapiz by remember { mutableStateOf(n.ajustes.soloLapiz) }
    Column(Modifier.fillMaxSize()) {
        Barra("Ajustes")
        Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = ANCHO_MAXIMO.dp).padding(horizontal = 20.dp, vertical = 4.dp)) {
            Seccion("Escritura", Modifier.padding(bottom = 6.dp))
            Grupo {
                Fila("Ajustes de escritura", { nav.ir(Pantalla.Escritura, Tipo.TEXTO) }, icono = Iconos.Ajustes, detalle = "Tipografía, lápiz y tinta, hoja, tamaño, márgenes")
                Raya()
                Fila("Tipografía", { nav.ir(Pantalla.Tipografias) }, icono = Iconos.Tipografia, dato = n.trabajos.nombreTipografia(estilo.tipografia))
                Raya()
                Fila("Mis fondos", { nav.ir(Pantalla.Fondos) }, icono = Iconos.Fondo, dato = n.fondos.buscar(estilo.fondo)?.nombre)
                Raya()
                Interruptor("Free Notes: escribir solo con lápiz táctil", soloLapiz, { soloLapiz = it; n.ajustes.soloLapiz = it }, detalle = "Los dedos y la palma no dejan marcas; sirven para mover la hoja")
            }
            Seccion("Apariencia", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Segmentos(listOf("sistema" to "Del teléfono", "claro" to "Claro", "oscuro" to "Oscuro"), tema, { n.ajustes.elegirTema(it) })
            Seccion("Exportar", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo { Interruptor("Imágenes en alta definición", alta, { n.ajustes.elegirAlta(it) }, detalle = "PNG a 300 puntos por pulgada en vez de 200") }
            Seccion("Tus datos", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo {
                Fila("Escaneos recientes", { nav.ir(Pantalla.Escaneos) }, icono = Iconos.Escaneo, detalle = "Abrir, corregir o borrar el historial")
                Raya()
                Fila("Mis trabajos", { nav.ir(Pantalla.Trabajos) }, icono = Iconos.Trabajos)
            }
            Text(
                "Tus letras, fondos y trabajos viven solo en este teléfono. Lo único que sale a internet es la parte de la foto que mandas leer al escanear, y no se guarda.",
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 10.dp)
            )
            Seccion("Acerca de", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo {
                Fila("Versión", null, dato = BuildConfig.VERSION_NAME)
                Raya()
                Fila("Licencias", { nav.ir(Pantalla.Licencias) }, icono = Iconos.Info)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
internal fun PantallaLicencias() {
    val nav = LocalNavegador.current
    val context = LocalContext.current
    val textos by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) {
            context.assets.list("licencias").orEmpty().sorted().map { f -> f.substringBeforeLast('.').replace('_', ' ') to context.assets.open("licencias/$f").bufferedReader().use { it.readText() } }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Barra("Licencias", { nav.atras() })
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
            textos.forEach { (nombre, texto) ->
                Text(nombre, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Text(texto, style = Tf.t.nota, color = Tf.c.suave)
            }
        }
    }
}
