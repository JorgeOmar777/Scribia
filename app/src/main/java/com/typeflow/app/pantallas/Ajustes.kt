package com.typeflow.app.pantallas

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.Desplazable
import com.typeflow.app.ui.Fila
import com.typeflow.app.ui.Grupo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Seccion
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.margenInferior
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun PantallaAjustes() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val tema by n.ajustes.tema.collectAsState()
    val alta by n.ajustes.altaDefinicion.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    var soloLapiz by remember { mutableStateOf(n.ajustes.soloLapiz) }
    val avisar = LocalAvisar.current
    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) n.alcance.launch {
            avisar("Guardando la copia…")
            runCatching { n.respaldo.guardar(uri) }.onSuccess { avisar("Copia guardada") }.onFailure { avisar(mensajeDe(it, "No se pudo guardar la copia. Revisa que haya espacio libre.")) }
        }
    }
    val recuperar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) n.alcance.launch {
            avisar("Recuperando la copia…")
            runCatching { n.respaldo.recuperar(uri) }
                .onSuccess { r -> avisar(if (r.vacio) "Todo lo de esa copia ya estaba aquí" else loQueVolvio(r)) }
                .onFailure { avisar(if (it is IllegalArgumentException) it.message.orEmpty() else mensajeDe(it, "No se pudo leer ese archivo.")) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Barra("Ajustes")
        Desplazable {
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
                Fila("Papelera", { nav.ir(Pantalla.Papelera) }, icono = Iconos.Eliminar, detalle = "Lo que eliminaste en los últimos ${com.typeflow.app.datos.Biblioteca.DIAS} días")
                Raya()
                Fila("Guardar una copia", { guardar.launch("TypeFlow copia ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.zip") }, icono = Iconos.Descargar, detalle = "Letras, hojas, trabajos, grabaciones e historial en un archivo")
                Raya()
                Fila("Recuperar una copia", { recuperar.launch(arrayOf("application/zip", "application/octet-stream")) }, icono = Iconos.Reiniciar, detalle = "Agrega lo que falte sin borrar lo que ya tienes")
            }
            Text(
                "Tus trabajos, notas y grabaciones viven solo en este teléfono. Lo único que TypeFlow manda a Internet es la parte de la foto que pides leer al escanear, y no se guarda. Si usas la copia de seguridad de Android, tus tipografías, tus hojas y los ajustes van en ella.",
                style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 10.dp)
            )
            Seccion("Acerca de", Modifier.padding(top = 20.dp, bottom = 6.dp))
            Grupo {
                Fila("Ver la guía otra vez", { nav.ir(Pantalla.Guia, "", "ajustes") }, icono = Iconos.Practicar, detalle = "Un recorrido corto por lo principal, para probarlo")
                Raya()
                Fila("Versión", null, dato = BuildConfig.VERSION_NAME)
                Raya()
                Fila("Licencias", { nav.ir(Pantalla.Licencias) }, icono = Iconos.Info)
            }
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
        Desplazable(abajo = margenInferior()) {
            textos.forEach { (nombre, texto) ->
                Text(nombre, style = Tf.t.seccion, color = Tf.c.texto, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Text(texto, style = Tf.t.nota, color = Tf.c.suave)
            }
        }
    }
}

private fun loQueVolvio(r: com.typeflow.app.datos.Respaldo.Resumen): String {
    val l = listOf(Triple(r.tipografias, "tipografía", "tipografías"), Triple(r.fondos, "hoja", "hojas"), Triple(r.trabajos, "trabajo", "trabajos"), Triple(r.audios, "grabación", "grabaciones"), Triple(r.escaneos, "escaneo", "escaneos"))
        .filter { it.first > 0 }.map { (n, uno, varios) -> "$n ${if (n == 1) uno else varios}" }
    return "Recuperado: " + if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " y " + l.last()
}
