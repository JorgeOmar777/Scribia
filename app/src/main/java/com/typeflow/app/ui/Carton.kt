package com.typeflow.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colores de carpetas y portadas: los del cartón y la tela de papelería, no los de la interfaz. */
internal object Tintes {
    private val TODOS = linkedMapOf(
        "kraft" to Color(0xFFC9A26B), "amarillo" to Color(0xFFE8B62C), "coral" to Color(0xFFD9694F), "vino" to Color(0xFF9C3F4E),
        "morado" to Color(0xFF7A5BA6), "azul" to Color(0xFF3F6FB5), "cielo" to Color(0xFF6FA8CF), "verde" to Color(0xFF4F8A68),
        "olivo" to Color(0xFF8B8F4A), "grafito" to Color(0xFF4A4F58)
    )
    val PORTADAS = listOf("azul", "verde", "vino", "morado", "coral", "grafito", "amarillo")
    val lista get() = TODOS.toList()
    fun de(nombre: String): Color = TODOS[nombre] ?: TODOS.getValue("kraft")
    fun nombreDe(nombre: String): String = if (nombre in TODOS) nombre else "kraft"
}

@Composable
internal fun ElegirTinte(actual: String, compacto: Boolean = false, conNinguna: Boolean = false, onElegir: (String) -> Unit) {
    val elegido = Tintes.nombreDe(actual)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = if (compacto) 2.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(if (compacto) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (conNinguna) BotonTexto("Sin portada", { onElegir("") })
        Tintes.lista.forEach { (nombre, color) ->
            val si = nombre == elegido
            val t by animateDpAsState(if (si) 34.dp else 28.dp, spring(dampingRatio = 0.5f, stiffness = 500f), label = "tinte")
            Box(Modifier.size(40.dp).clip(CircleShape).selectable(si, role = Role.RadioButton) { onElegir(nombre) }.semantics { contentDescription = "Color $nombre" }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(t).clip(CircleShape).background(color).border(if (si) 2.5.dp else 0.dp, if (si) Tf.c.texto else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                    if (si) Icon(Iconos.Listo, null, Modifier.size(17.dp), tint = if (color.luminance() > 0.45f) Color(0xFF24272D) else Color.White)
                }
            }
        }
    }
}

/** Carpeta de cartón con pestaña. Si tiene algo dentro, asoman las hojas. */
@Composable
internal fun DibujoCarpeta(color: Color, modifier: Modifier = Modifier, hojas: Int = 0) {
    Box(modifier) {
        val asoma by animateDpAsState(if (hojas > 0) 0.dp else 14.dp, spring(dampingRatio = 0.7f, stiffness = 300f), label = "hojas")
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val alto = minOf(h * 0.80f, w * 0.80f)
            val y0 = (h - alto) / 2 + alto * 0.03f
            val r = w * 0.045f
            val fondo = lerp(color, Color.Black, 0.17f)
            // respaldo con la pestaña a la izquierda
            drawPath(Path().apply {
                val p = y0 - alto * 0.02f
                moveTo(0f, y0 + alto - r); lineTo(0f, p + r); quadraticTo(0f, p, r, p)
                lineTo(w * 0.34f, p); cubicTo(w * 0.40f, p, w * 0.40f, p + alto * 0.11f, w * 0.46f, p + alto * 0.11f)
                lineTo(w - r, p + alto * 0.11f); quadraticTo(w, p + alto * 0.11f, w, p + alto * 0.11f + r)
                lineTo(w, y0 + alto - r); quadraticTo(w, y0 + alto, w - r, y0 + alto); lineTo(r, y0 + alto); quadraticTo(0f, y0 + alto, 0f, y0 + alto - r); close()
            }, fondo)
            val baja = asoma.toPx()
            for (i in 0 until hojas.coerceAtMost(3)) {
                val a = w * (0.075f + 0.02f * i); val y = y0 + alto * (0.185f - 0.035f * (hojas.coerceAtMost(3) - 1 - i)) + baja
                drawRoundRect(lerp(Color(0xFFFDFDFB), Color(0xFFD9DDE3), 0.16f * (hojas.coerceAtMost(3) - 1 - i)), Offset(a, y), Size(w - 2 * a, alto * 0.5f), CornerRadius(w * 0.018f))
                if (i == hojas.coerceAtMost(3) - 1) for (k in 1..2) drawLine(Color(0xFFB9CDE6), Offset(a + w * 0.05f, y + alto * 0.065f * k), Offset(w - a - w * 0.05f, y + alto * 0.065f * k), 1.dp.toPx())
            }
            val f = y0 + alto * 0.32f
            drawPath(Path().apply {
                moveTo(0f, y0 + alto - r); lineTo(0f, f + r); quadraticTo(0f, f, r, f); lineTo(w - r, f); quadraticTo(w, f, w, f + r)
                lineTo(w, y0 + alto - r); quadraticTo(w, y0 + alto, w - r, y0 + alto); lineTo(r, y0 + alto); quadraticTo(0f, y0 + alto, 0f, y0 + alto - r); close()
            }, color)
            drawLine(Color.White.copy(alpha = 0.32f), Offset(r, f + 1.dp.toPx()), Offset(w - r, f + 1.dp.toPx()), 1.4.dp.toPx())
        }
    }
}

/** Portada de libreta: lomo cosido, etiqueta con el nombre y las orillas de las hojas. */
@Composable
internal fun DibujoLibreta(color: Color, titulo: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val chica = maxWidth < 80.dp
        val alto = maxHeight
        val forma = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = if (chica) 5.dp else 10.dp, bottomEnd = if (chica) 5.dp else 10.dp)
        // el canto de las hojas, que asoma a la derecha
        Box(Modifier.fillMaxSize().padding(start = 6.dp, top = 3.dp, bottom = 1.dp).clip(forma).background(Color(0xFFE9EAE6)))
        Box(Modifier.fillMaxSize().padding(end = if (chica) 2.dp else 4.dp, bottom = 3.dp).clip(forma).background(color)) {
            Box(Modifier.fillMaxHeight().width(if (chica) 6.dp else 14.dp).background(lerp(color, Color.Black, 0.24f)))
            if (!chica) {
                Canvas(Modifier.fillMaxHeight().width(14.dp)) {
                    val paso = 11.dp.toPx()
                    var y = paso
                    while (y < size.height - paso * 0.6f) { drawLine(Color.White.copy(alpha = 0.55f), Offset(size.width * 0.5f, y), Offset(size.width * 0.5f, y + paso * 0.5f), 1.3.dp.toPx()); y += paso }
                }
                Box(
                    Modifier.align(Alignment.TopCenter).offset(x = 7.dp, y = alto * 0.17f).fillMaxWidth(0.68f).clip(RoundedCornerShape(3.dp)).background(Color(0xFFFDFDFB)).padding(horizontal = 8.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) { Text(titulo, style = Tf.t.etiqueta.copy(fontSize = 12.5.sp, lineHeight = 15.sp), color = Color(0xFF24272D), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                Box(Modifier.align(Alignment.CenterEnd).offset(x = (-13).dp).fillMaxHeight().width(3.dp).background(lerp(color, Color.Black, 0.34f)))
            }
        }
    }
}
