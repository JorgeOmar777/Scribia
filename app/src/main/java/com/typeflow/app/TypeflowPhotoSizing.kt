package com.typeflow.app

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lado más largo (en píxeles) que Typeflow conserva de cada foto.
 *
 * Un teléfono con sensor de 50–200 MP entrega fotos que, abiertas completas, ocupan 200 MB o más
 * en memoria; eso cerraba la app sin avisar. 3200 px siguen siendo de sobra para leer renglones
 * a mano (el detector trabaja a 1536 px y cada renglón se reduce a 48 px de alto).
 */
internal const val TYPEFLOW_MAX_PHOTO_SIDE = 3200

/** Factor (potencia de 2) para BitmapFactory: el lado largo decodificado sigue siendo >= [maxSide]. */
internal fun photoSampleSize(width: Int, height: Int, maxSide: Int = TYPEFLOW_MAX_PHOTO_SIDE): Int {
    val longSide = max(width, height)
    var sample = 1
    while (sample < 64 && longSide / (sample * 2) >= maxSide) sample *= 2
    return sample
}

/** Tamaño final tras reducir exactamente a [maxSide]; nunca agranda. */
internal fun photoTargetSize(width: Int, height: Int, maxSide: Int = TYPEFLOW_MAX_PHOTO_SIDE): Pair<Int, Int> {
    val longSide = max(width, height)
    if (longSide <= maxSide) return width to height
    val scale = maxSide.toDouble() / longSide.toDouble()
    return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
}

internal data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    fun isWholeImage(imageWidth: Int, imageHeight: Int): Boolean =
        left == 0 && top == 0 && width == imageWidth && height == imageHeight
}

/**
 * Convierte el recuadro (fracciones 0..1) en píxeles. Agrega un margen pequeño para no cortar el
 * borde de la primera letra cuando el dedo marca justo sobre el texto.
 */
internal fun cropPixels(
    width: Int,
    height: Int,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    margin: Float = 0.012f
): PixelRect {
    val l = ((left - margin).coerceIn(0f, 1f) * width).toInt().coerceIn(0, width - 1)
    val t = ((top - margin).coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
    val r = ((right + margin).coerceIn(0f, 1f) * width).roundToInt().coerceIn(l + 1, width)
    val b = ((bottom + margin).coerceIn(0f, 1f) * height).roundToInt().coerceIn(t + 1, height)
    return PixelRect(l, t, r, b)
}
