package com.typeflow.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.typeflow.app.pantallas.PantallaAjustes
import com.typeflow.app.pantallas.PantallaCaptura
import com.typeflow.app.pantallas.PantallaCrear
import com.typeflow.app.pantallas.PantallaDocumento
import com.typeflow.app.pantallas.PantallaEditor
import com.typeflow.app.pantallas.PantallaEscanear
import com.typeflow.app.pantallas.PantallaEscaneos
import com.typeflow.app.pantallas.PantallaEscribir
import com.typeflow.app.pantallas.PantallaEscritura
import com.typeflow.app.pantallas.PantallaFondoDigital
import com.typeflow.app.pantallas.PantallaFondoFoto
import com.typeflow.app.pantallas.PantallaFondos
import com.typeflow.app.pantallas.PantallaFormato
import com.typeflow.app.pantallas.PantallaInicio
import com.typeflow.app.pantallas.PantallaLicencias
import com.typeflow.app.pantallas.PantallaMiLetra
import com.typeflow.app.pantallas.PantallaNota
import com.typeflow.app.pantallas.PantallaNotas
import com.typeflow.app.pantallas.PantallaNuevaTipografia
import com.typeflow.app.pantallas.PantallaPerfil
import com.typeflow.app.pantallas.PantallaPracticarLetras
import com.typeflow.app.pantallas.PantallaPracticarMate
import com.typeflow.app.pantallas.PantallaTipografias
import com.typeflow.app.pantallas.PantallaTrabajos
import com.typeflow.app.pantallas.PantallaVerEscaneo
import com.typeflow.app.ui.Destino
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.Navegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.RayaDeLapiz
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.TemaTypeflow
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.recordarNavegador
import kotlinx.coroutines.launch

internal val LocalNucleo = staticCompositionLocalOf<Nucleo> { error("Sin núcleo") }

class MainActivity : ComponentActivity() {
    /** Navegación de esta ventana. También la usan las pruebas para recorrer las pantallas. */
    internal lateinit var navegador: Navegador
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val nucleo = (application as TypeflowApp).nucleo
        setContent {
            val tema by nucleo.ajustes.tema.collectAsState()
            TemaTypeflow(tema) {
                CompositionLocalProvider(LocalNucleo provides nucleo) { Aplicacion(recordarNavegador().also { navegador = it }) }
            }
        }
    }
}

@Composable
private fun Aplicacion(nav: Navegador) {
    val avisos = remember { SnackbarHostState() }
    val alcance = rememberCoroutineScope()
    val avisar: (String) -> Unit = remember {
        { texto -> alcance.launch { avisos.currentSnackbarData?.dismiss(); avisos.showSnackbar(texto) } }
    }
    val guardado = rememberSaveableStateHolder()
    val quieto = LocalSinAnimacion.current
    val ancha = LocalConfiguration.current.screenWidthDp >= 720
    val conBarra = nav.actual.pantalla in Pantalla.PESTANAS

    // al salir de una pantalla se olvida lo que tenía a medias; las pestañas y lo que sigue abierto se conservan
    val visitadas = remember { HashSet<String>() }
    LaunchedEffect(nav.pila.map { it.clave }) {
        val abiertas = nav.pila.map { it.clave }.toSet()
        visitadas += nav.pila.filter { it.visita > 0 }.map { it.clave }
        (visitadas - abiertas).forEach { guardado.removeState(it); visitadas -= it }
    }

    BackHandler(enabled = nav.pila.size > 1) { nav.atras() }
    CompositionLocalProvider(LocalNavegador provides nav, LocalAvisar provides avisar) {
        Row(Modifier.fillMaxSize().background(Tf.c.fondo)) {
            if (ancha && conBarra) Riel(nav)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = nav.actual, label = "pantalla", contentKey = { it.clave },
                        transitionSpec = {
                            if (quieto) EnterTransition.None togetherWith ExitTransition.None
                            else if (nav.sentido == 0) fadeIn(tween(150)) togetherWith fadeOut(tween(90))
                            else {
                                val s = nav.sentido
                                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it * s / 7 } + fadeIn(tween(190))) togetherWith
                                    (slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { -it * s / 12 } + fadeOut(tween(110)))
                            }
                        }
                    ) { d ->
                        guardado.SaveableStateProvider(d.clave) { Box(Modifier.fillMaxSize().background(Tf.c.fondo)) { Contenido(d) } }
                    }
                    SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter).then(if (conBarra) Modifier.padding(bottom = 8.dp) else Modifier.navigationBarsPadding().padding(bottom = 80.dp))) { data ->
                        Snackbar(data, containerColor = Tf.c.texto, contentColor = Tf.c.superficie, shape = RoundedCornerShape(12.dp))
                    }
                }
                if (!ancha && conBarra) BarraInferior(nav)
            }
        }
    }
}

@Composable
private fun Contenido(d: Destino) {
    when (d.pantalla) {
        Pantalla.Inicio -> PantallaInicio()
        Pantalla.Trabajos -> PantallaTrabajos()
        Pantalla.Crear -> PantallaCrear()
        Pantalla.MiLetra -> PantallaMiLetra()
        Pantalla.Ajustes -> PantallaAjustes()
        Pantalla.CrearTexto -> PantallaEscribir(calculo = false, origen = d.dato)
        Pantalla.CrearCalculo -> PantallaEscribir(calculo = true, origen = d.dato)
        Pantalla.Escritura -> PantallaEscritura(calculo = d.dato == "calculo")
        Pantalla.Documento -> PantallaDocumento(d.dato.toLong())
        Pantalla.Editor -> PantallaEditor(d.dato.toLong(), d.extra.toIntOrNull() ?: 0)
        Pantalla.Escanear -> PantallaEscanear(calculo = d.dato == "calculo")
        Pantalla.Escaneos -> PantallaEscaneos()
        Pantalla.VerEscaneo -> PantallaVerEscaneo(d.dato.toLong(), recien = d.extra == "nuevo")
        Pantalla.Tipografias -> PantallaTipografias()
        Pantalla.NuevaTipografia -> PantallaNuevaTipografia()
        Pantalla.Perfil -> PantallaPerfil(d.dato)
        Pantalla.PracticarLetras -> PantallaPracticarLetras()
        Pantalla.PracticarMate -> PantallaPracticarMate()
        Pantalla.Captura -> PantallaCaptura(d.dato, d.extra)
        Pantalla.FormatoRespuesta -> PantallaFormato()
        Pantalla.Fondos -> PantallaFondos()
        Pantalla.FondoDigital -> PantallaFondoDigital(d.dato)
        Pantalla.FondoFoto -> PantallaFondoFoto(d.dato)
        Pantalla.Notas -> PantallaNotas()
        Pantalla.Nota -> PantallaNota(d.dato.toLong())
        Pantalla.Licencias -> PantallaLicencias()
    }
}

private data class Pestana(val pantalla: Pantalla, val nombre: String, val icono: ImageVector)

private val pestanas = listOf(
    Pestana(Pantalla.Inicio, "Inicio", Iconos.Inicio), Pestana(Pantalla.Trabajos, "Trabajos", Iconos.Trabajos),
    Pestana(Pantalla.Crear, "Crear", Iconos.Crear), Pestana(Pantalla.MiLetra, "Mi letra", Iconos.Tipografia),
    Pestana(Pantalla.Ajustes, "Ajustes", Iconos.Ajustes)
)

@Composable
private fun BarraInferior(nav: Navegador) {
    Column(Modifier.fillMaxWidth().background(Tf.c.superficie)) {
        Raya()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            pestanas.forEach { p -> BotonPestana(p, nav, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Riel(nav: Navegador) {
    Column(
        Modifier.fillMaxHeight().width(96.dp).background(Tf.c.superficie).statusBarsPadding().navigationBarsPadding().padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally
    ) { pestanas.forEach { p -> BotonPestana(p, nav, Modifier.fillMaxWidth()) } }
}

@Composable
private fun BotonPestana(p: Pestana, nav: Navegador, modifier: Modifier) {
    val c = Tf.c
    val aqui = nav.actual.pantalla == p.pantalla
    Column(
        modifier.selectable(selected = aqui, role = Role.Tab, onClick = { nav.ir(p.pantalla) }).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (p.pantalla == Pantalla.Crear) {
            // crear es la acción de la app: lleva el color del lápiz esté o no elegida
            Box(Modifier.size(width = 46.dp, height = 30.dp).clip(RoundedCornerShape(10.dp)).background(c.lapiz), contentAlignment = Alignment.Center) {
                Icon(p.icono, null, Modifier.size(22.dp), tint = c.sobreLapiz)
            }
        } else {
            Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) { Icon(p.icono, null, Modifier.size(24.dp), tint = if (aqui) c.texto else c.suave) }
        }
        Text(p.nombre, style = Tf.t.pie, color = if (aqui) c.texto else c.suave, modifier = Modifier.padding(top = 1.dp))
        Box(Modifier.height(6.dp).width(28.dp)) { if (aqui) RayaDeLapiz(Modifier.fillMaxSize()) }
    }
}
