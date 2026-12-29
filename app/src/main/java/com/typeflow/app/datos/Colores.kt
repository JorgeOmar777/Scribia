package com.typeflow.app.datos

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Colores guardados por la persona. Lo escrito con uno lleva el color dentro («tinta:#1D8F6E»), así que
 * renombrarlo o borrarlo de aquí nunca cambia un documento.
 */
internal class Colores(private val dao: ColoresDao, alcance: CoroutineScope) {
    /** Favoritos primero y, dentro de cada grupo, los más nuevos. */
    val todos: StateFlow<List<ColorPropio>> = dao.todos().stateIn(alcance, SharingStarted.Eagerly, emptyList())

    suspend fun guardar(color: String, nombre: String): ColorPropio {
        todos.value.firstOrNull { it.color == color }?.let { ya -> return if (nombre.isBlank() || nombre == ya.nombre) ya else ya.copy(nombre = nombre.trim()).also { dao.actualizar(it) } }
        val c = ColorPropio(nombre = Biblioteca.nombreLibre(nombre.trim().ifEmpty { nombrar(color) }, dao.lista().map { it.nombre }), color = color, creado = System.currentTimeMillis())
        return c.copy(id = dao.agregar(c))
    }

    suspend fun renombrar(c: ColorPropio, nombre: String) = dao.actualizar(c.copy(nombre = nombre.trim().ifEmpty { c.nombre }))
    suspend fun favorito(c: ColorPropio, si: Boolean) = dao.actualizar(c.copy(favorito = si))
    suspend fun eliminar(c: ColorPropio) = dao.eliminar(c.id)

    companion object {
        /** Un nombre de color en palabras para «1D8F6E»: «Verde azulado». */
        fun nombrar(hex: String): String {
            val rgb = hex.toIntOrNull(16) ?: return "Color"
            val r = (rgb shr 16 and 255) / 255f; val g = (rgb shr 8 and 255) / 255f; val b = (rgb and 255) / 255f
            val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
            val luz = (max + min) / 2
            if (d < 0.09f) return when { luz < 0.16f -> "Negro suave"; luz < 0.42f -> "Gris oscuro"; luz < 0.72f -> "Gris"; else -> "Gris claro" }
            val tono = (60 * when (max) { r -> ((g - b) / d + 6) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 })
            val base = when {
                tono < 14 -> "Rojo"; tono < 40 -> if (luz < 0.4f) "Café" else "Naranja"; tono < 66 -> if (luz < 0.36f) "Olivo" else "Amarillo"; tono < 95 -> "Verde limón"; tono < 150 -> "Verde"
                tono < 185 -> "Verde azulado"; tono < 210 -> "Celeste"; tono < 250 -> "Azul"; tono < 285 -> "Morado"; tono < 325 -> "Magenta"; tono < 346 -> "Rosa"; else -> "Rojo"
            }
            return base + when { luz < 0.26f -> " oscuro"; luz > 0.72f -> " claro"; else -> "" }
        }

        /** «#1d8f6e», «1D8F6E» o «1d8» -> «1D8F6E»; null si no es un color. */
        fun normalizar(s: String): String? {
            val t = s.trim().removePrefix("#").uppercase()
            val l = if (t.length == 3) t.map { "$it$it" }.joinToString("") else t
            return l.takeIf { it.length == 6 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
        }
    }
}
