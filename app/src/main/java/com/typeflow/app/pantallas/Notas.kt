package com.typeflow.app.pantallas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.typeflow.app.LocalNucleo
import com.typeflow.app.Nucleo
import com.typeflow.app.datos.Fondo
import com.typeflow.app.datos.Tipo
import com.typeflow.app.datos.Trabajo
import com.typeflow.app.lienzo.LienzoTinta
import com.typeflow.app.lienzo.ReconocedorTinta
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.Zona
import com.typeflow.app.motor.mensajeDe
import com.typeflow.app.motor.textos
import com.typeflow.app.ui.Barra
import com.typeflow.app.ui.BotonIcono
import com.typeflow.app.ui.BotonLapiz
import com.typeflow.app.ui.BotonTexto
import com.typeflow.app.ui.Cargando
import com.typeflow.app.ui.Campo
import com.typeflow.app.ui.DialogoConfirmar
import com.typeflow.app.ui.DialogoTexto
import com.typeflow.app.ui.Iconos
import com.typeflow.app.ui.LocalAvisar
import com.typeflow.app.ui.LocalNavegador
import com.typeflow.app.ui.Menu
import com.typeflow.app.ui.OpcionMenu
import com.typeflow.app.ui.Panel
import com.typeflow.app.ui.Pantalla
import com.typeflow.app.ui.Pie
import com.typeflow.app.ui.Raya
import com.typeflow.app.ui.Tf
import com.typeflow.app.ui.Vacio
import com.typeflow.app.ui.alcanceDePantalla
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Free Notes: cuadernos para escribir y dibujar a mano, con los mismos lápices, tintas, hojas y letra. */
@Composable
internal fun PantallaNotas() {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val todos by n.trabajos.todos.collectAsState(null)
    val estilo by n.ajustes.estilo.collectAsState()
    var creando by remember { mutableStateOf(false) }
    fun nueva() {
        if (creando) return
        creando = true
        alcance.launch {
            runCatching { n.trabajos.crearNota(estilo) }.onSuccess { n.ajustes.marcarNotaNueva(it.id); nav.ir(Pantalla.Nota, it.id.toString()) }.onFailure { avisar(mensajeDe(it, "No se pudo crear la nota.")) }
            creando = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Barra("Free Notes", { nav.atras() })
        val notas = todos?.filter { it.tipo == Tipo.NOTA } ?: return@Column
        if (notas.isEmpty()) Vacio("Una hoja libre para lo que quieras", "Escribe y dibuja con el dedo o con lápiz táctil. También puedes poner texto con tu propia letra.", Modifier.weight(1f), Iconos.Nota)
        else RejillaTrabajos(notas, Modifier.weight(1f).padding(top = 8.dp))
        Pie { BotonLapiz("Nueva nota", ::nueva, Modifier.weight(1f).testTag("nueva"), Iconos.PaginaNueva, ocupado = creando) }
    }
}

private enum class Util { Lapiz, Goma, Mano, Texto, Seleccionar, Inteligente }

/** Un cuaderno abierto. Los trazos se ven al instante y el motor los repinta con su material en cuanto puede. */
internal class SesionNota(private val n: Nucleo, val nota: Trabajo, private val alcance: CoroutineScope, private val avisar: (String) -> Unit, val esNueva: Boolean) {
    var imagen by mutableStateOf<Bitmap?>(null)
        private set
    var pagina by mutableStateOf(0)
        private set
    var paginas by mutableStateOf(1)
        private set
    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set
    var marcoSeleccion by mutableStateOf<FloatArray?>(null)
        private set
    var objetosSeleccionados by mutableStateOf<List<Int>>(emptyList())
        private set
    var falla by mutableStateOf<String?>(null)
        private set
    /** Trazos que ya se hicieron y el motor todavía no pinta. */
    val enCamino = mutableStateListOf<Trazo>()
    var vista: LienzoTinta? = null

    /** Lo último que dijo la calculadora; null si no hay nada que mostrar. */
    var calculo by mutableStateOf<AvisoCalculo?>(null)
    var seleccionEsResultado by mutableStateOf(false)
        private set
    /** Cambia cuando se borra o se deshace algo: una lectura que venía en camino ya no se escribe. */
    private var version = 0

    private val hojas = LinkedHashMap<Int, Bitmap>()
    private val atrasadas = HashSet<Int>()
    private val candado = Mutex()
    private var numero = 0
    private var pausa: Job? = null
    private var cambios = false
    val hayCambios: Boolean get() = cambios || enCamino.isNotEmpty()
    private var ancho = 0
    private var alto = 0

    suspend fun abrir() = seguro("No se pudo abrir la nota.") {
        val o = Motor.json("editor_abrir", n.trabajos.escena(nota).absolutePath)
        numero = o.optInt("sesion")
        paginas = o.getInt("paginas")
        if (o.optBoolean("atrasada")) { atrasadas += 0 until paginas; cambios = true }
        mostrar(o)
    }

    private suspend fun mostrar(o: JSONObject) {
        val p = o.getInt("pagina")
        ancho = o.getInt("ancho"); alto = o.getInt("alto")
        paginas = o.getInt("paginas")
        puedeDeshacer = o.getBoolean("deshacer"); puedeRehacer = o.getBoolean("rehacer")
        imagen = hojas[p] ?: cargar(p)
        pagina = p
    }

    private suspend fun cargar(p: Int): Bitmap {
        val guardada = if (p in atrasadas) null else withContext(Dispatchers.IO) {
            File(n.trabajos.carpeta(nota), "pagina_${p + 1}.jpg").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inMutable = true }) }
        }?.takeIf { it.width == ancho && it.height == alto && it.isMutable }
        val b = guardada ?: checkNotNull(Motor.zona(p, Zona(0, 0, ancho, alto))) { "No se pudo pintar la página." }
        while (hojas.size >= 3) hojas.remove(hojas.keys.first())
        hojas[p] = b
        return b
    }

    private suspend fun parchar(p: Int, o: JSONObject) {
        Zona.deJson(o)?.let { z -> Motor.zona(p, z)?.let { parche -> hojas[p]?.let { Canvas(it).drawBitmap(parche, z.x0.toFloat(), z.y0.toFloat(), Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }) } } }
        vista?.invalidate()
    }

    fun trazo(t: Trazo, tinta: String, grosor: Float) {
        limpiarSeleccion()
        enCamino += t
        val p = pagina
        lanzar {
            try {
                val o = Motor.json("nota_trazo", p, t.aJson().toString(), tinta, grosor)
                parchar(p, o)
                puedeDeshacer = true; puedeRehacer = false
                tocada(p)
            } finally { enCamino.remove(t) }
        }
    }

    fun borrar(puntos: FloatArray, radio: Float) {
        limpiarSeleccion()
        version++; calculo = null
        val p = pagina
        lanzar {
            val a = JSONArray().apply { puntos.forEach { put(Math.round(it * 10) / 10.0) } }
            val o = Motor.json("nota_borrador", p, a.toString(), radio)
            if (!o.isNull("zona")) { parchar(p, o); puedeDeshacer = true; puedeRehacer = false; tocada(p) }
        }
    }

    fun historial(funcion: String) = lanzar {
        limpiarSeleccion()
        version++; calculo = null
        val o = Motor.json(funcion, pagina)
        val p = o.optInt("pagina", pagina)
        if (p != pagina) mostrar(o.getJSONObject("estado"))
        parchar(p, o)
        o.getJSONObject("estado").let { puedeDeshacer = it.getBoolean("deshacer"); puedeRehacer = it.getBoolean("rehacer") }
        tocada(p)
    }

    fun texto(x: Float, y: Float, texto: String, calculo: Boolean, tinta: String) = lanzar {
        limpiarSeleccion()
        val o = Motor.json("editor_insertar", pagina, x, y, texto, calculo, tinta)
        parchar(pagina, o)
        puedeDeshacer = true; puedeRehacer = false
        val faltan = o.optJSONArray("faltan").textos()
        if (faltan.isNotEmpty()) avisar("Tu letra no tiene: ${faltan.joinToString(" ")}")
        tocada(pagina)
    }

    // ---------------------------------------------------------------- calculadora
    /** Texto puesto con el teclado que termina en «=»: se resuelve como cualquier operación. */
    fun textoYResolver(x: Float, y: Float, texto: String, tinta: String, letra: String) {
        val p = pagina
        lanzar {
            limpiarSeleccion()
            val o = Motor.json("editor_insertar", p, x, y, texto, false, tinta)
            parchar(p, o)
            puedeDeshacer = true; puedeRehacer = false
            tocada(p)
            val i = o.optInt("nuevo", -1)
            if (i >= 0) {
                val leido = Motor.json("nota_calc_seleccion", p, JSONArray().put(i).toString())
                terminarCalculo(p, Motor.json("nota_calc_texto", leido.getString("texto")), leido.getJSONObject("lugar"), tinta, letra)
            }
        }
    }

    /** Tras una pausa: si lo último que se dibujó es un «=», lee lo que está a su izquierda y lo resuelve. */
    fun resolverAlIgual(reconocedor: ReconocedorTinta, tinta: String, letra: String) =
        calcular(reconocedor, tinta, letra, automatico = true) { p -> Motor.json("nota_calc_igual", p) }

    /** La operación que se encerró con el lazo. */
    fun resolverSeleccion(reconocedor: ReconocedorTinta, tinta: String, letra: String) {
        val ids = JSONArray().apply { objetosSeleccionados.forEach { put(it) } }.toString()
        calcular(reconocedor, tinta, letra, automatico = false) { p -> Motor.json("nota_calc_seleccion", p, ids) }
    }

    private fun calcular(reconocedor: ReconocedorTinta, tinta: String, letra: String, automatico: Boolean, leer: suspend (Int) -> JSONObject) {
        val p = pagina
        alcance.launch {
            try {
                var antes = 0
                val o = candado.withLock { antes = version; leer(p) }
                if (!o.getBoolean("hay")) return@launch
                val r = if (o.has("texto")) candado.withLock { Motor.json("nota_calc_texto", o.getString("texto")) }
                else {
                    calculo = AvisoCalculo.Leyendo
                    val lecturas = JSONArray()
                    val hojasTinta = o.getJSONArray("hojas")
                    val altoRenglon = o.getJSONObject("lugar").getDouble("alto").toFloat()
                    withContext(Dispatchers.IO) {
                        for (h in 0 until hojasTinta.length()) {
                            val hoja = hojasTinta.getJSONObject(h)
                            val lista = hoja.getJSONArray("trazos")
                            val trazos = (0 until lista.length()).map { trazoPlano(lista.getJSONArray(it)) }
                            val c = reconocedor.candidatos(trazos, hoja.getDouble("ancho").toFloat(), maxOf(hoja.getDouble("alto").toFloat(), altoRenglon))
                            lecturas.put(JSONArray(c))
                        }
                    }
                    candado.withLock { Motor.json("nota_calc_resolver", o.getString("plantilla"), lecturas.toString()) }
                }
                candado.withLock {
                    if (antes != version) { calculo = null; return@withLock }
                    if (!automatico) limpiarSeleccion()
                    terminarCalculo(p, r, o.getJSONObject("lugar"), tinta, letra)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("TypeflowNotas", "Falló un cálculo", e)
                calculo = null
                avisar(mensajeDe(e, "No se pudo leer la operación. La primera vez se necesita internet para descargar el modelo de escritura."))
            }
        }
    }

    /** Escribe el resultado solo si la lectura es segura; si no, pregunta. Se llama con el candado tomado. */
    private suspend fun terminarCalculo(p: Int, r: JSONObject, lugar: JSONObject, tinta: String, letra: String) {
        if (!r.getBoolean("ok") || !r.getBoolean("seguro")) {
            calculo = AvisoCalculo.Revisar(r.getString("leido"), r.optString("error"), p, lugar, tinta, letra)
            return
        }
        val o = Motor.json("nota_calc_insertar", p, r.getString("leido"), lugar.toString(), tinta, letra)
        parchar(p, o)
        puedeDeshacer = true; puedeRehacer = false
        tocada(p)
        cambios = true
        val faltan = o.optJSONArray("faltan").textos()
        if (faltan.isNotEmpty()) avisar("Tu letra no tiene: ${faltan.joinToString(" ")}")
        calculo = AvisoCalculo.Hecho(Procedimiento.deJson(r))
    }

    /** La persona corrigió lo que se leyó. */
    fun corregir(a: AvisoCalculo.Revisar, texto: String) = lanzar(modifica = false) {
        val r = Motor.json("nota_calc_texto", texto)
        terminarCalculo(a.pagina, r, a.lugar, a.tinta, a.letra)
    }

    fun verPasos() = lanzar(modifica = false) {
        val i = objetosSeleccionados.singleOrNull() ?: return@lanzar
        val r = Motor.json("nota_calc_info", pagina, i)
        if (r.optBoolean("ok")) calculo = AvisoCalculo.Pasos(Procedimiento.deJson(r))
    }

    fun escalarSeleccion(k: Float) = cambiarSeleccion("nota_escalar_seleccion", k)
    fun girarSeleccion(grados: Float) = cambiarSeleccion("nota_girar_seleccion", grados)

    private fun cambiarSeleccion(funcion: String, valor: Float) = lanzar {
        if (objetosSeleccionados.isEmpty()) return@lanzar
        val ids = JSONArray().apply { objetosSeleccionados.forEach { put(it) } }
        val o = Motor.json(funcion, pagina, ids.toString(), valor)
        marcoSeleccion = o.optJSONArray("marco")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
        parchar(pagina, o)
        puedeDeshacer = true; puedeRehacer = false
        tocada(pagina)
    }

    fun eliminarSeleccion() = lanzar {
        if (objetosSeleccionados.isEmpty()) return@lanzar
        version++; calculo = null
        val ids = JSONArray().apply { objetosSeleccionados.forEach { put(it) } }
        val o = Motor.json("nota_eliminar_seleccion", pagina, ids.toString())
        limpiarSeleccion()
        parchar(pagina, o)
        puedeDeshacer = true; puedeRehacer = false
        tocada(pagina)
    }

    fun textoReconocido(x: Float, y: Float, texto: String, tinta: String, tipografiaJson: String, tamano: Float) = lanzar {
        limpiarSeleccion()
        val seleccion = JSONObject(tipografiaJson)
        val o = if (seleccion.optString("tipo") == "normal") {
            Motor.json("nota_insertar_normal", pagina, x, y, texto, tamano, tinta, seleccion.optString("fuente", "Roboto"))
        } else {
            Motor.json("nota_configurar_estilo", tipografiaJson, tamano)
            Motor.json("editor_insertar", pagina, x, y, texto, false, tinta)
        }
        parchar(pagina, o)
        puedeDeshacer = true; puedeRehacer = false
        val faltan = o.optJSONArray("faltan").textos()
        if (faltan.isNotEmpty()) avisar("Tu letra no tiene: ${faltan.joinToString(" ")}")
        tocada(pagina)
    }

    fun irA(p: Int) = lanzar(modifica = false) {
        version++; calculo = null
        objetosSeleccionados = emptyList(); marcoSeleccion = null
        mostrar(Motor.json("editor_estado", p))
    }

    fun seleccionar(puntos: FloatArray) = lanzar(modifica = false) {
        val json = JSONArray().apply { puntos.forEach { put(it.toDouble()) } }
        val o = Motor.json("nota_seleccionar", pagina, json.toString())
        objetosSeleccionados = o.optJSONArray("seleccion")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty()
        marcoSeleccion = o.optJSONArray("marco")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
        seleccionEsResultado = objetosSeleccionados.singleOrNull()?.let { Motor.json("nota_calc_info", pagina, it).optBoolean("ok") } == true
        vista?.invalidate()
    }

    fun limpiarSeleccion() {
        objetosSeleccionados = emptyList()
        marcoSeleccion = null
        vista?.invalidate()
    }

    fun moverSeleccion(dx: Float, dy: Float) = lanzar {
        if (objetosSeleccionados.isEmpty()) return@lanzar
        val ids = JSONArray().apply { objetosSeleccionados.forEach { put(it) } }
        val o = Motor.json("nota_mover_seleccion", pagina, ids.toString(), dx, dy)
        marcoSeleccion = o.optJSONArray("marco")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
        parchar(pagina, o)
        tocada(pagina)
    }

    fun hojaNueva() = lanzar {
        limpiarSeleccion()
        val o = Motor.json("nota_pagina_nueva")
        atrasadas += o.getInt("pagina")
        mostrar(o)
        tocada(o.getInt("pagina"))
    }

    fun quitarHoja() = lanzar {
        limpiarSeleccion()
        val o = Motor.json("nota_borrar_pagina", pagina)
        hojas.clear()
        atrasadas += 0 until o.getInt("paginas")
        mostrar(o)
        tocada(pagina)
    }

    fun fondo(f: Fondo) = lanzar {
        limpiarSeleccion()
        val d = JSONObject(f.datos.toString())
        if (f.esFoto) {
            // la nota guarda su propia copia: borrar el fondo después no la deja sin hoja
            val copia = File(n.trabajos.carpeta(nota), "fondo_${System.currentTimeMillis()}.jpg")
            withContext(Dispatchers.IO) { File(d.getString("imagen")).copyTo(copia, overwrite = true) }
            d.put("imagen", copia.absolutePath)
        }
        val o = Motor.json("nota_fondo", d.toString())
        n.trabajos.cambiarFondo(nota.id, f.nombre)
        hojas.clear()
        atrasadas += 0 until paginas
        mostrar(Motor.json("editor_estado", pagina.coerceAtMost(o.getInt("paginas") - 1)))
        tocada(pagina)
    }

    /** Marca cambios en esta sesión; no modifica el documento guardado hasta elegir Guardar. */
    private fun tocada(p: Int) {
        cambios = true
        atrasadas += p
    }

    /** Punto de recuperación opcional. No actualiza la ficha definitiva de Mis trabajos. */
    suspend fun autoguardar() {
        candado.withLock {
            if (cambios) Motor.usar { it.callAttr("editor_guardar_rapido") }
        }
    }

    /** Descarta la sesión y restaura exactamente el estado que tenía el cuaderno al abrirse. */
    suspend fun descartar() {
        pausa?.cancel()
        candado.withLock {
            val r = Motor.json("editor_descartar")
            if (r.has("paginas")) n.trabajos.editado(nota.id, r, contar = false)
            cambios = false
            atrasadas.clear()
            hojas.clear()
            if (esNueva) n.trabajos.eliminar(nota.id)
            else n.trabajos.cambiarFondo(nota.id, nota.fondo)
        }
    }

    suspend fun guardar() {
        pausa?.cancel()
        candado.withLock {
            if (!cambios) return
            val r = Motor.json("editor_guardar")
            n.trabajos.editado(nota.id, r, contar = false)
            cambios = false
            atrasadas.clear()
        }
    }

    /** Borra la nota. Espera a que termine lo que esté en curso, para que nada vuelva a escribir en su carpeta. */
    suspend fun eliminar() {
        pausa?.cancel()
        candado.withLock {
            cambios = false
            runCatching { Motor.usar { it.callAttr("editor_cerrar", numero) } }
            n.trabajos.eliminar(nota.id)
        }
    }

    fun salir() {
        pausa?.cancel()
        val sesion = numero
        n.alcance.launch { runCatching { Motor.usar { it.callAttr("editor_cerrar", sesion) } } }
    }

    private fun lanzar(modifica: Boolean = true, bloque: suspend () -> Unit) {
        if (modifica) cambios = true
        alcance.launch { candado.withLock { seguro(null, bloque) } }
    }

    private suspend fun seguro(alAbrir: String?, bloque: suspend () -> Unit) {
        try { bloque() } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            android.util.Log.e("TypeflowNotas", "Falló un cambio", e)
            if (alAbrir != null) falla = mensajeDe(e, alAbrir) else avisar(mensajeDe(e, "No se pudo hacer ese cambio."))
        }
    }
}

@Composable
internal fun PantallaNota(id: Long) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    var nota by remember(id) { mutableStateOf<Trabajo?>(null) }
    var buscado by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { nota = n.trabajos.uno(id); buscado = true }
    val t = nota
    if (t == null) {
        Column(Modifier.fillMaxSize()) { Barra("Nota", { nav.atras() }); if (buscado) Vacio("Esta nota ya no existe", "Puede que la hayas eliminado.", icono = Iconos.Nota) }
        return
    }
    val alcance = alcanceDePantalla(id)
    val avisar = LocalAvisar.current
    val esNueva = remember(id) { n.ajustes.esNotaNueva(id) }
    val s = remember(id) { SesionNota(n, t, alcance, avisar, esNueva) }
    LaunchedEffect(s) { alcance.launch { s.abrir() } }
    DisposableEffect(s) { onDispose { s.salir() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (n.ajustes.autoGuardadoNota(id)) n.alcance.launch { runCatching { s.autoguardar() } }
    }
    Cuaderno(s)
}

@Composable
private fun Cuaderno(s: SesionNota) {
    val n = LocalNucleo.current
    val nav = LocalNavegador.current
    val avisar = LocalAvisar.current
    val alcance = rememberCoroutineScope()
    val titulo by remember(s) { n.trabajos.observar(s.nota.id) }.collectAsState(s.nota)
    val tintas by n.tintas.collectAsState()
    val perfiles by n.tipografias.todas.collectAsState()
    val reconocedor = remember { ReconocedorTinta() }
    val trazosInteligentes = remember(s) { mutableStateListOf<Trazo>() }
    var ajustesInteligente by remember { mutableStateOf(false) }
    var tipografiaInteligente by remember(s) { mutableStateOf(runCatching { JSONObject(s.nota.config).optJSONObject("tipografia")?.toString() ?: JSONObject().put("tipo", "incluida").put("nombre", "Ian").toString() }.getOrDefault(JSONObject().put("tipo", "incluida").put("nombre", "Ian").toString())) }
    var tamanoInteligente by remember(s) { mutableFloatStateOf(runCatching { JSONObject(s.nota.config).optDouble("tamano", 0.62).toFloat() }.getOrDefault(0.62f)) }
    var util by rememberSaveable { mutableStateOf(Util.Lapiz) }
    var tinta by rememberSaveable { mutableStateOf(s.nota.tinta) }
    var grosor by rememberSaveable { mutableFloatStateOf(1.2f) }
    var soloLapiz by rememberSaveable { mutableStateOf(n.ajustes.soloLapiz) }
    var paleta by rememberSaveable { mutableStateOf(false) }
    var hoja by rememberSaveable { mutableStateOf(false) }
    var exportar by remember { mutableStateOf<Trabajo?>(null) }
    var renombrar by remember { mutableStateOf(false) }
    var eliminar by remember { mutableStateOf(false) }
    var quitar by remember { mutableStateOf(false) }
    var escribirEn by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var confirmarSalida by remember { mutableStateOf(false) }
    var autoguardado by remember(s.nota.id) { mutableStateOf(n.ajustes.autoGuardadoNota(s.nota.id)) }
    DisposableEffect(reconocedor) { onDispose { reconocedor.close() } }
    var panelCalculo by remember { mutableStateOf(false) }
    var calculoAuto by remember { mutableStateOf(n.ajustes.calculoAutomatico) }
    var letraElegida by remember { mutableStateOf(n.ajustes.letraResultado) }
    val letra = letraVigente(letraElegida, perfiles.map { it.ruta })
    var marcaTinta by remember(s) { mutableIntStateOf(0) }
    var trazoTerminado by remember(s) { mutableStateOf(false) }
    // solo después de una pausa, y cualquier trazo nuevo vuelve a empezar la cuenta
    LaunchedEffect(marcaTinta) {
        if (trazoTerminado && calculoAuto) {
            delay(1200)
            trazoTerminado = false
            s.resolverAlIgual(reconocedor, tinta, letra)
        }
    }
    LaunchedEffect(trazosInteligentes.size, util) {
        if (util == Util.Inteligente && trazosInteligentes.isNotEmpty()) {
            delay(1700)
            val lote = trazosInteligentes.toList()
            runCatching { withContext(Dispatchers.IO) { reconocedor.reconocer(lote) } }
                .onSuccess { reconocido ->
                    if (reconocido.isNotBlank() && lote.size == trazosInteligentes.size) {
                        val x = lote.first().x(0); val y = lote.first().y(0)
                        trazosInteligentes.clear()
                        s.vista?.limpiarTrazosInteligentes()
                        s.textoReconocido(x, y, reconocido, tinta, tipografiaInteligente, tamanoInteligente)
                    } else if (reconocido.isBlank()) avisar("No pude reconocerlo todavía. Sigue escribiendo o vuelve a intentarlo.")
                }
                .onFailure { avisar(mensajeDe(it, "No se pudo reconocer la escritura. Comprueba tu conexión para descargar el modelo de español la primera vez.")) }
        }
    }
    fun solicitarSalida() {
        if (s.hayCambios) confirmarSalida = true
        else {
            n.alcance.launch {
                if (s.esNueva) {
                    n.trabajos.eliminar(s.nota.id)
                    n.ajustes.finalizarNotaNueva(s.nota.id)
                }
            }
            nav.atras()
        }
    }
    BackHandler { if (paleta) paleta = false else solicitarSalida() }
    LaunchedEffect(s.nota.id, autoguardado) {
        if (autoguardado) {
            while (true) {
                delay(120_000)
                runCatching { s.autoguardar() }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Barra(titulo?.titulo ?: s.nota.titulo, { solicitarSalida() }, if (s.paginas > 1) "Hoja ${s.pagina + 1} de ${s.paginas}" else null) {
            BotonIcono(Iconos.Deshacer, "Deshacer", { s.historial("editor_deshacer") }, habilitado = s.puedeDeshacer)
            BotonIcono(Iconos.Rehacer, "Rehacer", { s.historial("editor_rehacer") }, habilitado = s.puedeRehacer)
            BotonIcono(Iconos.Calculo, "Calculadora inteligente", { panelCalculo = true })
            Menu(
                listOf(
                    OpcionMenu("Exportar", Iconos.Compartir) { alcance.launch { runCatching { s.guardar() }; exportar = n.trabajos.uno(s.nota.id) } },
                    OpcionMenu("Acomodar en el editor", Iconos.Mover) { alcance.launch { runCatching { s.guardar() }; nav.ir(Pantalla.Editor, s.nota.id.toString(), s.pagina.toString()) } },
                    OpcionMenu("Cambiar la hoja", Iconos.Fondo) { hoja = true },
                    OpcionMenu("Agregar hoja", Iconos.PaginaNueva) { s.hojaNueva() },
                    OpcionMenu(if (s.paginas > 1) "Quitar esta hoja" else "Vaciar esta hoja", Iconos.Goma) { quitar = true },
                    OpcionMenu(if (soloLapiz) "Escribir también con el dedo" else "Escribir solo con lápiz táctil", Iconos.Lapiz) {
                        soloLapiz = !soloLapiz; n.ajustes.soloLapiz = soloLapiz
                        avisar(if (soloLapiz) "Los dedos solo mueven la hoja" else "Ya puedes escribir con el dedo")
                    },
                    OpcionMenu(if (autoguardado) "Desactivar autoguardado" else "Activar autoguardado", Iconos.Ajustes) {
                        autoguardado = !autoguardado
                        n.ajustes.elegirAutoGuardadoNota(s.nota.id, autoguardado)
                        avisar(if (autoguardado) "Autoguardado activado: cada 2 minutos" else "Autoguardado desactivado")
                    },
                    OpcionMenu("Renombrar", Iconos.Renombrar) { renombrar = true },
                    OpcionMenu("Eliminar nota", Iconos.Eliminar, peligro = true) { eliminar = true }
                )
            )
        }
        if (s.falla != null) { Vacio("No se pudo abrir", s.falla.orEmpty(), icono = Iconos.Aviso); return@Column }
        Box(Modifier.weight(1f).fillMaxWidth().background(Tf.c.hundido)) {
            val t = tintas.firstOrNull { it.id == tinta } ?: n.tinta(tinta)
            val im = s.imagen
            val enCamino = s.enCamino.toList()
            AndroidView(
                factory = { ctx -> LienzoTinta(ctx).also { it.contentDescription = "Hoja para escribir"; it.movible = true; s.vista = it } },
                modifier = Modifier.fillMaxSize().testTag("nota"),
                update = { v ->
                    v.ponerHoja(im)
                    v.modo = when (util) {
                        Util.Lapiz -> LienzoTinta.Modo.Escribir
                        Util.Goma -> LienzoTinta.Modo.Borrar
                        Util.Mano -> LienzoTinta.Modo.Mover
                        Util.Texto -> LienzoTinta.Modo.Tocar
                        Util.Seleccionar -> LienzoTinta.Modo.Seleccionar
                        Util.Inteligente -> LienzoTinta.Modo.Inteligente
                    }
                    v.marcoSeleccion = s.marcoSeleccion
                    v.alSeleccionar = { puntos -> s.seleccionar(puntos) }
                    v.alMoverSeleccion = { dx, dy -> s.moverSeleccion(dx, dy) }
                    v.tinta = t.color
                    v.grafito = t.esGrafito
                    v.radio = RADIOS.getOrElse(tinta) { 2.4f } * grosor
                    v.radioGoma = 30f
                    v.soloLapiz = soloLapiz
                    v.trazos = enCamino
                    v.alEmpezar = { trazoTerminado = false; marcaTinta++ }
                    v.alTerminar = { x -> s.trazo(x, tinta, grosor); trazoTerminado = true; marcaTinta++ }
                    v.alTrazoInteligente = { x -> trazosInteligentes += x }
                    v.alBorrar = { p -> s.borrar(p, 30f) }
                    v.alTocar = { x, y -> escribirEn = x to y }
                    v.alUsarLapiz = {
                        if (!soloLapiz) { soloLapiz = true; n.ajustes.soloLapiz = true; avisar("Detecté tu lápiz: ahora solo él escribe y los dedos mueven la hoja") }
                    }
                }
            )
            if (im == null) Cargando(Modifier.align(Alignment.Center), "Abriendo la nota")
        }
        DisposableEffect(s) { onDispose { s.vista = null } }
        Raya()
        Column(Modifier.fillMaxWidth().background(Tf.c.superficie).navigationBarsPadding()) {
            TarjetaCalculo(s.calculo, s)
            AnimatedVisibility(s.objetosSeleccionados.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (s.objetosSeleccionados.size == 1) "1 objeto seleccionado" else "${s.objetosSeleccionados.size} objetos seleccionados",
                            style = Tf.t.nota, color = Tf.c.texto, modifier = Modifier.weight(1f)
                        )
                        BotonIcono(Iconos.Cerrar, "Quitar selección", { s.limpiarSeleccion() })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        if (s.seleccionEsResultado) BotonTexto("Ver pasos", { s.verPasos() })
                        else BotonTexto("Resolver", { s.resolverSeleccion(reconocedor, tinta, letra) })
                        BotonTexto("Más chico", { s.escalarSeleccion(1f / 1.2f) })
                        BotonTexto("Más grande", { s.escalarSeleccion(1.2f) })
                        BotonIcono(Iconos.Reiniciar, "Girar a la izquierda", { s.girarSeleccion(-15f) })
                        BotonIcono(Iconos.Girar, "Girar a la derecha", { s.girarSeleccion(15f) })
                        BotonIcono(Iconos.Eliminar, "Borrar la selección", { s.eliminarSeleccion() })
                    }
                }
            }
            AnimatedVisibility(paleta) {
                Column(Modifier.padding(top = 14.dp)) {
                    SelectorTinta(tinta, { tinta = it; util = Util.Lapiz })
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Grosor", style = Tf.t.nota, color = Tf.c.suave)
                        listOf(0.8f to "fino", 1.2f to "medio", 1.8f to "grueso", 2.8f to "muy grueso").forEach { (g, nombre) ->
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (g == grosor) Tf.c.azulTinte else Color.Transparent).border(1.dp, if (g == grosor) Tf.c.azul else Tf.c.linea, RoundedCornerShape(10.dp))
                                    .clickable { grosor = g }.semantics { contentDescription = "Trazo $nombre" }, contentAlignment = Alignment.Center
                            ) { Box(Modifier.size((3 + g * 5).dp).clip(CircleShape).background(Color(n.tinta(tinta).color))) }
                        }
                    }
                }
            }
            // ocho botones que caben también en un teléfono angosto
            Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                val m = Modifier.weight(1f)
                BotonIcono(Iconos.Lapiz, "Escribir", { util = Util.Lapiz }, m, activo = util == Util.Lapiz)
                BotonIcono(Iconos.Goma, "Borrar trazos", { util = Util.Goma }, m, activo = util == Util.Goma)
                BotonIcono(Iconos.Teclado, "Teclado: escribir con mi letra", { util = Util.Texto; avisar("Toca la hoja para escribir con el teclado y convertirlo a tu letra") }, m, activo = util == Util.Texto)
                BotonIcono(Iconos.LapizMagico, "Lápiz inteligente: convertir escritura a texto", { util = Util.Inteligente; ajustesInteligente = true }, m, activo = util == Util.Inteligente)
                BotonIcono(Iconos.Mano, "Mover la hoja", { util = Util.Mano }, m, activo = util == Util.Mano)
                BotonIcono(Iconos.Mover, "Seleccionar y mover objetos", { util = Util.Seleccionar }, m, activo = util == Util.Seleccionar)
                Box(
                    m.height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (paleta) Tf.c.azulTinte else Color.Transparent).clickable { paleta = !paleta }.semantics { contentDescription = "Lápiz, tinta y grosor" },
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size(27.dp).border(1.5.dp, Tf.c.linea, CircleShape).padding(3.5.dp).clip(CircleShape).background(Color(n.tinta(tinta).color))) }
                BotonIcono(Iconos.Atras, "Hoja anterior", { s.irA(s.pagina - 1) }, m, habilitado = s.pagina > 0)
                BotonIcono(if (s.pagina < s.paginas - 1) Iconos.Adelante else Iconos.PaginaNueva, if (s.pagina < s.paginas - 1) "Hoja siguiente" else "Agregar hoja", { if (s.pagina < s.paginas - 1) s.irA(s.pagina + 1) else s.hojaNueva() }, m)
            }
        }
    }
    if (ajustesInteligente) AlertDialog(
        onDismissRequest = { ajustesInteligente = false },
        containerColor = Tf.c.superficie,
        title = { Text("Configurar lápiz inteligente", style = Tf.t.titulo, color = Tf.c.texto) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Elige cómo aparecerá el texto reconocido.", style = Tf.t.nota, color = Tf.c.suave)
                TextButton(onClick = { tipografiaInteligente = JSONObject().put("tipo", "normal").put("fuente", "Roboto").toString() }) { Text("Texto de computadora: Roboto") }
                TextButton(onClick = { tipografiaInteligente = JSONObject().put("tipo", "incluida").put("nombre", "Ian").toString() }) { Text("Letra incluida: Ian") }
                TextButton(onClick = { tipografiaInteligente = JSONObject().put("tipo", "incluida").put("nombre", "Jorge").toString() }) { Text("Letra incluida: Jorge") }
                perfiles.forEach { perfil ->
                    TextButton(onClick = { tipografiaInteligente = JSONObject().put("tipo", "propia").put("ruta", perfil.ruta).toString() }) {
                        Text("Mi tipografía: ${perfil.nombre}")
                    }
                }
                Text("Tamaño de salida: ${(tamanoInteligente * 100).toInt()}%", style = Tf.t.nota, color = Tf.c.texto)
                Slider(value = tamanoInteligente, onValueChange = { tamanoInteligente = it }, valueRange = 0.25f..1.4f)
                Text("Escribe una palabra o frase en la hoja. Al hacer una pausa, TypeFlow la reconocerá y la sustituirá por texto.", style = Tf.t.nota, color = Tf.c.suave)
            }
        },
        confirmButton = { TextButton(onClick = { ajustesInteligente = false }) { Text("Listo") } },
        dismissButton = { TextButton(onClick = { ajustesInteligente = false; util = Util.Lapiz }) { Text("Cancelar") } }
    )
    escribirEn?.let { (x, y) ->
        DialogoTecladoNota(s.nota.config, tinta, { texto ->
            escribirEn = null
            if (calculoAuto && texto.trimEnd().endsWith("=")) s.textoYResolver(x, y, texto, tinta, letra)
            else s.texto(x, y, texto, false, tinta)
        }, { escribirEn = null })
    }
    if (panelCalculo) PanelCalculadora(
        automatico = calculoAuto,
        onAutomatico = { calculoAuto = it; n.ajustes.calculoAutomatico = it },
        letra = letra,
        propias = perfiles.map { it.nombre to it.ruta },
        onLetra = { letraElegida = it; n.ajustes.letraResultado = it },
        onLazo = { panelCalculo = false; util = Util.Seleccionar; avisar("Rodea la operación y toca Resolver") },
        onCerrar = { panelCalculo = false }
    )
    DialogosCalculo(s.calculo, s)
    if (hoja) Panel("Cambiar la hoja", { hoja = false }) {
        val fondos by n.fondos.todos.collectAsState()
        SelectorHoja(fondos.firstOrNull { it.nombre == titulo?.fondo }?.id.orEmpty(), { id -> hoja = false; n.fondos.buscar(id)?.let { s.fondo(it) } }, borde = 0)
    }
    exportar?.let { t -> PanelExportar(t, s.pagina) { exportar = null } }
    if (renombrar) DialogoTexto("Renombrar nota", titulo?.titulo ?: "", "Título", "Renombrar", { v -> renombrar = false; alcance.launch { n.trabajos.renombrar(s.nota.id, v) } }, { renombrar = false })
    if (quitar) DialogoConfirmar(if (s.paginas > 1) "¿Quitar esta hoja?" else "¿Vaciar esta hoja?", if (s.paginas > 1) "Se borra todo lo que tiene y no se puede deshacer." else "Se borra todo lo escrito. Puedes deshacerlo.", if (s.paginas > 1) "Quitar" else "Vaciar", { quitar = false; s.quitarHoja() }, { quitar = false })
    if (eliminar) DialogoConfirmar("¿Eliminar esta nota?", "Se borran sus ${s.paginas} hojas. Lo que hayas exportado se conserva.", "Eliminar", { eliminar = false; nav.atras(); n.alcance.launch { s.eliminar(); n.ajustes.finalizarNotaNueva(s.nota.id) } }, { eliminar = false })
    if (confirmarSalida) AlertDialog(
        onDismissRequest = { },
        title = { Text("¿Guardar los cambios?") },
        text = { Text("Has modificado este cuaderno. Puedes guardar los cambios o descartarlos.") },
        confirmButton = {
            TextButton(onClick = {
                confirmarSalida = false
                alcance.launch {
                    runCatching { s.guardar() }.onSuccess { n.ajustes.finalizarNotaNueva(s.nota.id); nav.atras() }.onFailure { avisar(mensajeDe(it, "No se pudo guardar el cuaderno.")) }
                }
            }) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = {
                confirmarSalida = false
                alcance.launch {
                    runCatching { s.descartar() }.onSuccess { n.ajustes.finalizarNotaNueva(s.nota.id); nav.atras() }.onFailure { avisar(mensajeDe(it, "No se pudieron descartar los cambios.")) }
                }
            }) { Text("Descartar") }
        }
    )
}


/** Teclado integrado en Free Notes: muestra la conversión a la tipografía del cuaderno mientras se escribe. */
@Composable
private fun DialogoTecladoNota(config: String, tinta: String, onAceptar: (String) -> Unit, onCerrar: () -> Unit) {
    var valor by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    val tipografia = remember(config) {
        runCatching { JSONObject(config).optJSONObject("tipografia")?.toString() ?: "{}" }.getOrDefault("{}")
    }
    val vistaPrevia by produceState<Bitmap?>(null, valor.text, tipografia, tinta) {
        if (valor.text.isBlank()) value = null
        else {
            delay(180)
            value = runCatching { Motor.imagen("muestra_tipografia", tipografia, valor.text, tinta, 1100) }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = Tf.c.superficie,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Teclado con mi letra", style = Tf.t.titulo, color = Tf.c.texto) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Campo(
                    valor, { valor = it }, "Escribe aquí",
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Tf.c.hundido)
                        .padding(12.dp).heightIn(max = 150.dp).testTag("teclado-nota")
                )
                Text("Vista previa en tu letra", style = Tf.t.nota, color = Tf.c.suave)
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 76.dp, max = 170.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color.White).padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (vistaPrevia != null) {
                        Image(vistaPrevia!!.asImageBitmap(), "Texto convertido a escritura manuscrita", Modifier.fillMaxWidth())
                    } else {
                        Text("Lo que escribas aparecerá aquí con tu tipografía.", style = Tf.t.nota, color = Color.DarkGray)
                    }
                }
            }
        },
        confirmButton = {
            BotonTexto("Poner en la hoja", { onAceptar(valor.text) }, habilitado = valor.text.isNotBlank(), modifier = Modifier.testTag("teclado-aceptar"))
        },
        dismissButton = { BotonTexto("Cancelar", onCerrar) }
    )
}

/** Medio ancho de cada punta en píxeles de la hoja; el mismo que usa el motor al pintar. */
private val RADIOS = mapOf(
    "grafito:HB" to 2.7f, "grafito:B" to 2.9f, "grafito:2B" to 3.25f, "grafito:4B" to 4f, "grafito:mecanico" to 2.2f,
    "tinta:negro" to 2.4f, "tinta:azul" to 2.4f, "tinta:rojo" to 2.4f
)
