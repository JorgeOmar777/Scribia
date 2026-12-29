package com.typeflow.app.pantallas

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.audio.Paquetes
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.nota.Marco
import com.typeflow.app.nota.Rasgo
import com.typeflow.app.nota.Renglones
import com.typeflow.app.nota.SesionNota
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Interruptor
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.Mensaje
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Segmentos
import com.typeflow.app.ui.Tf

/** Un renglón leído: sus trazos, cómo se ven, lo que puede decir y lo que la persona decide que dice. */
private class Leido(val rasgos: List<Rasgo>, val imagen: android.graphics.Bitmap?, val opciones: List<String>) { var texto by mutableStateOf(TextFieldValue(opciones.firstOrNull().orEmpty())) }

private enum class FaseDeLectura { Leyendo, Falta, Bajando, Listo, Fallo }

/**
 * De escritura a mano a texto. Primero enseña lo que entendió, renglón por renglón junto a lo escrito, para corregirlo;
 * nada cambia en la hoja hasta que se confirma, y aun entonces se puede deshacer.
 */
@Composable
internal fun ConvertirEscritura(s: SesionNota, onCerrar: () -> Unit) {
    val n = LocalNucleo.current
    val avisar = LocalAvisar.current
    val contexto = LocalContext.current
    val rasgos = remember { s.elegidos.filterIsInstance<Rasgo>() }
    var idioma by rememberSaveable { mutableStateOf(n.ajustes.dato("idioma_escritura", "es")) }
    var fase by remember { mutableStateOf(FaseDeLectura.Leyendo) }
    var problema by remember { mutableStateOf("") }
    var vez by remember { mutableIntStateOf(0) }
    var bajar by remember { mutableStateOf(false) }
    var conservar by rememberSaveable { mutableStateOf(false) }
    val leidos = remember { mutableStateListOf<Leido>() }
    val nombre = n.lector.idiomas.firstOrNull { it.id == idioma }?.nombre?.lowercase() ?: idioma

    LaunchedEffect(idioma, vez) {
        fase = FaseDeLectura.Leyendo; leidos.clear()
        try {
            if (!n.lector.listo(idioma)) {
                if (!bajar) { fase = FaseDeLectura.Falta; return@LaunchedEffect }
                fase = FaseDeLectura.Bajando
                n.lector.preparar(idioma)
                fase = FaseDeLectura.Leyendo
            }
            bajar = false
            n.ajustes.guardarDato("idioma_escritura", idioma)
            var antes = ""
            for (r in Renglones.repartir(rasgos.mapIndexed { i, x -> Renglones.pieza(i, x.puntos) })) {
                val l = r.map { rasgos[it] }
                val o = n.lector.leer(l, antes, idioma)
                leidos += Leido(l, s.recorte(l.map { it.id }.toSet(), 900), o)
                antes = o.firstOrNull().orEmpty()
            }
            fase = FaseDeLectura.Listo
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            android.util.Log.w("TypeflowNota", "No se leyó la escritura", e)
            problema = if (fase == FaseDeLectura.Bajando) (if (n.paquetes.red() == Paquetes.Red.No) "No hay conexión para bajar el paquete. Solo hace falta esta primera vez." else "No se pudo bajar el paquete. Inténtalo en un momento.") else mensajeDe(e, "No se pudo leer lo que está escrito.")
            fase = FaseDeLectura.Fallo
        }
    }

    Panel("Convertir en texto", onCerrar) {
        Segmentos(n.lector.idiomas.take(3).map { it.id to it.nombre }, idioma, { idioma = it }, Modifier.padding(bottom = 14.dp))
        when (fase) {
            FaseDeLectura.Leyendo, FaseDeLectura.Bajando -> Row(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Tf.c.azul, strokeWidth = 2.dp)
                Text(if (fase == FaseDeLectura.Bajando) "Bajando el paquete de $nombre" else "Leyendo lo que escribiste", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(start = 12.dp))
            }
            FaseDeLectura.Falta -> {
                Text("Para leer escritura en $nombre hace falta un paquete de unos 20 MB. Se baja una sola vez; después tu teléfono lee solo, sin Internet, y lo que escribes no se envía a ningún lado.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(bottom = 16.dp))
                BotonLapiz("Descargar y leer", { bajar = true; vez++ }, Modifier.fillMaxWidth(), habilitado = remember { n.paquetes.red() != Paquetes.Red.No })
                if (remember { n.paquetes.red() == Paquetes.Red.No }) Text("Ahora mismo no hay conexión.", style = Tf.t.nota, color = Tf.c.goma, modifier = Modifier.padding(top = 8.dp))
            }
            FaseDeLectura.Fallo -> { Mensaje(problema, Modifier.padding(bottom = 14.dp)); BotonLapiz("Intentar de nuevo", { vez++ }, Modifier.fillMaxWidth()) }
            FaseDeLectura.Listo -> {
                val algo = leidos.any { it.texto.text.isNotBlank() }
                if (!algo) Text("No se entendió nada en estos trazos. Puede que sea un dibujo, o que estén en otro idioma.", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(bottom = 12.dp))
                else Text("Revisa que diga lo que escribiste. Puedes corregirlo aquí.", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.padding(bottom = 10.dp))
                leidos.forEachIndexed { i, r ->
                    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        r.imagen?.let { b -> Image(b.asImageBitmap(), "Lo que está escrito a mano, renglón ${i + 1}", Modifier.fillMaxWidth().heightIn(max = 84.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(androidx.compose.ui.graphics.Color(s.hoja?.papel?.color ?: -1)).padding(horizontal = 8.dp, vertical = 4.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart) }
                        Box(Modifier.fillMaxWidth().background(Tf.c.superficie, RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)).padding(14.dp)) { Campo(r.texto, { r.texto = it }, "Sin texto", Modifier.fillMaxWidth().testTag("leido_$i"), unaLinea = true) }
                        val otras = r.opciones.filter { it != r.texto.text }.take(4)
                        if (otras.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            otras.forEach { o -> Text(o, style = Tf.t.nota, color = Tf.c.texto, maxLines = 1, modifier = Modifier.clip(Pieza).border(1.dp, Tf.c.linea, Pieza).clickable(onClickLabel = "Usar esta lectura") { r.texto = TextFieldValue(o) }.padding(horizontal = 12.dp, vertical = 8.dp)) }
                        }
                    }
                }
                if (algo) {
                    Interruptor("Conservar también lo escrito a mano", conservar, { conservar = it }, detalle = "El texto se pone debajo en lugar de reemplazarlo")
                    BotonLapiz(if (conservar) "Poner el texto" else "Cambiar por texto", {
                        onCerrar()
                        s.aTexto(leidos.filter { it.texto.text.isNotBlank() }.map { it.rasgos to it.texto.text.trim() }, conservar)
                        avisar.con("Convertido en texto", null, "Deshacer") { s.deshacer() }
                    }, Modifier.fillMaxWidth().padding(top = 10.dp).testTag("confirmar_texto"))
                    BotonTexto("Solo copiar", { copiar(contexto, leidos.joinToString("\n") { it.texto.text }); onCerrar(); avisar("Texto copiado") }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
