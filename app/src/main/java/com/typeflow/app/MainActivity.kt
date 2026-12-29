package com.typeflow.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.typeflow.app.audio.Grabadora
import com.typeflow.app.audio.Transcrita
import com.typeflow.app.pantallas.FranjaGrabando
import com.typeflow.app.pantallas.GUIA_VISTA
import com.typeflow.app.pantallas.PantallaAjustes
import com.typeflow.app.pantallas.PantallaAudio
import com.typeflow.app.pantallas.PantallaBiblioteca
import com.typeflow.app.pantallas.PantallaCaptura
import com.typeflow.app.pantallas.PantallaComparar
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
import com.typeflow.app.pantallas.PantallaGuia
import com.typeflow.app.pantallas.PantallaHojaNueva
import com.typeflow.app.pantallas.PantallaInicio
import com.typeflow.app.pantallas.PantallaLetrasDeFoto
import com.typeflow.app.pantallas.PantallaLicencias
import com.typeflow.app.pantallas.PantallaMiLetra
import com.typeflow.app.pantallas.PantallaNota
import com.typeflow.app.pantallas.PantallaNotas
import com.typeflow.app.pantallas.PantallaNuevaTipografia
import com.typeflow.app.pantallas.PantallaPapelera
import com.typeflow.app.pantallas.PantallaPerfil
import com.typeflow.app.pantallas.PantallaPracticarLetras
import com.typeflow.app.pantallas.PantallaPracticarMate
import com.typeflow.app.pantallas.PantallaTipografias
import com.typeflow.app.pantallas.PantallaVerEscaneo
import com.typeflow.app.ui.Avisador
import com.typeflow.app.ui.Destino
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.LocalSinAnimacion
import com.typeflow.app.ui.LocalTraslado
import com.typeflow.app.ui.LugarDeAvisos
import com.typeflow.app.ui.Navegador
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.RayaDeLapiz
import com.typeflow.app.ui.TemaTypeflow
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Traslado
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
                CompositionLocalProvider(LocalNucleo provides nucleo) { Aplicacion(recordarNavegador(conGuia = nucleo.ajustes.dato(GUIA_VISTA, "").isEmpty()).also { navegador = it }) }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Aplicacion(nav: Navegador) {
    val avisar = remember { Avisador() }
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

    val nucleo = LocalNucleo.current
    LaunchedEffect(nucleo) {
        nucleo.reproductor.alFallar = { avisar(it) }
        nucleo.transcriptor.alTerminar = { a, como -> avisar.con(when (como) { "error" -> "No se pudo pasar a texto «${a.nombre}»"; Transcrita.NADA -> "No se entendió nada en «${a.nombre}»"; else -> "«${a.nombre}» ya tiene texto" }, Iconos.Transcribir, "Ver") { nav.ir(Pantalla.Audio, a.id.toString()) } }
        launch { nucleo.recuperadas.collect { k -> if (k > 0) { nucleo.avisadas(); avisar.con(if (k == 1) "Se recuperó una grabación que había quedado a medias" else "Se recuperaron $k grabaciones que habían quedado a medias", Iconos.Microfono, "Ver") { nav.ir(Pantalla.Notas, "audio") } } } }
        nucleo.grabadora.sucesos.collect { s -> val a = s.audio; if (a == null) avisar(s.texto) else avisar.con(s.texto, Iconos.Microfono, "Abrir") { nav.ir(Pantalla.Audio, a.id.toString()) } }
    }

    BackHandler(enabled = nav.pila.size > 1) { nav.atras() }
    CompositionLocalProvider(LocalNavegador provides nav, LocalAvisar provides avisar) {
        // con el teléfono acostado, los botones del sistema y la muesca de la cámara quedan a los lados: nada se dibuja debajo de ellos
        Row(Modifier.fillMaxSize().background(Tf.c.fondo).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            if (ancha && conBarra) Riel(nav)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                // en cualquier pantalla se ve que el micrófono está abierto, y ahí mismo se detiene
                val grabando = LocalNucleo.current.grabadora.estado.collectAsState().value.fase != Grabadora.Fase.Nada
                val aLaVista = grabando && !(nav.actual.pantalla == Pantalla.Notas)
                AnimatedVisibility(aLaVista, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(Modifier.background(Tf.c.superficie).statusBarsPadding()) { FranjaGrabando { nav.ir(Pantalla.Notas, "audio") }; Raya() }
                }
                var fondoDeLaCaja by remember { mutableFloatStateOf(0f) }
                // la barra de abajo ya deja libre la zona de gestos: lo de arriba no tiene que volver a hacerlo
                Box(Modifier.onGloballyPositioned { fondoDeLaCaja = it.positionInWindow().y + it.size.height }.weight(1f).fillMaxWidth().then(if (!ancha && conBarra) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier).then(if (aLaVista) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
                    SharedTransitionLayout(Modifier.fillMaxSize()) { AnimatedContent(
                        targetState = nav.actual, label = "pantalla", contentKey = { it.clave },
                        transitionSpec = {
                            if (quieto) EnterTransition.None togetherWith ExitTransition.None
                            // entre la biblioteca y un documento lo que se mueve es la hoja; lo demás solo cede el lugar
                            else if (nav.sentido == 0 || esAbrirHoja(initialState, targetState)) fadeIn(tween(190)) togetherWith fadeOut(tween(130))
                            else {
                                val s = nav.sentido
                                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it * s / 7 } + fadeIn(tween(190))) togetherWith
                                    (slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { -it * s / 12 } + fadeOut(tween(110)))
                            }
                        }
                    ) { d ->
                        val traslado = remember(this@SharedTransitionLayout, this@AnimatedContent) { Traslado(this@SharedTransitionLayout, this@AnimatedContent) }
                        CompositionLocalProvider(LocalTraslado provides traslado) {
                            guardado.SaveableStateProvider(d.clave) { Box(Modifier.fillMaxSize().background(Tf.c.fondo)) { Contenido(d) } }
                        }
                    } }
                    // donde abajo hay teclas o herramientas, el aviso sale arriba: no debe tapar lo que se está usando
                    val arriba = nav.actual.pantalla in CON_HERRAMIENTAS_ABAJO
                    // si la pantalla tiene botones fijos abajo, justo encima de ellos
                    val techo = avisar.techo?.takeIf { it < fondoDeLaCaja }?.let { with(LocalDensity.current) { (fondoDeLaCaja - it).toDp() } }
                    LugarDeAvisos(
                        avisar, Modifier.align(if (arriba) Alignment.TopCenter else Alignment.BottomCenter)
                            .then(if (arriba) Modifier.statusBarsPadding().padding(top = 66.dp) else if (techo != null) Modifier.padding(bottom = techo + 10.dp) else if (conBarra) Modifier.padding(bottom = 10.dp) else Modifier.navigationBarsPadding().padding(bottom = 16.dp)), arriba
                    )
                }
                if (!ancha && conBarra) BarraInferior(nav)
            }
        }
    }
}

private fun esAbrirHoja(a: Destino, b: Destino) = (a.pantalla == Pantalla.Documento && b.pantalla in Pantalla.PESTANAS) || (b.pantalla == Pantalla.Documento && a.pantalla in Pantalla.PESTANAS)

private val CON_HERRAMIENTAS_ABAJO = setOf(Pantalla.Nota, Pantalla.Editor, Pantalla.HojaNueva, Pantalla.Captura)

@Composable
private fun Contenido(d: Destino) {
    when (d.pantalla) {
        Pantalla.Inicio -> PantallaInicio()
        Pantalla.Trabajos -> PantallaBiblioteca()
        Pantalla.Crear -> PantallaCrear()
        Pantalla.MiLetra -> PantallaMiLetra()
        Pantalla.Ajustes -> PantallaAjustes()
        Pantalla.CrearTexto -> PantallaEscribir(calculo = false, origen = d.dato, lugar = d.extra.toLongOrNull() ?: 0)
        Pantalla.CrearCalculo -> PantallaEscribir(calculo = true, origen = d.dato, lugar = d.extra.toLongOrNull() ?: 0)
        Pantalla.Escritura -> PantallaEscritura(calculo = d.dato == "calculo")
        Pantalla.Documento -> PantallaDocumento(d.dato.toLong())
        Pantalla.HojaNueva -> PantallaHojaNueva(d.dato.toLongOrNull() ?: 0)
        Pantalla.Editor -> PantallaEditor(d.dato.toLong(), d.extra)
        Pantalla.Escanear -> PantallaEscanear(calculo = d.dato == "calculo")
        Pantalla.Escaneos -> PantallaEscaneos()
        Pantalla.VerEscaneo -> PantallaVerEscaneo(d.dato.toLong(), recien = d.extra == "nuevo")
        Pantalla.Tipografias -> PantallaTipografias()
        Pantalla.NuevaTipografia -> PantallaNuevaTipografia()
        Pantalla.Perfil -> PantallaPerfil(d.dato)
        Pantalla.LetrasDeFoto -> PantallaLetrasDeFoto(d.dato)
        Pantalla.Comparar -> PantallaComparar(d.dato)
        Pantalla.PracticarLetras -> PantallaPracticarLetras()
        Pantalla.PracticarMate -> PantallaPracticarMate()
        Pantalla.Captura -> PantallaCaptura(d.dato, d.extra)
        Pantalla.FormatoRespuesta -> PantallaFormato()
        Pantalla.Fondos -> PantallaFondos()
        Pantalla.FondoDigital -> PantallaFondoDigital(d.dato)
        Pantalla.FondoFoto -> PantallaFondoFoto(d.dato)
        Pantalla.Notas -> PantallaNotas(d.dato)
        Pantalla.Nota -> PantallaNota(d.dato.toLong(), d.extra)
        Pantalla.Audio -> PantallaAudio(d.dato.toLong())
        Pantalla.Papelera -> PantallaPapelera()
        Pantalla.Licencias -> PantallaLicencias()
        Pantalla.Guia -> PantallaGuia(desdeAjustes = d.extra == "ajustes")
    }
}

private data class Pestana(val pantalla: Pantalla, val nombre: String, val icono: ImageVector)

private val pestanas = listOf(
    Pestana(Pantalla.Inicio, "Inicio", Iconos.Inicio), Pestana(Pantalla.Trabajos, "Biblioteca", Iconos.Trabajos),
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
    val quieto = LocalSinAnimacion.current
    // la raya se traza debajo de la pestaña a la que se llega y se borra de la que se deja
    val raya = animateFloatAsState(if (aqui) 1f else 0f, if (quieto) snap() else tween(if (aqui) 260 else 120, if (aqui) 60 else 0), label = "raya")
    val brinco by animateFloatAsState(if (aqui && !quieto) 1.12f else 1f, spring(dampingRatio = 0.45f, stiffness = 520f), label = "icono")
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
            Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) { Icon(p.icono, null, Modifier.graphicsLayer { scaleX = brinco; scaleY = brinco }.size(24.dp), tint = if (aqui) c.texto else c.suave) }
        }
        Text(p.nombre, style = Tf.t.pie, color = if (aqui) c.texto else c.suave, modifier = Modifier.padding(top = 1.dp))
        RayaDeLapiz(Modifier.height(6.dp).width(28.dp)) { raya.value }
    }
}
