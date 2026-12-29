package com.typeflow.app.pantallas

import android.content.ActivityNotFoundException
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Exportar
import com.typeflow.app.datos.Perfil
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonLinea
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Tf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Convierte una tipografía en archivo de fuente y la enseña ya convertida: la muestra la escribe Android con ese archivo, no el motor de la app. */
@Composable
internal fun PanelFuente(p: Perfil, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var va by remember { mutableStateOf(0 to 0) }
    var hecha by remember { mutableStateOf<Pair<Exportar.Fuente, FontFamily>?>(null) }
    var falla by remember { mutableStateOf<String?>(null) }
    var prueba by remember { mutableStateOf(TextFieldValue("Así se ve mi letra en otras apps")) }
    LaunchedEffect(p.id) {
        try {
            val f = n.exportar.crearFuente(refAJson(n, RefTipografia(true, p.id)), p.nombre) { i, de -> va = i to de }
            hecha = f to FontFamily(Typeface.createFromFile(f.archivo))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.e("TypeflowFuente", "No se pudo crear la fuente", e)
            falla = mensajeDe(e, "No se pudo crear la fuente. Inténtalo otra vez.")
        }
    }
    Panel("Usar en otras apps", onCerrar) {
        Text("«${p.nombre}» como archivo de fuente (.ttf). En una computadora se abre y se instala; en el teléfono se agrega desde las apps que aceptan fuentes propias.", style = Tf.t.nota, color = Tf.c.suave)
        falla?.let { Mensaje(it, Modifier.padding(top = 14.dp), error = true) }
        AnimatedContent(hecha, Modifier.padding(top = 16.dp), label = "fuente") { h ->
            if (h == null) {
                if (falla == null) Column(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
                    Progreso(if (va.second == 0) 0f else va.first / va.second.toFloat())
                    Text(if (va.second == 0) "Preparando tus letras" else "Dando forma a ${va.first} de ${va.second} signos", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 10.dp))
                }
            } else Column {
                val (f, letra) = h
                Campo(
                    prueba, { prueba = it }, "Escribe algo para probarla",
                    Modifier.fillMaxWidth().clip(Pieza).background(Tf.c.superficie).border(1.dp, Tf.c.linea, Pieza).heightIn(min = 104.dp).padding(horizontal = 16.dp, vertical = 12.dp).testTag("probar_fuente"),
                    estilo = TextStyle(fontFamily = letra, fontSize = 30.sp, lineHeight = 44.sp)
                )
                Text(
                    "${f.signos} signos con ${f.formas} formas que se van turnando al escribir" + (if (f.enlazada) ", y letras enlazadas." else ".") +
                        (if (f.prestados.isEmpty()) "" else " Los que todavía no escribes (${f.prestados.size}) salen de «${n.tipografias.nombreDe(n.tipografias.referencia(p))}».") +
                        " Lleva la forma de tu letra con una pluma pareja: el lápiz, su grano y la presión solo salen en TypeFlow.",
                    style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(top = 10.dp)
                )
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotonLinea("Compartir", { try { contexto.startActivity(n.exportar.compartirFuente(f)) } catch (e: ActivityNotFoundException) { avisar("No hay ninguna app para compartir.") } }, Modifier.weight(1f), Iconos.Compartir)
                    BotonLapiz("Guardar", {
                        alcance.launch { runCatching { n.exportar.guardarFuente(f) }.onSuccess { onCerrar(); avisar(it) }.onFailure { if (it is CancellationException) throw it; falla = mensajeDe(it, "No se pudo guardar la fuente.") } }
                    }, Modifier.weight(1f).testTag("guardar_fuente"), Iconos.Descargar)
                }
            }
        }
    }
}
