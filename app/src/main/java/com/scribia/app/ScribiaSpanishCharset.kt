package com.scribia.app

/**
 * Alfabeto que el reconocedor puede devolver al escanear.
 *
 * El modelo PP-OCR trae ~18 700 símbolos (chino, japonés, árabe, emoji…). Con letra a mano fea,
 * un garabato se parece más a un ideograma que a una "a", y la red lo elige. Aquí se deja solo
 * español: letras con acentos, ñ, ü, cifras y la puntuación y los signos matemáticos habituales.
 */
internal object ScribiaSpanishCharset {
    private const val LETTERS =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZáéíóúüñÁÉÍÓÚÜÑ"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = " .,;:!?¿¡()[]{}-–—\"'“”‘’«»/%+=*<>°ºª&#\$•·…×÷−√π∞≤≥≠±^"

    private val allowed: Set<String> =
        (LETTERS + DIGITS + SYMBOLS).map { it.toString() }.toSet()

    fun isAllowed(character: String): Boolean = character in allowed

    /**
     * Índices de clase CTC permitidos (0 = espacio en blanco de CTC; los caracteres empiezan en 1).
     * Devuelve null si el alfabeto descargado no parece el esperado: entonces no se restringe nada.
     */
    fun allowedClassIndices(characters: List<String>, minimumExpected: Int = 60): IntArray? {
        val indices = ArrayList<Int>(160)
        indices.add(0)
        characters.forEachIndexed { index, character ->
            if (character in allowed) indices.add(index + 1)
        }
        return if (indices.size - 1 >= minimumExpected) indices.toIntArray() else null
    }
}
