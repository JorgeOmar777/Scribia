package com.typeflow.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Un aviso breve. Con [accion] trae un botón, casi siempre para deshacer. */
internal class Aviso(val texto: String, val icono: ImageVector?, val accion: String?, val alPulsar: () -> Unit)

/** Quien quiera decir algo sin interrumpir lo pide aquí. Se invoca como una función: avisar("Copiado"). */
internal class Avisador : (String) -> Unit {
    var actual by mutableStateOf<Aviso?>(null)
        private set

    override fun invoke(texto: String) = con(texto)
    fun con(texto: String, icono: ImageVector? = null, accion: String? = null, alPulsar: () -> Unit = {}) { actual = Aviso(texto, icono, accion, alPulsar) }
    fun quitar(a: Aviso? = actual) { if (a === actual) actual = null }

    /** Dónde empiezan los botones fijos de abajo de cada pantalla abierta: el aviso se pone sobre ellos, nunca encima. */
    private val pies = mutableStateMapOf<Any, Float>()
    fun pie(de: Any, arriba: Float?) { if (arriba == null) pies.remove(de) else if (pies[de] != arriba) pies[de] = arriba }
    val techo: Float? get() = pies.values.minOrNull()
}

/**
 * El lugar donde salen los avisos: una pastilla pequeña y algo translúcida que se va sola enseguida, o al
 * apartarla con el dedo. Solo ella recibe toques; lo que hay debajo se sigue pudiendo usar.
 */
@Composable
internal fun LugarDeAvisos(avisador: Avisador, modifier: Modifier = Modifier, arriba: Boolean = false) {
    val quieto = LocalSinAnimacion.current
    val lado = if (arriba) -1 else 1                      // entra desde la orilla que le queda cerca
    AnimatedContent(
        avisador.actual, modifier, label = "aviso", contentAlignment = if (arriba) Alignment.TopCenter else Alignment.BottomCenter,
        transitionSpec = {
            if (quieto) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else ((slideInVertically(spring(dampingRatio = 0.78f, stiffness = 420f)) { lado * it / 2 } + fadeIn(tween(140)) + scaleIn(tween(180), 0.94f)) togetherWith (slideOutVertically(tween(160)) { lado * it / 3 } + fadeOut(tween(130))))
                .using(SizeTransform(clip = false))
        }
    ) { a -> if (a != null) Pastilla(a) { avisador.quitar(a) } }
}

@Composable
private fun Pastilla(a: Aviso, onQuitar: () -> Unit) {
    val c = Tf.c
    val alcance = rememberCoroutineScope()
    val corrido = remember(a) { Animatable(0f) }
    var tocando by remember(a) { mutableStateOf(false) }
    LaunchedEffect(a, tocando) {
        if (tocando) return@LaunchedEffect
        // el tiempo de leerlo; si se puede deshacer algo, un poco más
        delay((if (a.accion != null) 3800L else 1500L) + a.texto.length * 22L)
        onQuitar()
    }
    Row(
        Modifier.padding(horizontal = 20.dp).graphicsLayer { translationX = corrido.value; alpha = 1f - (abs(corrido.value) / (size.width * 0.8f)).coerceIn(0f, 1f) }
            .pointerInput(a) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false)
                    tocando = true
                    var x = 0f
                    drag(d.id) { m ->
                        x += m.positionChange().x
                        if (abs(x) > viewConfiguration.touchSlop) m.consume()
                        alcance.launch { corrido.snapTo(x) }
                    }
                    if (abs(x) > size.width * 0.28f) alcance.launch { corrido.animateTo(size.width * 1.2f * (if (x > 0) 1 else -1), tween(150)); onQuitar() }
                    else alcance.launch { corrido.animateTo(0f, spring(stiffness = 600f)) }
                    tocando = false
                }
            }
            .widthIn(max = 440.dp).clip(RoundedCornerShape(19.dp)).background(c.texto.copy(alpha = 0.86f)).heightIn(min = 38.dp)
            .padding(start = 15.dp, end = if (a.accion != null) 5.dp else 15.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        a.icono?.let { Icon(it, null, Modifier.padding(end = 8.dp).size(17.dp), tint = c.superficie) }
        Text(a.texto, style = Tf.t.etiqueta, color = c.superficie, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(vertical = 9.dp))
        a.accion?.let {
            Text(it, style = Tf.t.etiqueta, color = c.lapiz, modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(14.dp)).clickable { a.alPulsar(); onQuitar() }.padding(horizontal = 11.dp, vertical = 9.dp))
        }
    }
}
