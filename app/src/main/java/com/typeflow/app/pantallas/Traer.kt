package com.typeflow.app.pantallas

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Respaldo
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.launch

/** Así se identifica ante Android la primera versión de prueba. Desde la 2.0, las de prueba son otra app y no se instalan encima de ella. */
private const val ANTERIOR = "com.typeflow.app"

internal class Recuperacion(val enCurso: Boolean, val elegir: () -> Unit)

/** Elegir el archivo de una copia y agregar lo que traiga, sin tocar lo que ya hay. */
@Composable
internal fun recordarRecuperacion(alTerminar: () -> Unit = {}): Recuperacion {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    var enCurso by remember { mutableStateOf(false) }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) n.alcance.launch {
            enCurso = true
            avisar("Recuperando la copia…")
            runCatching { n.respaldo.recuperar(uri) }
                .onSuccess { r ->
                    avisar(if (r.vacio) "Todo lo de esa copia ya estaba aquí" else loQueVolvio(r))
                    // también si se hizo desde Ajustes: Inicio ya no tiene que explicarlo
                    if (n.ajustes.dato("traer", "").isEmpty()) n.ajustes.guardarDato("traer", "listo")
                    alTerminar()
                }
                .onFailure { avisar(if (it is IllegalArgumentException) it.message.orEmpty() else mensajeDe(it, "No se pudo leer ese archivo.")) }
            enCurso = false
        }
    }
    return Recuperacion(enCurso) { elegir.launch(arrayOf("application/zip", "application/octet-stream")) }
}

private fun loQueVolvio(r: Respaldo.Resumen): String {
    val l = listOf(Triple(r.tipografias, "tipografía", "tipografías"), Triple(r.fondos, "hoja", "hojas"), Triple(r.trabajos, "trabajo", "trabajos"), Triple(r.audios, "grabación", "grabaciones"), Triple(r.escaneos, "escaneo", "escaneos"))
        .filter { it.first > 0 }.map { (n, uno, varios) -> "$n ${if (n == 1) uno else varios}" }
    return "Recuperado: " + if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " y " + l.last()
}

/** Mientras la versión anterior siga en el teléfono, Inicio explica cómo traer lo que tiene. Se quita al cerrarlo. */
@Composable
internal fun TraerDeLaAnterior(modifier: Modifier = Modifier) {
    val n = LocalNucleo.current
    val contexto = LocalContext.current
    val c = Tf.c
    // vacío: por hacer; «listo»: ya se trajo; «no»: se cerró el aviso
    var paso by remember { mutableStateOf(n.ajustes.dato("traer", "")) }
    val abrir = remember { if (contexto.packageName == ANTERIOR) null else contexto.packageManager.getLaunchIntentForPackage(ANTERIOR) }
    val copia = recordarRecuperacion { paso = "listo" }
    if (abrir == null || paso == "no") return
    Column(modifier.fillMaxWidth().testTag("traer").clip(Pieza).background(c.lapizTinte).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (paso == "listo") "Lo que tenías ya está aquí" else "Trae lo que ya tenías", style = Tf.t.fuerte, color = c.texto, modifier = Modifier.weight(1f))
            BotonIcono(Iconos.Cerrar, "Cerrar aviso", { paso = "no"; n.ajustes.guardarDato("traer", "no") }, Modifier.offset(x = 12.dp), tinte = c.suave)
        }
        Text(
            if (paso == "listo") "Revisa que no falte nada. Después puedes desinstalar la TypeFlow anterior."
            else "Tus tipografías y documentos siguen en la TypeFlow anterior. Ábrela, entra a Ajustes y toca «Guardar una copia». Luego vuelve y elige aquí ese archivo.",
            style = Tf.t.nota, color = c.texto
        )
        if (paso != "listo") Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonLinea("Abrirla", { runCatching { contexto.startActivity(abrir) } }, Modifier.weight(1f))
            BotonLinea(if (copia.enCurso) "Recuperando…" else "Elegir la copia", copia.elegir, Modifier.weight(1f), habilitado = !copia.enCurso)
        }
    }
}
