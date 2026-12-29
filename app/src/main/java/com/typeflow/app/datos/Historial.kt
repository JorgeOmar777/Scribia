package com.typeflow.app.datos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Deshacer y rehacer para lo que se cambia paso a paso: textos, transcripciones, ajustes. Guarda estados
 * completos, que aquí son pequeños. Los cambios seguidos del mismo [grupo] (teclear una palabra, arrastrar un
 * deslizador) cuentan como uno solo.
 */
internal class Historial<T>(inicial: T, private val tope: Int = 200, private val reloj: () -> Long = System::currentTimeMillis) {
    private val atras = ArrayDeque<T>()
    private val adelante = ArrayDeque<T>()
    private var grupo: Any? = null
    private var ultimo = 0L

    var actual: T by mutableStateOf(inicial)
        private set
    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set

    /** Anota un estado nuevo. Con [g] nulo siempre es un paso aparte. */
    fun cambiar(nuevo: T, g: Any? = null) {
        if (nuevo == actual) return
        val ahora = reloj()
        val sigue = g != null && g == grupo && ahora - ultimo < JUNTOS && atras.isNotEmpty()
        if (!sigue) {
            atras.addLast(actual)
            if (atras.size > tope) atras.removeFirst()
        }
        grupo = g
        ultimo = ahora
        adelante.clear()
        actual = nuevo
        marcar()
    }

    /** Cambia el estado sin que cuente como paso: por ejemplo, mover el cursor. */
    fun ajustar(nuevo: T) { actual = nuevo }

    fun deshacer(): T {
        if (atras.isNotEmpty()) { adelante.addLast(actual); actual = atras.removeLast() }
        grupo = null
        marcar()
        return actual
    }

    fun rehacer(): T {
        if (adelante.isNotEmpty()) { atras.addLast(actual); actual = adelante.removeLast() }
        grupo = null
        marcar()
        return actual
    }

    private fun marcar() { puedeDeshacer = atras.isNotEmpty(); puedeRehacer = adelante.isNotEmpty() }

    companion object {
        const val JUNTOS = 1200L

        /** A qué grupo pertenece un cambio de texto: teclear seguido, borrar seguido, o un cambio suelto. */
        fun grupoDe(antes: String, ahora: String): String? {
            val i = antes.commonPrefixWith(ahora).length
            val fin = antes.substring(i).commonSuffixWith(ahora.substring(i)).length
            val quita = antes.length - i - fin
            val pone = ahora.length - i - fin
            return when {
                // cada palabra es un paso: el espacio y el salto de línea cierran el grupo
                quita == 0 && pone in 1..2 -> if (ahora.substring(i, i + pone).any { it.isWhitespace() }) null else "teclear"
                pone == 0 && quita == 1 -> "borrar"
                else -> null
            }
        }
    }
}

/**
 * El borrador de un campo: lo que se escribió y todavía no se convirtió en documento.
 *
 * Mientras la persona no toca el campo, lo que quedó de la vez pasada sigue guardado y se le ofrece. En cuanto
 * escribe, el borrador es exactamente lo que se ve, también cuando se vacía: así lo borrado no reaparece.
 */
internal class Borrador(private val leer: () -> String, private val guardar: (String) -> Unit) {
    /** Lo que había al abrir, para ofrecerlo. */
    val pendiente: String = leer()
    private var tocado = false
    private var cerrado = false

    fun cambio(texto: String) {
        if (cerrado) return
        if (!tocado && texto.isEmpty()) return
        tocado = true
        if (texto != leer()) guardar(texto)
    }

    /** La persona sigue con lo pendiente: desde aquí, vaciar el campo también vacía el borrador. */
    fun recuperar(): String { tocado = true; return pendiente }

    /** La persona no quiere lo pendiente. */
    fun descartar() { tocado = true; guardar("") }

    /** Ya es un documento: no queda nada a medias. */
    fun terminar() { cerrado = true; guardar("") }
}
