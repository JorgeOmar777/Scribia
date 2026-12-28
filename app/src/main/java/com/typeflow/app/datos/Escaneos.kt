package com.typeflow.app.datos

import kotlinx.coroutines.flow.Flow

/** Historial de transcripciones. Se escribe en cuanto Gemini responde, antes de que se revise nada. */
internal class Escaneos(private val dao: EscaneosDao) {
    val todos: Flow<List<Escaneo>> = dao.todos()

    suspend fun uno(id: Long) = dao.uno(id)

    suspend fun registrar(texto: String, calculo: Boolean, ahora: Long = System.currentTimeMillis()): Long =
        dao.agregar(
            Escaneo(
                titulo = tituloDe(texto, if (calculo) "Cálculo escaneado" else "Texto escaneado"),
                tipo = if (calculo) Tipo.CALCULO else Tipo.TEXTO, original = texto, corregido = null, creado = ahora, modificado = ahora
            )
        )

    suspend fun corregir(id: Long, texto: String) {
        val e = dao.uno(id) ?: return
        if (texto == e.texto) return
        dao.actualizar(e.copy(corregido = texto.takeIf { it != e.original }, modificado = System.currentTimeMillis()))
    }

    suspend fun renombrar(id: Long, titulo: String) {
        val e = dao.uno(id) ?: return
        dao.actualizar(e.copy(titulo = titulo.trim().ifEmpty { e.titulo }))
    }

    suspend fun eliminar(id: Long) = dao.eliminar(id)
    suspend fun vaciar() = dao.vaciar()
}

/** Primeras palabras del contenido, para que el historial se reconozca de un vistazo. */
internal fun tituloDe(texto: String, siNoHay: String, largo: Int = 42): String {
    val linea = texto.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return siNoHay
    val limpio = linea.replace(Regex("\\s+"), " ")
    if (limpio.length <= largo) return limpio
    val corte = limpio.lastIndexOf(' ', largo).takeIf { it > largo / 2 } ?: largo
    return limpio.substring(0, corte).trimEnd(',', '.', ';', ':') + "…"
}
