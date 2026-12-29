package com.typeflow.app.ui

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.typeflow.app.R

/**
 * Los colores salen del objeto que da nombre a todo esto: el barniz amarillo del lápiz para lo que se
 * pulsa, grafito para lo que se lee, el azul de los renglones para lo que está elegido y la goma para
 * lo que se borra. Los fondos son neutros y fríos para que el papel destaque sobre ellos.
 */
@Immutable
internal data class Colores(
    val fondo: Color,
    val superficie: Color,
    val hundido: Color,
    val texto: Color,
    val suave: Color,
    val tenue: Color,
    val linea: Color,
    val lapiz: Color,
    val lapizFuerte: Color,
    val sobreLapiz: Color,
    val lapizTinte: Color,
    val azul: Color,
    val azulTinte: Color,
    val goma: Color,
    val gomaTinte: Color,
    val verde: Color,
    val papel: Color,
    val renglon: Color,
    val margen: Color,
    val oscuro: Boolean
)

internal val ColoresClaros = Colores(
    fondo = Color(0xFFF1F3F6),
    superficie = Color(0xFFFFFFFF),
    hundido = Color(0xFFE7EAEF),
    texto = Color(0xFF24272D),
    suave = Color(0xFF59606B),
    tenue = Color(0xFF8A919C),
    linea = Color(0xFFDADEE5),
    lapiz = Color(0xFFF7BE22),
    lapizFuerte = Color(0xFF8A6100),
    sobreLapiz = Color(0xFF24272D),
    lapizTinte = Color(0xFFFFF1C9),
    azul = Color(0xFF2F63AE),
    azulTinte = Color(0xFFE2ECF9),
    goma = Color(0xFFC43D4B),
    gomaTinte = Color(0xFFFBE6E8),
    verde = Color(0xFF2E7D57),
    papel = Color(0xFFFDFDFB),
    renglon = Color(0xFFB9CDE6),
    margen = Color(0xFFE59A9D),
    oscuro = false
)

internal val ColoresOscuros = Colores(
    fondo = Color(0xFF1B1E23),
    superficie = Color(0xFF25292F),
    hundido = Color(0xFF15171B),
    texto = Color(0xFFECEEF2),
    suave = Color(0xFFB4BAC5),
    tenue = Color(0xFF858C98),
    linea = Color(0xFF383D46),
    lapiz = Color(0xFFF7BE22),
    lapizFuerte = Color(0xFFF9CD57),
    sobreLapiz = Color(0xFF24272D),
    lapizTinte = Color(0xFF453A1C),
    azul = Color(0xFF8FB6EC),
    azulTinte = Color(0xFF2A3A52),
    goma = Color(0xFFF08A93),
    gomaTinte = Color(0xFF4A2A30),
    verde = Color(0xFF7CC9A2),
    papel = Color(0xFFF6F5F0),
    renglon = Color(0xFFB9CDE6),
    margen = Color(0xFFE59A9D),
    oscuro = true
)

private val LocalColores = staticCompositionLocalOf { ColoresClaros }
internal val LocalSinAnimacion = staticCompositionLocalOf { false }

internal val Fira = FontFamily(
    Font(R.font.fira_sans_regular, FontWeight.Normal),
    Font(R.font.fira_sans_medium, FontWeight.Medium),
    Font(R.font.fira_sans_semibold, FontWeight.SemiBold)
)

/** Escala tipográfica. Un solo tipo de letra: la otra voz de la app es la escritura de la persona. */
@Immutable
internal object Letra {
    private fun estilo(tam: Double, alto: Double, peso: FontWeight, esp: Double = 0.0) =
        TextStyle(fontFamily = Fira, fontSize = tam.sp, lineHeight = alto.sp, fontWeight = peso, letterSpacing = esp.sp)

    val titular = estilo(27.0, 32.0, FontWeight.SemiBold, -0.3)
    val titulo = estilo(20.0, 26.0, FontWeight.SemiBold, -0.1)
    val seccion = estilo(16.5, 22.0, FontWeight.SemiBold)
    val cuerpo = estilo(15.5, 22.5, FontWeight.Normal)
    val fuerte = estilo(15.5, 21.0, FontWeight.Medium)
    val nota = estilo(13.5, 19.0, FontWeight.Normal)
    val etiqueta = estilo(13.5, 17.0, FontWeight.Medium)
    val pie = estilo(12.0, 15.0, FontWeight.Medium)
}

internal object Tf {
    val c: Colores
        @Composable @ReadOnlyComposable get() = LocalColores.current
    val t = Letra
}

@Composable
internal fun TemaTypeflow(tema: String, content: @Composable () -> Unit) {
    val oscuro = when (tema) {
        "claro" -> false
        "oscuro" -> true
        else -> isSystemInDarkTheme()
    }
    val c = if (oscuro) ColoresOscuros else ColoresClaros
    val esquema = if (oscuro) {
        darkColorScheme(
            primary = c.azul, onPrimary = c.fondo, primaryContainer = c.azulTinte, onPrimaryContainer = c.texto,
            secondary = c.lapiz, onSecondary = c.sobreLapiz, background = c.fondo, onBackground = c.texto,
            surface = c.superficie, onSurface = c.texto, surfaceVariant = c.hundido, onSurfaceVariant = c.suave,
            surfaceContainer = c.superficie, surfaceContainerLow = c.superficie, surfaceContainerHigh = c.superficie,
            surfaceContainerHighest = c.hundido, outline = c.linea, outlineVariant = c.linea, error = c.goma, onError = c.fondo
        )
    } else {
        lightColorScheme(
            primary = c.azul, onPrimary = Color.White, primaryContainer = c.azulTinte, onPrimaryContainer = c.texto,
            secondary = c.lapiz, onSecondary = c.sobreLapiz, background = c.fondo, onBackground = c.texto,
            surface = c.superficie, onSurface = c.texto, surfaceVariant = c.hundido, onSurfaceVariant = c.suave,
            surfaceContainer = c.superficie, surfaceContainerLow = c.superficie, surfaceContainerHigh = c.superficie,
            surfaceContainerHighest = c.hundido, outline = c.linea, outlineVariant = c.linea, error = c.goma, onError = Color.White
        )
    }
    val tipos = Typography().run {
        copy(
            titleLarge = Letra.titulo, titleMedium = Letra.seccion, titleSmall = Letra.fuerte,
            bodyLarge = Letra.cuerpo, bodyMedium = Letra.cuerpo, bodySmall = Letra.nota,
            labelLarge = Letra.fuerte, labelMedium = Letra.etiqueta, labelSmall = Letra.pie,
            headlineSmall = Letra.titulo, headlineMedium = Letra.titular
        )
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val ventana = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(ventana, view).apply {
                isAppearanceLightStatusBars = !oscuro
                isAppearanceLightNavigationBars = !oscuro
            }
        }
    }
    // quien desactivó las animaciones en su teléfono no debe verlas aquí
    val contexto = LocalContext.current
    val sinAnimacion = remember {
        Settings.Global.getFloat(contexto.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalColores provides c, LocalSinAnimacion provides sinAnimacion) {
        MaterialTheme(colorScheme = esquema, typography = tipos) {
            val presion = remember(c, sinAnimacion) { Presion(c.texto, sinAnimacion) }
            CompositionLocalProvider(LocalIndication provides presion, content = content)
        }
    }
}
