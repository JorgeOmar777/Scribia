package com.typeflow.app.datos

import kotlinx.coroutines.flow.Flow

/** Historial de transcripciones. Se escribe en cuanto Gemini responde, antes de que se revise nada. */
internal class Escaneos(private val dao: EscaneosDao) {
    val todos: Flow<List<Escaneo>> = dao.todos()

    suspend fun uno(id: Long) = dao.uno(id)

    suspend fun registrar(texto: String, calculo: Boolean, ahora: Long = System.currentTimeMillis()): Long =
        dao.agregar(
            Escaneo(
                titulo = tituloDe(if (calculo) legible(texto) else texto, if (calculo) "Cálculo escaneado" else "Texto escaneado"),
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

private val SIGNOS = mapOf(
    "cdot" to "·", "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓", "neq" to "≠", "ne" to "≠", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "approx" to "≈",
    "infty" to "∞", "to" to "→", "rightarrow" to "→", "Rightarrow" to "⇒", "int" to "∫", "sum" to "∑", "prod" to "∏", "partial" to "∂", "pi" to "π", "alpha" to "α", "beta" to "β",
    "gamma" to "γ", "delta" to "δ", "Delta" to "Δ", "epsilon" to "ε", "theta" to "θ", "lambda" to "λ", "mu" to "μ", "rho" to "ρ", "sigma" to "σ", "Sigma" to "Σ", "tau" to "τ",
    "phi" to "φ", "omega" to "ω", "Omega" to "Ω", "degree" to "°", "circ" to "°", "quad" to " ", "qquad" to " ", "left" to "", "right" to "", "lim" to "lím"
)
private const val ARRIBA = "0123456789+-n()"
private const val ARRIBA_CHICO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻ⁿ⁽⁾"
private const val ABAJO = "0123456789+-()"
private const val ABAJO_CHICO = "₀₁₂₃₄₅₆₇₈₉₊₋₍₎"

/** Un cálculo como se diría en una línea: «\frac{a}{b} + \sqrt{x^2}» se vuelve «a/b + √(x²)». Solo para títulos y resúmenes. */
internal fun legible(codigo: String): String = codigo.lines().joinToString("\n") { linea ->
    val g = "\\{([^{}]*)\\}"
    // «2a» y «sen(x)» no necesitan paréntesis para leerse como una sola cosa; «a + b» sí
    fun junto(x: String) = x.trim().let { t -> if (t.all { it.isLetterOrDigit() } || t.matches(Regex("[\\p{L}\\d]*\\([^()]*\\)"))) t else "($t)" }
    fun chico(x: String, de: String, a: String, marca: String): String = x.trim().let { t -> if (t.isNotEmpty() && t.all { it in de }) t.map { a[de.indexOf(it)] }.joinToString("") else marca + junto(t) }
    var s = linea.replace("\\{", "\uE000").replace("\\}", "\uE001").replace(Regex("\\\\lim\\s*_\\s*$g")) { "lím(" + it.groupValues[1].trim() + ")" }
    repeat(8) {
        s = s.replace(Regex("\\^\\s*$g")) { chico(it.groupValues[1], ARRIBA, ARRIBA_CHICO, "^") }
            .replace(Regex("_\\s*$g")) { chico(it.groupValues[1], ABAJO, ABAJO_CHICO, "_") }
            .replace(Regex("\\\\[dt]?frac\\s*$g\\s*$g")) { junto(it.groupValues[1]) + "/" + junto(it.groupValues[2]) }
            .replace(Regex("\\\\sqrt\\s*\\[([^\\]]*)\\]\\s*$g")) { chico(it.groupValues[1], ARRIBA, ARRIBA_CHICO, "") + "√" + junto(it.groupValues[2]) }
            .replace(Regex("\\\\sqrt\\s*$g")) { "√" + junto(it.groupValues[1]) }
            .replace(Regex("\\\\(?:resultado|boxed|underline|text|mathrm|overline|vec|hat|bar)\\s*$g"), "$1")
    }
    s = s.replace(Regex("\\^([0-9n])")) { chico(it.groupValues[1], ARRIBA, ARRIBA_CHICO, "^") }.replace(Regex("_([0-9])")) { chico(it.groupValues[1], ABAJO, ABAJO_CHICO, "_") }
        .replace(Regex("\\\\([a-zA-Z]+)")) { SIGNOS[it.groupValues[1]] ?: it.groupValues[1] }
    s.replace(Regex("[{}\\\\$]"), "").replace("\uE000", "{").replace("\uE001", "}").replace(Regex("\\s+"), " ").trim()
}

/** Primeras palabras del contenido, para que el historial se reconozca de un vistazo. */
internal fun tituloDe(texto: String, siNoHay: String, largo: Int = 42): String {
    val linea = texto.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return siNoHay
    val limpio = linea.replace(Regex("\\s+"), " ")
    if (limpio.length <= largo) return limpio
    val corte = limpio.lastIndexOf(' ', largo).takeIf { it > largo / 2 } ?: largo
    return limpio.substring(0, corte).trimEnd(',', '.', ';', ':') + "…"
}
