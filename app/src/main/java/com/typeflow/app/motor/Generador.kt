package com.typeflow.app.motor

import com.typeflow.app.datos.Estilo
import com.typeflow.app.datos.Tipografias
import com.typeflow.app.datos.Trabajos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Escribe documentos en segundo plano. Vive fuera de las pantallas: girar el teléfono o cambiar de app
 * mientras se genera una tarea larga no la interrumpe.
 */
internal class Generador(private val alcance: CoroutineScope, private val trabajos: Trabajos, private val tipografias: Tipografias) {
    internal sealed interface Estado {
        data object Libre : Estado
        /** [total] es 0 mientras se acomoda el texto y todavía no se sabe cuántas páginas serán. */
        data class Escribiendo(val pagina: Int, val total: Int) : Estado
        data class Listo(val id: Long) : Estado
        data class Error(val mensaje: String) : Estado
    }

    private val _estado = MutableStateFlow<Estado>(Estado.Libre)
    val estado: StateFlow<Estado> = _estado
    private var tarea: Job? = null

    /** Avisos del último documento, para enseñarlos una vez junto a él. */
    private val avisos = HashMap<Long, String>()
    fun aviso(id: Long): String? = avisos[id]
    fun olvidarAviso(id: Long) { avisos.remove(id) }

    /** [lugar]: carpeta de la biblioteca donde queda. [regenera]: el documento cuyo lugar toma, si no es uno nuevo. */
    fun iniciar(tipo: String, texto: String, estilo: Estilo, lugar: Long = 0, regenera: Long? = null) {
        if (tarea?.isActive == true) return
        _estado.value = Estado.Escribiendo(0, 0)
        tarea = alcance.launch {
            _estado.value = try {
                val avance = AvancePorPaginas { p, n -> _estado.value = Estado.Escribiendo(p, n) }
                val (t, a) = if (regenera != null) trabajos.regenerar(regenera, texto, estilo, avance) else trabajos.generar(tipo, texto, estilo, avance, lugar)
                val perfil = tipografias.buscar(estilo.tipografia.id)
                a.resumen(perfil?.let { tipografias.nombreDe(tipografias.referencia(it)) } ?: "Modelo de molde", perfil?.esCursiva == true)?.let { avisos[t.id] = it }
                Estado.Listo(t.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("TypeflowGenerador", "No se pudo generar", e)
                Estado.Error(if (e is OutOfMemoryError) "Se acabó la memoria del teléfono. Prueba con menos texto." else mensajeDe(e, "No se pudo escribir el documento. Inténtalo otra vez."))
            }
        }
    }

    /** La pantalla ya mostró el resultado o el error. */
    fun atendido() { if (_estado.value !is Estado.Escribiendo) _estado.value = Estado.Libre }
}

/** Con nombre propio porque Python la llama por reflexión: una clase anónima podría no verse. */
class AvancePorPaginas(private val f: (Int, Int) -> Unit) : Avance {
    override fun alAvanzar(pagina: Int, total: Int) = f(pagina, total)
}
