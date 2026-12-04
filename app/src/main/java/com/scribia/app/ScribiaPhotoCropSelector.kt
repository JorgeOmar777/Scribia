package com.scribia.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class ScribiaCropRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    companion object {
        val Full = ScribiaCropRegion(0f, 0f, 1f, 1f)
    }
}

/** Shows the captured photo and lets the user draw the exact OCR area with a finger. */
@Composable
internal fun ScribiaPhotoCropSelector(
    bitmap: Bitmap,
    modifier: Modifier = Modifier,
    onCropChanged: (ScribiaCropRegion) -> Unit
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var canvasSize by remember(bitmap) { mutableStateOf(IntSize.Zero) }
    var selection by remember(bitmap) { mutableStateOf<Rect?>(null) }
    var dragAnchor by remember(bitmap) { mutableStateOf<Offset?>(null) }

    val imageBounds = remember(canvasSize, bitmap.width, bitmap.height) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) {
            Rect.Zero
        } else {
            val scale = min(
                canvasSize.width.toFloat() / bitmap.width.toFloat(),
                canvasSize.height.toFloat() / bitmap.height.toFloat()
            )
            val width = bitmap.width * scale
            val height = bitmap.height * scale
            val left = (canvasSize.width - width) / 2f
            val top = (canvasSize.height - height) / 2f
            Rect(left, top, left + width, top + height)
        }
    }

    LaunchedEffect(imageBounds) {
        if (imageBounds.width > 0f && imageBounds.height > 0f) {
            selection = imageBounds
            onCropChanged(ScribiaCropRegion.Full)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .onSizeChanged { canvasSize = it }
            .pointerInput(imageBounds) {
                detectDragGestures(
                    onDragStart = { position ->
                        if (imageBounds.width > 0f && imageBounds.height > 0f) {
                            val start = Offset(
                                position.x.coerceIn(imageBounds.left, imageBounds.right),
                                position.y.coerceIn(imageBounds.top, imageBounds.bottom)
                            )
                            dragAnchor = start
                            selection = Rect(start.x, start.y, start.x, start.y)
                        }
                    },
                    onDragEnd = { dragAnchor = null },
                    onDragCancel = { dragAnchor = null },
                    onDrag = { change, _ ->
                        val start = dragAnchor
                        if (start != null) {
                            val end = Offset(
                                change.position.x.coerceIn(imageBounds.left, imageBounds.right),
                                change.position.y.coerceIn(imageBounds.top, imageBounds.bottom)
                            )
                            val next = Rect(
                                min(start.x, end.x),
                                min(start.y, end.y),
                                max(start.x, end.x),
                                max(start.y, end.y)
                            )
                            selection = next
                            if (imageBounds.width > 0f && imageBounds.height > 0f) {
                                onCropChanged(
                                    ScribiaCropRegion(
                                        ((next.left - imageBounds.left) / imageBounds.width).coerceIn(0f, 1f),
                                        ((next.top - imageBounds.top) / imageBounds.height).coerceIn(0f, 1f),
                                        ((next.right - imageBounds.left) / imageBounds.width).coerceIn(0f, 1f),
                                        ((next.bottom - imageBounds.top) / imageBounds.height).coerceIn(0f, 1f)
                                    )
                                )
                            }
                            change.consume()
                        }
                    }
                )
            }
    ) {
        drawRect(Color.Black)
        if (imageBounds.width <= 0f || imageBounds.height <= 0f) return@Canvas

        drawImage(
            image = image,
            dstOffset = IntOffset(imageBounds.left.roundToInt(), imageBounds.top.roundToInt()),
            dstSize = IntSize(
                imageBounds.width.roundToInt().coerceAtLeast(1),
                imageBounds.height.roundToInt().coerceAtLeast(1)
            )
        )

        val selected = selection ?: imageBounds
        val shade = Color.Black.copy(alpha = 0.52f)
        if (selected.top > imageBounds.top) {
            drawRect(
                shade,
                Offset(imageBounds.left, imageBounds.top),
                Size(imageBounds.width, selected.top - imageBounds.top)
            )
        }
        if (selected.bottom < imageBounds.bottom) {
            drawRect(
                shade,
                Offset(imageBounds.left, selected.bottom),
                Size(imageBounds.width, imageBounds.bottom - selected.bottom)
            )
        }
        if (selected.left > imageBounds.left) {
            drawRect(
                shade,
                Offset(imageBounds.left, selected.top),
                Size(selected.left - imageBounds.left, selected.height)
            )
        }
        if (selected.right < imageBounds.right) {
            drawRect(
                shade,
                Offset(selected.right, selected.top),
                Size(imageBounds.right - selected.right, selected.height)
            )
        }

        drawRect(
            color = Color(0xFF70A0FF),
            topLeft = Offset(selected.left, selected.top),
            size = Size(selected.width, selected.height),
            style = Stroke(width = 3.dp.toPx())
        )
        val handleRadius = 5.dp.toPx()
        listOf(
            Offset(selected.left, selected.top),
            Offset(selected.right, selected.top),
            Offset(selected.right, selected.bottom),
            Offset(selected.left, selected.bottom)
        ).forEach { drawCircle(Color.White, handleRadius, it) }
    }
}
