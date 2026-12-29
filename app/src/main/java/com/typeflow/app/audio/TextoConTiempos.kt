package com.typeflow.app.audio

import org.json.JSONObject

/**
 * Lo que se dijo en una grabación y en qué momento empieza cada palabra. Es un texto normal, que se corrige con libertad:
 * al escribir o borrar, las marcas de lo que no se tocó se recorren con él y siguen llevando a su lugar del sonido.
 *
 * [lugares] son posiciones dentro del texto, de menor a mayor, y [tiempos] sus momentos en milisegundos.
 */
internal class TextoConTiempos(
    val texto: String, val lugares: IntArray = IntArray(0), val tiempos: IntArray = IntArray(0),
    /** Palabras de las que el reconocedor no estaba seguro. Se señalan para revisarlas; al corregirlas dejan de estarlo. */
    val dudas: BooleanArray = BooleanArray(lugares.size),
    /** Hasta dónde del sonido se ha escuchado. */
    val hasta: Long = 0
) {
    /** Un párrafo: de qué letra a qué letra, y cuándo empieza a oírse; -1 si lo escribió la persona y no está en el sonido. */
    class Parrafo(val inicio: Int, val fin: Int, val ms: Long)

    val parrafos: List<Parrafo> by lazy {
        val l = ArrayList<Parrafo>(); var i = 0
        while (i <= texto.length) {
            val f = texto.indexOf('\n', i).let { if (it < 0) texto.length else it }
            if (f > i) { val k = primera(i); l += Parrafo(i, f, if (k < lugares.size && lugares[k] < f) tiempos[k].toLong() else -1) }
            i = f + 1
        }
        l
    }

    /** Índice de la primera marca que está en [lugar] o después. */
    private fun primera(lugar: Int): Int { val i = lugares.binarySearch(lugar); return if (i >= 0) i else -i - 1 }

    /** En qué momento se dijo lo que está en una posición del texto; -1 si no hay marcas antes. */
    fun momento(lugar: Int): Long { val i = primera(lugar + 1) - 1; return if (i < 0) (if (tiempos.isEmpty()) -1 else tiempos[0].toLong()) else tiempos[i].toLong() }

    /** Qué palabra suena en un momento: su principio y su final en el texto. */
    fun sonando(ms: Long): IntRange? {
        if (tiempos.isEmpty() || ms < tiempos[0]) return null
        val b = tiempos.binarySearch(ms.toInt()); val i = if (b >= 0) b else -b - 2
        val a = lugares[i]
        var f = if (i + 1 < lugares.size) lugares[i + 1] else texto.length
        while (f > a && texto[f - 1].isWhitespace()) f--
        return if (f > a) a until f else null
    }

    /** El texto después de cambiar [antes] letras por [ahora] en la posición [desde]. */
    fun editar(nuevo: String, desde: Int, antes: Int, ahora: Int): TextoConTiempos {
        val d = ahora - antes; val fin = desde + antes
        val l = IntArray(lugares.size); val t = IntArray(lugares.size); val q = BooleanArray(lugares.size); var n = 0
        var tocada = false
        for (i in lugares.indices) {
            val p = lugares[i]
            if (p < desde || (p == desde && antes == 0 && ahora == 0)) { l[n] = p; t[n] = tiempos[i]; q[n++] = dudas[i] && (lugares.getOrElse(i + 1) { texto.length + 1 } <= desde) }
            else if (p >= fin) { l[n] = p + d; t[n] = tiempos[i]; q[n++] = dudas[i] }
            else if (!tocada && ahora > 0) { l[n] = desde; t[n++] = tiempos[i]; tocada = true }          // se corrigió una palabra: conserva su momento
        }
        // dos marcas no pueden quedar en la misma letra
        var m = 0
        for (i in 0 until n) if (m == 0 || l[i] > l[m - 1]) { l[m] = l[i]; q[m] = q[i]; t[m++] = t[i] }
        return TextoConTiempos(nuevo, l.copyOf(m), t.copyOf(m), q.copyOf(m), hasta)
    }

    /** Como [editar], cuando solo se sabe cómo quedó. */
    fun editar(nuevo: String): TextoConTiempos {
        if (nuevo == texto) return this
        val m = minOf(texto.length, nuevo.length)
        var a = 0; while (a < m && texto[a] == nuevo[a]) a++
        var z = 0; while (z < m - a && texto[texto.length - 1 - z] == nuevo[nuevo.length - 1 - z]) z++
        return editar(nuevo, a, texto.length - a - z, nuevo.length - a - z)
    }

    /** Agrega al final lo que se acaba de entender. */
    fun mas(palabras: List<Palabra>, hasta: Long): TextoConTiempos {
        val s = StringBuilder(texto); val l = lugares.toMutableList(); val t = tiempos.toMutableList(); val q = dudas.toMutableList()
        var inicio = s.lastIndexOf("\n").let { i -> primera(i + 1).let { if (it < tiempos.size) tiempos[it].toLong() else -1L } }
        var antes = fin(this)
        for (p in palabras) {
            if (s.isNotEmpty()) {
                val hueco = p.ms - antes; val punto = s.last() in ".?!…"; val lleva = if (inicio < 0) 0 else p.ms - inicio
                // un párrafo termina en un silencio largo, o al cerrar una frase cuando ya lleva medio minuto
                val corta = hueco > 2600 || (punto && lleva > 28_000) || (hueco > 700 && lleva > 60_000) || lleva > 110_000
                s.append(if (corta) '\n' else ' ')
                if (corta) inicio = p.ms
            }
            if (inicio < 0) inicio = p.ms
            l += s.length; t += p.ms.toInt(); q += p.seguridad < DUDA
            s.append(p.texto); antes = p.fin
        }
        return TextoConTiempos(s.toString(), l.toIntArray(), t.toIntArray(), q.toBooleanArray(), hasta)
    }

    /** Dónde está cada palabra dudosa. */
    val dudosas: List<IntRange> by lazy {
        dudas.indices.filter { dudas[it] }.mapNotNull { i ->
            var f = texto.indexOfAny(charArrayOf(' ', '\n'), lugares[i]); if (f < 0) f = texto.length
            if (f > lugares[i]) lugares[i] until f else null
        }
    }

    class Palabra(val texto: String, val ms: Long, val fin: Long, val seguridad: Float)

    /** Para un programa de video: subtítulos de dos renglones, cada uno con su momento. */
    fun srt(total: Long): String {
        fun t(ms: Long) = "%02d:%02d:%02d,%03d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
        val s = StringBuilder(); var n = 0
        for (p in parrafos) {
            if (p.ms < 0) continue
            var i = p.inicio
            while (i < p.fin) {
                var f = minOf(i + 78, p.fin)
                if (f < p.fin) texto.lastIndexOf(' ', f).let { if (it > i) f = it }
                val trozo = texto.substring(i, f).trim()
                val sigue = primera(f)
                val a = momento(i); val z = (if (sigue < tiempos.size) tiempos[sigue].toLong() else total).coerceIn(a + 400, a + 7000)
                if (trozo.isNotEmpty()) s.append(++n).append('\n').append(t(a)).append(" --> ").append(t(z)).append('\n').append(trozo).append("\n\n")
                i = f; while (i < p.fin && texto[i] == ' ') i++
            }
        }
        return s.toString()
    }

    /** El texto con el momento de cada párrafo delante. */
    fun conMomentos() = parrafos.joinToString("\n\n") { (if (it.ms >= 0) "[${reloj(it.ms)}] " else "") + texto.substring(it.inicio, it.fin).trim() }

    fun aJson(): String {
        val m = StringBuilder(lugares.size * 7); var a = 0; var b = 0
        for (i in lugares.indices) { if (i > 0) m.append(','); m.append(lugares[i] - a).append(',').append(tiempos[i] - b); a = lugares[i]; b = tiempos[i] }
        return JSONObject().put("texto", texto).put("marcas", m.toString()).put("dudas", dudas.indices.filter { dudas[it] }.joinToString(",")).put("hasta", hasta).toString()
    }

    companion object {
        val VACIO = TextoConTiempos("")
        /** Por debajo de esta seguridad una palabra se señala. */
        const val DUDA = 0.5f

        /** Los signos van pegados a su palabra: los que cierran a la de antes y los que abren a la siguiente. */
        fun asentar(l: List<Palabra>): List<Palabra> {
            val r = ArrayList<Palabra>(l.size); var abre: Palabra? = null
            for (p in l) {
                val q = abre?.let { Palabra(it.texto + p.texto, it.ms, p.fin, p.seguridad) } ?: p
                abre = null
                val antes = r.lastOrNull()
                when {
                    q.texto.all { it in "¿¡(«" } -> abre = q
                    antes != null && p.texto.all { it in ".,;:!?…%)»" } -> r[r.lastIndex] = Palabra(antes.texto + q.texto, antes.ms, q.fin, antes.seguridad)
                    q.texto.any { it.isLetterOrDigit() } -> r += q
                }
            }
            return r
        }

        private fun fin(t: TextoConTiempos) = (t.tiempos.lastOrNull() ?: 0).toLong() + 400

        fun deJson(s: String): TextoConTiempos = if (s.isEmpty()) VACIO else runCatching {
            val o = JSONObject(s)
            val n = o.optString("marcas").let { if (it.isEmpty()) emptyList() else it.split(',').map(String::toInt) }
            val l = IntArray(n.size / 2); val t = IntArray(n.size / 2); var a = 0; var b = 0
            for (i in l.indices) { a += n[i * 2]; b += n[i * 2 + 1]; l[i] = a; t[i] = b }
            val q = BooleanArray(l.size)
            o.optString("dudas").let { d -> if (d.isNotEmpty()) d.split(',').forEach { i -> if (i.toInt() in q.indices) q[i.toInt()] = true } }
            TextoConTiempos(o.getString("texto"), l, t, q, o.optLong("hasta"))
        }.getOrDefault(VACIO)
    }
}
