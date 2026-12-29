package com.typeflow.app.audio

import com.typeflow.app.datos.Ajustes
import com.typeflow.app.datos.Audio
import com.typeflow.app.datos.AudiosDao
import com.typeflow.app.datos.TrabajosDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/** Las grabaciones: un registro por cada una y un solo archivo de sonido, que nunca se modifica. */
internal class Audios(raiz: File, private val dao: AudiosDao, private val trabajos: TrabajosDao, private val ajustes: Ajustes) {
    val carpeta = File(raiz, "audios")
    /** Las que no están en la papelera, de la más nueva a la más vieja. */
    val todos: Flow<List<Audio>> = dao.todos()

    fun observar(id: Long) = dao.observar(id)
    suspend fun uno(id: Long) = dao.uno(id)
    fun archivo(a: Audio) = File(carpeta, a.archivo)
    fun onda(archivo: String) = File(carpeta, archivo.substringBeforeLast('.') + ".onda")
    fun libre(): Long = (carpeta.takeIf { it.isDirectory } ?: carpeta.parentFile!!).usableSpace

    suspend fun agregar(a: Audio): Audio { if (a.trabajoId != 0L) trabajos.aparecer(a.trabajoId); return a.copy(id = dao.agregar(a)) }
    /** Cuántas acompañan a una nota o documento. */
    suspend fun cuantas(trabajoId: Long) = dao.cuantos(trabajoId)
    private suspend fun cambiar(id: Long, f: (Audio) -> Audio) { dao.uno(id)?.let { dao.actualizar(f(it).copy(modificado = System.currentTimeMillis())) } }

    suspend fun renombrar(id: Long, nombre: String) = cambiar(id) { it.copy(nombre = nombre.trim().ifEmpty { it.nombre }) }
    suspend fun favorito(id: Long, si: Boolean) = cambiar(id) { it.copy(favorito = si) }
    /** A qué nota, libreta o documento acompaña; con [hoja], a una de sus hojas. Cero la deja suelta. */
    suspend fun asociar(id: Long, trabajoId: Long, hoja: String = "") { if (trabajoId != 0L) trabajos.aparecer(trabajoId); cambiar(id) { it.copy(trabajoId = trabajoId, hoja = hoja) } }

    /** Guarda lo que se dijo. El sonido no se toca. */
    suspend fun transcripcion(id: Long, t: TextoConTiempos, estado: String? = null, idioma: String? = null) =
        cambiar(id) { it.copy(transcripcion = t.aJson(), texto = t.texto, estado = estado ?: it.estado, idioma = idioma ?: it.idioma) }
    suspend fun estado(id: Long, e: String) = cambiar(id) { it.copy(estado = e) }
    suspend fun quitarTranscripcion(id: Long) = cambiar(id) { it.copy(transcripcion = "", texto = "", estado = "") }

    /** Al abrir la app no hay nada transcribiéndose: lo que quedó a la mitad se puede continuar. */
    suspend fun ordenar() { dao.lista().filter { it.estado == Transcrita.HACIENDO }.forEach { dao.actualizar(it.copy(estado = if (it.transcripcion.isEmpty()) "" else Transcrita.A_MEDIAS)) } }

    /** Quita archivos que ya no tienen registro. */
    suspend fun limpiar() = withContext(Dispatchers.IO) {
        val vivos = dao.lista().map { it.archivo.substringBeforeLast('.') }.toSet()
        val limite = System.currentTimeMillis() - 6 * 3600_000L
        carpeta.listFiles { f -> f.isFile && f.nameWithoutExtension.substringBefore('.') !in vivos && f.lastModified() < limite }?.forEach { it.delete() }
        Unit
    }

    /** Idioma con el que se transcribió la última vez: casi siempre es el de todas las clases. */
    var idioma: String
        get() = ajustes.dato("idioma_voz", "es")
        set(v) = ajustes.guardarDato("idioma_voz", v)

    /** «Grabación», «Grabación 2»... el primero que esté libre. */
    suspend fun nombreNuevo(base: String = "Grabación"): String { val usados = dao.lista().filter { it.borrado == 0L }.map { it.nombre }.toSet(); return if (base !in usados) base else generateSequence(2) { it + 1 }.map { "$base $it" }.first { it !in usados } }
}

/** En qué va la transcripción de una grabación. */
internal object Transcrita {
    const val NO = ""
    const val HACIENDO = "haciendo"
    const val A_MEDIAS = "a_medias"
    const val LISTA = "lista"
    /** Se terminó, pero hubo partes que casi no se entendieron. */
    const val DUDOSA = "dudosa"
    /** Se escuchó completa y nadie hablaba, o no se entendió nada. */
    const val NADA = "nada"
}

/** 75_000 → «1:15»; con horas, «1:02:05». */
internal fun reloj(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
