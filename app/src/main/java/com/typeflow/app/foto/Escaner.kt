package com.typeflow.app.foto

import android.graphics.Bitmap
import android.util.Log
import com.typeflow.app.GeminiOcr
import com.typeflow.app.datos.Escaneos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Lee una foto con Gemini, a través del Worker de Cloudflare, y guarda el resultado en el historial en
 * cuanto llega. Corre fuera de la pantalla: aunque se cierre a media lectura, la transcripción no se
 * pierde. Es el único lugar de la app que usa internet, y la foto no se guarda.
 */
internal class Escaner(private val alcance: CoroutineScope, private val escaneos: Escaneos) {
    internal sealed interface Estado {
        data object Libre : Estado
        data class Leyendo(val mensaje: String) : Estado
        data class Listo(val id: Long) : Estado
        data class Error(val mensaje: String) : Estado
    }

    private val _estado = MutableStateFlow<Estado>(Estado.Libre)
    val estado: StateFlow<Estado> = _estado
    private var tarea: Job? = null

    /** Quién transcribe. Las pruebas lo cambian para no gastar lecturas reales. */
    var transcribir: suspend (Bitmap, Boolean, (String) -> Unit) -> String = GeminiOcr::recognize

    fun leer(foto: Bitmap, calculo: Boolean) {
        if (tarea?.isActive == true) return
        _estado.value = Estado.Leyendo("Preparando la fotografía…")
        tarea = alcance.launch {
            _estado.value = try {
                val texto = transcribirConPaciencia(foto, calculo)
                if (texto.isBlank()) Estado.Error(
                    if (calculo) "No encontré símbolos claros en esa zona. Amplía el recuadro para incluir todo el cálculo o vuelve a tomar la foto con más luz."
                    else "No encontré texto claro en esa zona. Amplía el recuadro para incluir los renglones completos o vuelve a tomar la foto."
                ) else Estado.Listo(escaneos.registrar(texto, calculo))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e("TypeflowEscaner", "Falló la lectura de la foto", e)
                Estado.Error(describirFalla(e, "No se pudo leer la foto. Inténtalo otra vez."))
            }
        }
    }

    /** Gemini a ratos rechaza por saturación o no contesta, y suele pasar en segundos: se insiste dos veces antes de rendirse. */
    private suspend fun transcribirConPaciencia(foto: Bitmap, calculo: Boolean): String {
        for (espera in longArrayOf(3_000, 9_000)) {
            try {
                return unaLectura(foto, calculo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!convieneInsistir(e)) throw e
            }
            _estado.value = Estado.Leyendo("Gemini está saturado. Reintentando…")
            delay(espera)
        }
        return unaLectura(foto, calculo)
    }

    private suspend fun unaLectura(foto: Bitmap, calculo: Boolean): String = coroutineScope {
        val aviso = launch { delay(20_000); _estado.value = Estado.Leyendo("Gemini está tardando más de lo normal…") }
        try {
            transcribir(foto, calculo) { m -> _estado.value = Estado.Leyendo(m) }
        } finally {
            aviso.cancel()
        }
    }

    fun cancelar() { tarea?.cancel(); _estado.value = Estado.Libre }
    fun atendido() { if (_estado.value !is Estado.Leyendo) _estado.value = Estado.Libre }
}
