package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Tf
import org.json.JSONArray
import org.json.JSONObject

/** Una operación resuelta: lo que se muestra en la tarjeta y en «Ver pasos». */
internal data class Procedimiento(val expresion: String, val resultado: String, val aproximado: Boolean, val pasos: List<Pair<String, String>>) {
    val resumen get() = "$expresion ${if (aproximado) "≈" else "="} $resultado"

    companion object {
        fun deJson(o: JSONObject): Procedimiento {
            val a = o.getJSONArray("pasos")
            return Procedimiento(
                o.getString("expresion"), o.getString("resultado"), o.getBoolean("aproximado"),
                (0 until a.length()).map { a.getJSONObject(it).run { getString("operacion") to getString("queda") } }
            )
        }
    }
}

internal sealed interface AvisoCalculo {
    data object Leyendo : AvisoCalculo
    data class Hecho(val p: Procedimiento, val conPasos: Boolean = false) : AvisoCalculo
    data class Pasos(val p: Procedimiento) : AvisoCalculo
    /** Lectura dudosa o imposible: no se escribe nada hasta que la persona la confirme. */
    data class Revisar(
        val leido: String, val error: String, val pagina: Int, val lugar: JSONObject, val tinta: String, val letra: String,
        val corrigiendo: Boolean = false
    ) : AvisoCalculo
}

/** Puntos [x, y, x, y…] que manda el motor, como trazo para el reconocedor. */
internal fun trazoPlano(a: JSONArray): Trazo = Trazo(FloatArray(a.length() / 2 * 4) { i ->
    when (i % 4) {
        0 -> a.getDouble(i / 4 * 2).toFloat()
        1 -> a.getDouble(i / 4 * 2 + 1).toFloat()
        2 -> -1f
        else -> i / 4 * 8f
    }
})

private fun incluida(nombre: String) = JSONObject().put("tipo", "incluida").put("nombre", nombre).toString()
private fun propia(ruta: String) = JSONObject().put("tipo", "propia").put("ruta", ruta).toString()
private val DIGITAL = JSONObject().put("tipo", "normal").toString()

/** La letra recordada; si era una tipografía propia que ya se borró, se usa una de TypeFlow. */
internal fun letraVigente(guardada: String, rutas: List<String>): String {
    val o = runCatching { JSONObject(guardada) }.getOrNull() ?: return incluida("Ian")
    return when (o.optString("tipo")) {
        "normal" -> DIGITAL
        "incluida" -> incluida(o.optString("nombre", "Ian"))
        "propia" -> if (o.optString("ruta") in rutas) propia(o.optString("ruta")) else incluida("Ian")
        else -> incluida("Ian")
    }
}

@Composable
internal fun PanelCalculadora(
    automatico: Boolean, onAutomatico: (Boolean) -> Unit, letra: String, propias: List<Pair<String, String>>,
    onLetra: (String) -> Unit, onLazo: () -> Unit, onCerrar: () -> Unit
) = Panel("Calculadora inteligente", onCerrar) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Resolver al escribir =", style = Tf.t.fuerte, color = Tf.c.texto)
            Text("Escribe la operación, pon el signo igual y haz una pausa.", style = Tf.t.nota, color = Tf.c.suave)
        }
        Switch(automatico, onAutomatico)
    }
    Text("Letra del resultado", style = Tf.t.fuerte, color = Tf.c.texto, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
    val opciones = propias.map { (nombre, ruta) -> "Mi letra: $nombre" to propia(ruta) } +
        listOf("Manuscrita de TypeFlow: Ian" to incluida("Ian"), "Manuscrita de TypeFlow: Jorge" to incluida("Jorge"), "Digital" to DIGITAL)
    opciones.forEach { (nombre, valor) ->
        val elegida = valor == letra
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (elegida) Tf.c.azulTinte else Color.Transparent)
                .clickable { onLetra(valor) }.padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text(nombre, style = Tf.t.cuerpo, color = Tf.c.texto, modifier = Modifier.weight(1f))
            if (elegida) Text("✓", style = Tf.t.fuerte, color = Tf.c.azul)
        }
    }
    BotonTexto("Resolver una operación con el lazo", onLazo, Modifier.padding(top = 8.dp))
}

/** Franja discreta bajo la hoja; el resultado en sí queda escrito en el cuaderno. */
@Composable
internal fun TarjetaCalculo(a: AvisoCalculo?, s: SesionNota) {
    var ultimo by remember { mutableStateOf<AvisoCalculo?>(null) }
    val visible = a is AvisoCalculo.Leyendo || a is AvisoCalculo.Hecho || a is AvisoCalculo.Revisar
    if (visible) ultimo = a
    AnimatedVisibility(visible, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            when (val v = ultimo) {
                is AvisoCalculo.Hecho -> {
                    Text(v.p.resumen, style = Tf.t.nota, color = Tf.c.texto, modifier = Modifier.weight(1f))
                    BotonTexto("Pasos", { s.calculo = v.copy(conPasos = true) })
                    BotonTexto("Deshacer", { s.historial("editor_deshacer") })
                }
                is AvisoCalculo.Revisar -> {
                    Text(v.error.ifBlank { "¿Es «${v.leido}»?" }, style = Tf.t.nota, color = Tf.c.texto, modifier = Modifier.weight(1f))
                    BotonTexto("Revisar", { s.calculo = v.copy(corrigiendo = true) })
                }
                else -> Text("Leyendo la operación…", style = Tf.t.nota, color = Tf.c.suave, modifier = Modifier.weight(1f))
            }
            BotonIcono(Iconos.Cerrar, "Cerrar el aviso del cálculo", { s.calculo = null })
        }
    }
}

@Composable
internal fun DialogosCalculo(a: AvisoCalculo?, s: SesionNota) {
    when {
        a is AvisoCalculo.Revisar && a.corrigiendo -> DialogoTexto(
            "Revisa la operación", a.leido, "Operación", "Resolver",
            { texto -> s.calculo = null; s.corregir(a, texto) }, { s.calculo = a.copy(corrigiendo = false) }
        )
        a is AvisoCalculo.Pasos -> PanelPasos(a.p) { s.calculo = null }
        a is AvisoCalculo.Hecho && a.conPasos -> PanelPasos(a.p) { s.calculo = a.copy(conPasos = false) }
    }
}

@Composable
private fun PanelPasos(p: Procedimiento, onCerrar: () -> Unit) = Panel("Paso a paso", onCerrar) {
    Text(p.expresion, style = Tf.t.fuerte, color = Tf.c.texto)
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (p.pasos.isEmpty()) Text("No hace falta ninguna operación.", style = Tf.t.cuerpo, color = Tf.c.suave)
        p.pasos.forEachIndexed { i, (operacion, queda) ->
            Column {
                Text("${i + 1}.  $operacion", style = Tf.t.cuerpo, color = Tf.c.texto)
                if (i < p.pasos.lastIndex) Text("Queda: $queda", style = Tf.t.nota, color = Tf.c.suave)
            }
        }
        Text(p.resumen, style = Tf.t.fuerte, color = Tf.c.azul)
    }
}
