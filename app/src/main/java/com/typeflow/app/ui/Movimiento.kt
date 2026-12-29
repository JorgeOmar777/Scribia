package com.typeflow.app.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.sin

/*
 * Cómo se mueve la app. Todo es corto (menos de un cuarto de segundo) y responde a algo que hizo la persona; nada se
 * mueve mientras escribe, dibuja o desplaza una hoja. Quien apagó las animaciones de su teléfono no ve ninguna.
 */

// ---------------------------------------------------------------- lo que se pulsa
/** Todo lo que se puede pulsar se hunde un poco bajo el dedo y se oscurece; al soltarlo regresa. */
internal class Presion(private val tinte: Color, private val quieto: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Nodo(interactionSource, tinte, quieto)
    override fun equals(other: Any?) = other is Presion && other.tinte == tinte && other.quieto == quieto
    override fun hashCode() = 31 * tinte.hashCode() + quieto.hashCode()

    private class Nodo(private val fuente: InteractionSource, private val tinte: Color, private val quieto: Boolean) : Modifier.Node(), DrawModifierNode {
        private val hondo = Animatable(0f)
        private val encima = Animatable(0f)
        private var tarea: Job? = null

        override fun onAttach() {
            coroutineScope.launch {
                var dedos = 0; var foco = 0; var raton = 0
                fuente.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> { dedos++; mover(true) }
                        is PressInteraction.Release, is PressInteraction.Cancel -> { dedos = maxOf(0, dedos - 1); if (dedos == 0) mover(false) }
                        is FocusInteraction.Focus -> foco++
                        is FocusInteraction.Unfocus -> foco = maxOf(0, foco - 1)
                        is HoverInteraction.Enter -> raton++
                        is HoverInteraction.Exit -> raton = maxOf(0, raton - 1)
                    }
                    val v = if (foco > 0) 1f else if (raton > 0) 0.5f else 0f
                    if (encima.targetValue != v) launch { encima.animateTo(v, tween(120)) }
                }
            }
        }

        private fun mover(abajo: Boolean) {
            tarea?.cancel()
            tarea = coroutineScope.launch {
                if (quieto) { hondo.snapTo(if (abajo) 1f else 0f); return@launch }
                if (abajo) hondo.animateTo(1f, tween(70))
                else {
                    // un toque rápido también se debe notar
                    if (hondo.value < 0.7f) hondo.animateTo(0.8f, tween(50))
                    hondo.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 480f))
                }
            }
        }

        override fun ContentDrawScope.draw() {
            val p = hondo.value
            // lo ancho se hunde lo mismo en puntos, no en proporción: una fila completa no debe encogerse a lo loco
            val k = if (quieto) 1f else 1f - p * min(0.05f, 6.dp.toPx() / size.width.coerceAtLeast(1f))
            scale(k) { this@draw.drawContent() }
            val a = p.coerceIn(0f, 1f) * 0.085f + encima.value * 0.07f
            if (a > 0.002f) drawRect(tinte, alpha = a)
        }
    }
}

/** Lo mismo para los botones de color, que traen su propia manera de responder. */
@Composable
internal fun Modifier.hundirse(fuente: InteractionSource): Modifier {
    if (LocalSinAnimacion.current) return this
    val abajo by fuente.collectIsPressedAsState()
    val k by animateFloatAsState(if (abajo) 0.965f else 1f, spring(dampingRatio = 0.55f, stiffness = if (abajo) 1600f else 520f), label = "hundirse")
    return graphicsLayer { scaleX = k; scaleY = k }
}

// ---------------------------------------------------------------- lo que aparece
/** Una ventana que crece un poco hasta su lugar la primera vez que se muestra. */
@Composable
internal fun Modifier.entrada(desde: Float = 0.93f): Modifier {
    if (LocalSinAnimacion.current) return this
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 520f)) }
    return graphicsLayer { val v = t.value; scaleX = desde + (1 - desde) * v; scaleY = scaleX; alpha = (v * 1.6f).coerceIn(0f, 1f) }
}

// ---------------------------------------------------------------- una hoja que se abre
/** Con qué se mueve una hoja de la pantalla donde estaba en chico a la que la enseña completa. */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class Traslado(val entre: SharedTransitionScope, val pantalla: AnimatedVisibilityScope)
internal val LocalTraslado = compositionLocalOf<Traslado?> { null }

/** La miniatura de la biblioteca y la página del documento son la misma hoja: al abrirlo crece hasta su lugar, y al volver regresa. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.mismaHoja(clave: String): Modifier {
    val t = LocalTraslado.current ?: return this
    if (LocalSinAnimacion.current) return this
    return with(t.entre) {
        this@mismaHoja.sharedBounds(
            rememberSharedContentState(clave), t.pantalla, enter = fadeIn(tween(150)), exit = fadeOut(tween(190)),
            boundsTransform = { _, _ -> spring(dampingRatio = 0.88f, stiffness = 430f) }
        )
    }
}

// ---------------------------------------------------------------- la raya de lápiz
/** El camino de la raya: siempre la misma ondulación. */
internal fun ondaDeLapiz(ancho: Float, alto: Float): Path = Path().apply {
    val n = 24
    for (i in 0..n) {
        val t = i / n.toFloat()
        val y = alto / 2 + (sin(t * 7.3f + 0.6f) * 0.22f + sin(t * 17f) * 0.08f - (t - 0.5f) * 0.25f) * alto
        if (i == 0) moveTo(0f, y) else lineTo(t * ancho, y)
    }
}

internal fun DrawScope.tramoDeOnda(desde: Float, hasta: Float, color: Color, grosor: Float) {
    if (hasta - desde < 0.004f) return
    val onda = ondaDeLapiz(size.width, size.height)
    val p = if (desde <= 0f && hasta >= 1f) onda else PathMeasure().run { setPath(onda, false); Path().also { getSegment(desde.coerceAtLeast(0f) * length, hasta.coerceAtMost(1f) * length, it, true) } }
    drawPath(p, color, style = Stroke(grosor, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Algo está en marcha: un lápiz que traza una raya y la vuelve a trazar. */
@Composable
internal fun RayaEnMarcha(modifier: Modifier = Modifier, color: Color = Tf.c.lapiz, grosor: Dp = 3.5.dp) {
    val quieto = LocalSinAnimacion.current
    val fondo = Tf.c.linea
    val t = if (quieto) 0.5f else rememberInfiniteTransition(label = "en marcha").animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "trazo").value
    Canvas(modifier) {
        tramoDeOnda(0f, 1f, fondo, grosor.toPx())
        // la primera mitad la traza; la segunda, la borra desde el principio
        tramoDeOnda(((t - 0.5f) * 2).coerceIn(0f, 1f), (t * 2).coerceIn(0f, 1f), color, grosor.toPx())
    }
}
