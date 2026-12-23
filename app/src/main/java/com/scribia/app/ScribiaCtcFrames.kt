package com.scribia.app

/**
 * Salida CTC de un recorte de texto, limitada a las clases permitidas (español).
 *
 * [chars] trae un elemento por clase: la clase 0 es el "blanco" de CTC (cadena vacía) y las demás
 * son los caracteres que el reconocedor puede devolver. [probabilities] guarda, fotograma por
 * fotograma, la probabilidad de cada clase (frames × chars.size, en ese orden).
 *
 * Con esto se puede volver a decidir qué dice el recorte usando el diccionario, en lugar de
 * quedarse solo con la letra más probable de cada fotograma.
 */
class CtcFrames(
    val chars: Array<String>,
    val probabilities: FloatArray,
    val frames: Int
) {
    init {
        require(chars.isNotEmpty()) { "Faltan las clases del reconocedor." }
        require(frames >= 0 && probabilities.size == frames * chars.size) {
            "Las probabilidades no coinciden con el número de fotogramas."
        }
    }

    val classes: Int get() = chars.size

    fun probability(frame: Int, classIndex: Int): Float = probabilities[frame * chars.size + classIndex]

    companion object {
        /**
         * Copia, de la salida completa del modelo, solo las columnas de [allowedClasses].
         * @param output salida del modelo (lote × fotogramas × clases)
         * @param offset posición del primer valor del recorte dentro de [output]
         */
        fun fromModelOutput(
            output: FloatArray,
            offset: Int,
            frames: Int,
            modelClasses: Int,
            allowedClasses: IntArray,
            chars: Array<String>
        ): CtcFrames {
            val kept = allowedClasses.size
            val values = FloatArray(frames * kept)
            for (t in 0 until frames) {
                val source = offset + t * modelClasses
                val target = t * kept
                for (k in 0 until kept) {
                    val cls = allowedClasses[k]
                    values[target + k] = if (cls in 0 until modelClasses) output[source + cls] else 0f
                }
            }
            return CtcFrames(chars, values, frames)
        }

        /** Nombres de las clases permitidas: "" para el blanco y el carácter del alfabeto para el resto. */
        fun classChars(characterList: List<String>, allowedClasses: IntArray): Array<String> =
            Array(allowedClasses.size) { k ->
                val cls = allowedClasses[k]
                if (cls <= 0) "" else characterList.getOrElse(cls - 1) { "" }
            }
    }
}
