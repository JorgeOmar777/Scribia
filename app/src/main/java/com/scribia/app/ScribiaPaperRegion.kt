package com.scribia.app

/**
 * Zona de la foto donde está la hoja.
 *
 * Una foto de cuaderno casi nunca es solo la hoja: se ve la mesa, la funda, una tarjeta impresa…
 * y el detector de texto también lee eso ("TARJETA…"). La hoja es, con diferencia, lo más claro y
 * grande de la imagen, así que se busca esa mancha clara y se descarta el texto que cae fuera.
 *
 * Es deliberadamente prudente: si la foto no tiene un fondo claramente distinto de la hoja
 * (hoja a pantalla completa, hoja negra, luz rara) no devuelve nada y no se filtra nada.
 */
internal class ScribiaPaperRegion private constructor(
    private val columns: Int,
    private val rows: Int,
    private val inside: BooleanArray,
    /** Parte de la foto que ocupa la hoja (0..1). */
    val paperFraction: Float
) {
    /** ¿La celda de la miniatura que contiene el punto (x, y) —en 0..1 de la foto— es hoja? */
    fun contains(x: Float, y: Float): Boolean {
        val column = (x * columns).toInt().coerceIn(0, columns - 1)
        val row = (y * rows).toInt().coerceIn(0, rows - 1)
        return inside[row * columns + column]
    }

    /**
     * Fracción (0..1) de la caja que cae sobre la hoja. La caja se da con sus esquinas en 0..1
     * de la foto; se revisa una rejilla de puntos dentro de su rectángulo envolvente.
     */
    fun coverage(xs: FloatArray, ys: FloatArray): Float {
        if (xs.isEmpty() || xs.size != ys.size) return 1f
        val left = xs.min()
        val right = xs.max()
        val top = ys.min()
        val bottom = ys.max()
        var hits = 0
        var total = 0
        for (i in 0 until GRID_X) {
            val x = left + (right - left) * (i + 0.5f) / GRID_X
            for (j in 0 until GRID_Y) {
                val y = top + (bottom - top) * (j + 0.5f) / GRID_Y
                total++
                if (contains(x, y)) hits++
            }
        }
        return hits.toFloat() / total
    }

    companion object {
        private const val GRID_X = 8
        private const val GRID_Y = 3

        /** Menos de esto de "hoja" y la foto no tiene un fondo claro que separar. */
        private const val MIN_PAPER_FRACTION = 0.15f

        /** Más de esto y casi toda la foto es hoja: no hay nada que descartar. */
        private const val MAX_PAPER_FRACTION = 0.97f

        /**
         * @param argb miniatura de la foto (unos 200 px de lado largo bastan), un entero ARGB por punto
         */
        fun detect(argb: IntArray, width: Int, height: Int): ScribiaPaperRegion? {
            if (width < 8 || height < 8 || argb.size < width * height) return null
            val count = width * height
            val luminance = IntArray(count)
            val histogram = IntArray(256)
            for (i in 0 until count) {
                val p = argb[i]
                val value = (299 * ((p shr 16) and 0xff) + 587 * ((p shr 8) and 0xff) + 114 * (p and 0xff)) / 1000
                luminance[i] = value
                histogram[value]++
            }
            // Nivel del "blanco": percentil 95 (la hoja ocupa bastante más del 5 % de la foto).
            var cumulative = 0
            var white = 255
            val target = (count * 0.95).toInt()
            for (level in 0..255) {
                cumulative += histogram[level]
                if (cumulative >= target) { white = level; break }
            }
            val threshold = maxOf(white / 2, 40)
            val bright = BooleanArray(count) { luminance[it] >= threshold }

            // Manchas claras conectadas.
            val label = IntArray(count) { -1 }
            val sizes = ArrayList<Int>()
            val queue = IntArray(count)
            for (start in 0 until count) {
                if (!bright[start] || label[start] != -1) continue
                val id = sizes.size
                var head = 0
                var tail = 0
                queue[tail++] = start
                label[start] = id
                while (head < tail) {
                    val cell = queue[head++]
                    val x = cell % width
                    val y = cell / width
                    if (x > 0 && bright[cell - 1] && label[cell - 1] == -1) { label[cell - 1] = id; queue[tail++] = cell - 1 }
                    if (x < width - 1 && bright[cell + 1] && label[cell + 1] == -1) { label[cell + 1] = id; queue[tail++] = cell + 1 }
                    if (y > 0 && bright[cell - width] && label[cell - width] == -1) { label[cell - width] = id; queue[tail++] = cell - width }
                    if (y < height - 1 && bright[cell + width] && label[cell + width] == -1) { label[cell + width] = id; queue[tail++] = cell + width }
                }
                sizes.add(tail)
            }
            if (sizes.isEmpty()) return null
            val largest = sizes.max()
            if (largest.toFloat() / count < MIN_PAPER_FRACTION) return null

            // La hoja = la mancha más grande (y otras casi igual de grandes: dos hojas de un cuaderno abierto).
            val selected = BooleanArray(count) { label[it] >= 0 && sizes[label[it]] >= largest * 0.4 }

            // Rellena huecos: lo que no se alcanza desde el borde sin cruzar la hoja es hoja (tinta, líneas).
            val outside = BooleanArray(count)
            var head = 0
            var tail = 0
            fun push(cell: Int) {
                if (!selected[cell] && !outside[cell]) { outside[cell] = true; queue[tail++] = cell }
            }
            for (x in 0 until width) { push(x); push((height - 1) * width + x) }
            for (y in 0 until height) { push(y * width); push(y * width + width - 1) }
            while (head < tail) {
                val cell = queue[head++]
                val x = cell % width
                val y = cell / width
                if (x > 0) push(cell - 1)
                if (x < width - 1) push(cell + 1)
                if (y > 0) push(cell - width)
                if (y < height - 1) push(cell + width)
            }
            val filled = BooleanArray(count) { !outside[it] }

            // Un margen de una celda para no recortar texto pegado al borde de la hoja.
            val inside = filled.copyOf()
            for (y in 0 until height) for (x in 0 until width) {
                val cell = y * width + x
                if (filled[cell]) continue
                if ((x > 0 && filled[cell - 1]) || (x < width - 1 && filled[cell + 1]) ||
                    (y > 0 && filled[cell - width]) || (y < height - 1 && filled[cell + width])
                ) inside[cell] = true
            }
            val fraction = inside.count { it }.toFloat() / count
            if (fraction > MAX_PAPER_FRACTION) return null
            return ScribiaPaperRegion(width, height, inside, fraction)
        }
    }
}
