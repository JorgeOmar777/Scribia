@file:OptIn(ExperimentalLayoutApi::class)

package com.typeflow.app.pantallas

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.RefTipografia
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.Desplazable
import com.typeflow.app.ui.Etiqueta
import com.typeflow.app.ui.Ficha
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pieza
import com.typeflow.app.ui.Progreso
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.margenInferior
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private const val FRASE_COMPARAR = "Mi letra en un renglón"

/** Qué se está comparando. */
private enum class Vista(val nombre: String, val texto: String?) {
    Frase("Frase", null), Minusculas("Minúsculas", "abcdefghijklm\nnñopqrstuvwxyz"), Mayusculas("Mayúsculas", "ABCDEFGHIJ\nKLMNÑOPQR\nSTUVWXYZ"),
    Numeros("Números", "0123456789"), Signos("Signos", ".,:; ¿? ¡! ()\n\"' - / + = % * @ $ #"), Variantes("Variantes", null), Medidas("Legibilidad", null)
}

private class Revision(o: JSONObject) {
    class Signo(val c: String, val n: Int, val motivos: List<String>, val como: String)
    val legible = o.getInt("legible"); val pareja = o.getInt("pareja"); val ancho = o.getDouble("ancho"); val mayusculas = o.getDouble("mayusculas")
    val inclinacion = o.getDouble("inclinacion"); val variantes = o.getDouble("variantes")
    val signos = o.getJSONArray("signos").let { a -> List(a.length()) { i -> a.getJSONObject(i).let { s -> Signo(s.getString("c"), s.getInt("n"), s.getJSONArray("motivos").let { m -> List(m.length()) { m.getString(it) } }, s.optString("como")) } } }
    val porCorregir get() = signos.filter { it.motivos.isNotEmpty() }
}

/** Tipografías lado a lado: la misma frase, las mismas letras y las mismas medidas en todas. Empieza con [inicial], si viene de una. */
@Composable
internal fun PantallaComparar(inicial: String) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val propias by n.tipografias.todas.collectAsState()
    val incluidas by n.incluidas.collectAsState()
    val estilo by n.ajustes.estilo.collectAsState()
    val todas = remember(propias, incluidas) { propias.filter { it.total > 0 }.sortedByDescending { it.modificado }.map { RefTipografia(true, it.id) } + incluidas.map { RefTipografia(false, it) } }
    var elegidas by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(todas) { if (elegidas.isEmpty() && todas.isNotEmpty()) elegidas = (listOf(RefTipografia(true, inicial)).filter { it in todas } + estilo.tipografia + todas).distinct().filter { it in todas }.take(2).joinToString("|") { it.aTexto() } }
    val lista = elegidas.split('|').filter { it.isNotEmpty() }.map { RefTipografia.de(it) }.filter { it in todas }
    var vista by rememberSaveable { mutableStateOf(Vista.Frase) }
    var valor by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var frase by rememberSaveable { mutableStateOf(FRASE_COMPARAR) }
    var signo by rememberSaveable { mutableStateOf("a") }
    LaunchedEffect(valor.text) { delay(320); frase = valor.text.trim().ifEmpty { FRASE_COMPARAR } }

    Column(Modifier.fillMaxSize().imePadding()) {
        Barra("Comparar tipografías", { nav.atras() })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            todas.forEach { r ->
                Ficha(n.trabajos.nombreTipografia(r), r in lista, {
                    val l = if (r in lista) lista - r else lista + r
                    if (l.isEmpty()) avisar("Deja al menos una") else if (l.size > 4) avisar("Se comparan hasta cuatro a la vez") else elegidas = l.joinToString("|") { it.aTexto() }
                })
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Vista.entries.forEach { v ->
                val aqui = v == vista
                Column(Modifier.clickable { vista = v }.padding(vertical = 9.dp)) {
                    Text(v.nombre, style = Tf.t.etiqueta, color = if (aqui) Tf.c.texto else Tf.c.suave)
                    Box(Modifier.padding(top = 5.dp).height(2.dp).width(24.dp).background(if (aqui) Tf.c.lapiz else androidx.compose.ui.graphics.Color.Transparent))
                }
            }
        }
        Raya()
        if (vista == Vista.Frase) Campo(valor, { valor = it }, "Escribe una frase para compararlas", Modifier.fillMaxWidth().background(Tf.c.superficie).padding(horizontal = 20.dp, vertical = 15.dp).testTag("frase_comparar"), unaLinea = true)
        if (vista == Vista.Variantes) Row(Modifier.fillMaxWidth().background(Tf.c.superficie).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
            (Practica.grupos("molde").filter { it.id in listOf("minusculas", "mayusculas", "numeros", "signos") }.flatMap { it.ejercicios }.map { it.signo }).forEach { s ->
                Text(
                    s, style = Tf.t.seccion, color = if (s == signo) Tf.c.azul else Tf.c.texto,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(if (s == signo) Tf.c.azulTinte else androidx.compose.ui.graphics.Color.Transparent).clickable { signo = s }.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        Raya()
        Desplazable(Modifier.weight(1f), abajo = margenInferior(), espacio = 12.dp) {
            BoxWithConstraints(Modifier.padding(top = 6.dp)) {
                // en una tableta caben dos por renglón: así se comparan de verdad lado a lado
                val columnas = if (maxWidth > 760.dp && lista.size > 1) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    lista.chunked(columnas).forEach { fila ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            fila.forEach { r -> Tarjeta(n, r, vista, frase, signo, estilo.tinta, estilo.tipografia == r, Modifier.weight(1f)) { n.ajustes.cambiarEstilo { it.copy(tipografia = r) }; avisar("Ahora escribes con «${n.trabajos.nombreTipografia(r)}»") } }
                            if (fila.size < columnas) Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tarjeta(n: Nucleo, r: RefTipografia, vista: Vista, frase: String, signo: String, tinta: String, enUso: Boolean, modifier: Modifier, onUsar: () -> Unit) {
    val c = Tf.c
    val nav = LocalNavegador.current
    val perfil = if (r.propia) n.tipografias.buscar(r.id) else null
    Column(modifier.clip(Pieza).background(c.superficie).border(if (enUso) 2.dp else 1.dp, if (enUso) c.azul else c.linea, Pieza).animateContentSize().testTag("comparada")) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 7.dp)) {
                Text(n.trabajos.nombreTipografia(r), style = Tf.t.fuerte, color = c.texto)
                Text(if (perfil == null) "Incluida" else if (perfil.esCursiva) "Cursiva" else "Molde", style = Tf.t.nota, color = c.suave)
            }
            if (enUso) Etiqueta("En uso", Modifier.padding(end = 10.dp), c.azul, c.azulTinte) else BotonTexto("Usar", onUsar)
        }
        Raya()
        when (vista) {
            Vista.Variantes -> Variantes(n, r, signo, perfil?.modificado)
            Vista.Medidas -> Medidas(n, r, perfil?.variantes ?: 0, perfil?.modificado) { s -> if (perfil != null) Practica.claveDe(s)?.let { k -> nav.ir(Pantalla.Captura, perfil.id, k + COMPLETAR) } }
            else -> { val t = vista.texto ?: frase; TiraEscrita(n, r, t, tinta, renglones = maxOf(t.count { it == '\n' } + 1, if (vista == Vista.Frase) 2 else 1), firma = perfil?.modificado, guardar = false) }
        }
    }
}

/** Todas las versiones de un signo, a la misma escala. */
@Composable
private fun Variantes(n: Nucleo, r: RefTipografia, signo: String, firma: Any?) {
    val l by produceState<List<List<Trazo>>?>(null, r, signo, firma) {
        value = runCatching {
            val a = JSONArray(Motor.texto("variantes_json", refAJson(n, r), signo))
            List(a.length()) { i -> a.getJSONArray(i).let { m -> List(m.length()) { Trazo.deJson(m.getJSONArray(it)) } } }
        }.getOrDefault(emptyList())
    }
    val v = l ?: return Box(Modifier.height(92.dp))
    if (v.isEmpty()) { Text("Todavía no tiene «$signo».", style = Tf.t.cuerpo, color = Tf.c.suave, modifier = Modifier.padding(16.dp)); return }
    FlowRow(Modifier.fillMaxWidth().background(Tf.c.papel).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        v.forEach { t -> DibujoTrazos(t, Modifier.size(width = 56.dp, height = 68.dp), androidx.compose.ui.graphics.Color(0xFF33363C)) }
    }
}

/** Legibilidad y proporciones, y qué signos conviene volver a escribir. */
@Composable
private fun Medidas(n: Nucleo, r: RefTipografia, pide: Int, firma: Any?, onCorregir: (String) -> Unit) {
    val c = Tf.c
    val v by produceState<Result<Revision>?>(null, r, firma, pide) { value = runCatching { Revision(Motor.json("revisar_json", refAJson(n, r), pide)) } }
    val x = v?.getOrNull()
    if (x == null) {
        Text(if (v == null) "Revisando cada letra…" else "No se pudo revisar esta tipografía.", style = Tf.t.cuerpo, color = c.suave, modifier = Modifier.padding(16.dp))
        return
    }
    Column(Modifier.padding(16.dp)) {
        @Composable fun barra(t: String, detalle: String, valor: Int) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(t, style = Tf.t.fuerte, color = c.texto, modifier = Modifier.weight(1f)); Text("$valor %", style = Tf.t.fuerte, color = c.texto) }
            Progreso(valor / 100f, Modifier.padding(top = 6.dp)); Text(detalle, style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        }
        barra("Legibilidad", "Letras que se reconocen solas, sin ver la palabra", x.legible)
        barra("Tamaño parejo", "Qué tan parecidas miden sus letras entre sí", x.pareja)
        val datos = listOf(
            "Mayúsculas" to "%.1f veces la «a»".format(x.mayusculas), "Letra" to (if (x.ancho < 0.85) "angosta" else if (x.ancho > 1.1) "ancha" else "de ancho medio"),
            "Inclinación" to (if (kotlin.math.abs(x.inclinacion) < 3) "derecha" else "${kotlin.math.abs(x.inclinacion).toInt()}° a la ${if (x.inclinacion > 0) "derecha" else "izquierda"}"), "Variantes" to "%.1f por signo".format(x.variantes)
        )
        datos.forEach { (a, b) -> Row(Modifier.padding(vertical = 3.dp)) { Text(a, style = Tf.t.nota, color = c.suave, modifier = Modifier.weight(1f)); Text(b, style = Tf.t.nota, color = c.texto) } }
        if (pide > 0) {
            val l = x.porCorregir
            Text(if (l.isEmpty()) "Ningún signo necesita corrección" else "Conviene corregir", style = Tf.t.fuerte, color = c.texto, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            l.filter { "falta" !in it.motivos }.take(14).forEach { s ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).clickable { onCorregir(s.c) }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.c, style = Tf.t.seccion, color = c.texto, modifier = Modifier.width(38.dp))
                    Text(s.motivos.joinToString(", ") { m -> motivo(m, s.como, s.n, pide) }.replaceFirstChar { it.uppercase() }, style = Tf.t.nota, color = c.suave, modifier = Modifier.weight(1f))
                }
            }
            val faltan = l.filter { "falta" in it.motivos }
            if (faltan.isNotEmpty()) Text("Sin muestra: " + faltan.joinToString(" ") { it.c }, style = Tf.t.nota, color = c.suave, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private fun motivo(m: String, como: String, hay: Int, pide: Int) = when (m) {
    "confunde" -> "se confunde con «$como»"
    "tamano" -> "una versión salió de otro tamaño"
    "altura" -> "no siempre se apoya igual en el renglón"
    "pocas" -> "tiene $hay de $pide variantes"
    else -> "falta"
}
