package com.typeflow.app.pantallas

import com.typeflow.app.datos.Perfil

/** Algo que se practica: una letra, un signo, una unión, una palabra o una frase. */
internal data class Ejercicio(
    /** Nombre del archivo donde quedan sus muestras. */
    val clave: String,
    /** Lo que se dibuja: «a», «√», «hola». */
    val signo: String,
    val nombre: String,
    /** Una entrada por muestra; en cursiva dice en qué lugar de la palabra va. */
    val posiciones: List<String>,
    /** molde, cursiva, mate, o texto si la guía se arma con varias letras cursivas. */
    val guia: String,
    /** Cuenta para el avance de la tipografía. Los números y signos ayudan, pero no son obligatorios. */
    val obligatorio: Boolean = true
) {
    val muestras get() = posiciones.size
    val esTexto get() = guia == TEXTO

    companion object { const val TEXTO = "texto" }
}

internal data class GrupoPractica(val id: String, val nombre: String, val ejercicios: List<Ejercicio>, val detalle: String? = null)

/** Qué se practica en cada estilo y cuánto falta. */
internal object Practica {
    const val POR_SIGNO = 5
    private const val LETRAS = "abcdefghijklmnopqrstuvwxyz"
    private val SIN_POSICION = List(POR_SIGNO) { "" }
    /** Una muestra suelta, una al empezar palabra, dos en medio y una al terminar. */
    private val EN_PALABRA = listOf("aislada", "inicial", "media", "media", "final")
    private val AL_EMPEZAR = listOf("aislada", "aislada", "inicial", "inicial", "inicial")

    /** Parejas frecuentes en español que además cubren todos los tipos de enlace (bajo, medio y alto). */
    val UNIONES = listOf(
        "al", "ar", "as", "br", "ca", "ci", "co", "de", "el", "en", "es", "ie", "la", "lo", "me", "na", "no", "on", "or", "os",
        "pa", "qu", "ra", "re", "se", "ta", "te", "ti", "un", "vi"
    )
    val PALABRAS = listOf("hola", "gracias", "mañana", "tarea", "ejemplo", "familia", "trabajo", "pregunta")
    val FRASES = listOf("cómo estás", "buenos días", "mi nombre es", "TypeFlow es mi aplicación", "el zorro veloz", "quiero escribir bien")

    private fun letra(ch: Char, estilo: String): Ejercicio {
        val mayuscula = ch.isUpperCase()
        val pos = if (estilo != Perfil.CURSIVA) SIN_POSICION else if (mayuscula) AL_EMPEZAR else EN_PALABRA
        return Ejercicio((if (mayuscula) "upper_" else "lower_") + ch, ch.toString(), if (mayuscula) "mayúscula" else "minúscula", pos, estilo)
    }

    private fun extra(ch: String, clave: String, nombre: String) = Ejercicio(clave, ch, nombre, SIN_POSICION, Perfil.MOLDE, obligatorio = false)

    private fun nombreArchivo(t: String) = t.replace(' ', '_')

    private val numeros = GrupoPractica("numeros", "Números", (0..9).map { extra(it.toString(), "digit_$it", "número") })
    private val acentos = GrupoPractica(
        "acentos", "Acento y tilde", listOf(extra("´", "acute", "acento de á, é, í, ó, ú"), extra("~", "tilde", "tilde de la ñ")),
        "Se ponen encima de tus propias letras: con ellos salen á, é, í, ó, ú y ñ."
    )
    private val signos = GrupoPractica(
        "signos", "Signos", listOf(
            extra(".", "period", "punto"), extra(",", "comma", "coma"), extra(":", "colon", "dos puntos"), extra(";", "semicolon", "punto y coma"),
            extra("¿", "iquestion", "abre pregunta"), extra("?", "question", "cierra pregunta"), extra("¡", "iexclam", "abre admiración"),
            extra("!", "exclam", "cierra admiración"), extra("(", "lparen", "abre paréntesis"), extra(")", "rparen", "cierra paréntesis"),
            extra("\"", "quote", "comillas"), extra("'", "apostrophe", "apóstrofo"), extra("-", "minus", "guion"), extra("/", "slash", "diagonal"),
            extra("+", "plus", "más"), extra("=", "equals", "igual"), extra("%", "percent", "porcentaje"), extra("*", "asterisk", "asterisco")
        )
    )

    private val molde = listOf(
        GrupoPractica("minusculas", "Minúsculas", LETRAS.map { letra(it, Perfil.MOLDE) }),
        GrupoPractica("mayusculas", "Mayúsculas", LETRAS.uppercase().map { letra(it, Perfil.MOLDE) }),
        acentos, numeros, signos
    )

    private val cursiva = listOf(
        GrupoPractica("minusculas", "Minúsculas", LETRAS.map { letra(it, Perfil.CURSIVA) }, "Cada letra se practica suelta, al empezar, en medio y al terminar una palabra."),
        GrupoPractica("mayusculas", "Mayúsculas", LETRAS.uppercase().map { letra(it, Perfil.CURSIVA) }),
        GrupoPractica("uniones", "Uniones", UNIONES.map { Ejercicio("union_$it", it, "unión", listOf("", ""), Ejercicio.TEXTO) }, "Dos letras sin levantar la mano. De aquí sale tu forma de enlazarlas."),
        GrupoPractica("palabras", "Palabras", PALABRAS.map { Ejercicio("palabra_" + nombreArchivo(it), it, "palabra", listOf("", ""), Ejercicio.TEXTO) }),
        GrupoPractica("frases", "Frases", FRASES.map { Ejercicio("frase_" + nombreArchivo(it), it, "frase", listOf("", ""), Ejercicio.TEXTO) }, "Enseñan la distancia entre palabras y afinan las uniones."),
        acentos, numeros, signos
    )

    private fun simbolo(ch: String, clave: String, nombre: String) = Ejercicio(clave, ch, nombre, SIN_POSICION, Perfil.MATE)

    private val mate = listOf(
        GrupoPractica("operaciones", "Operaciones", listOf(
            simbolo("+", "plus", "más"), simbolo("−", "minus", "menos"), simbolo("×", "times", "por"), simbolo("÷", "divide", "entre"),
            simbolo("·", "cdot", "punto de producto"), simbolo("/", "slash", "diagonal"), simbolo("=", "equals", "igual"), simbolo("%", "percent", "porcentaje")
        )),
        GrupoPractica("raiz", "Raíz y fracción", listOf(simbolo("√", "root", "raíz"), simbolo("raya", "rule", "raya de fracción")),
            "Dibuja la raíz con su línea de arriba: se alarga sola según lo que lleve dentro. El índice de otras raíces se acomoda en la V."),
        GrupoPractica("colocados", "Exponente y subíndice", listOf(simbolo("exponente", "exponente", "exponente"), simbolo("subindice", "subindice", "subíndice")),
            "Escribe el número chico junto a la x. Así se aprende a qué tamaño y altura los pones."),
        GrupoPractica("comparar", "Comparaciones", listOf(
            simbolo("≠", "noteq", "diferente"), simbolo("<", "lt", "menor que"), simbolo(">", "gt", "mayor que"), simbolo("≤", "le", "menor o igual"),
            simbolo("≥", "ge", "mayor o igual"), simbolo("±", "pm", "más menos"), simbolo("∓", "mp", "menos más"), simbolo("≈", "approx", "aproximadamente"),
            simbolo("≡", "equiv", "equivalente")
        )),
        GrupoPractica("agrupar", "Paréntesis, corchetes y llaves", listOf(
            simbolo("(", "lparen", "abre paréntesis"), simbolo(")", "rparen", "cierra paréntesis"), simbolo("[", "lbracket", "abre corchete"),
            simbolo("]", "rbracket", "cierra corchete"), simbolo("{", "lbrace", "abre llave"), simbolo("}", "rbrace", "cierra llave"), simbolo("|", "pipe", "barra vertical")
        ), "Crecen solos cuando encierran una fracción."),
        GrupoPractica("calculo", "Integrales, derivadas y límites", listOf(
            simbolo("∫", "integral", "integral"), simbolo("∮", "oint", "integral cerrada"), simbolo("∂", "partial", "derivada parcial"),
            simbolo("′", "prime", "prima (derivada)"), simbolo("∇", "nabla", "nabla"), simbolo("∑", "sum", "sumatorio"), simbolo("∏", "prod", "productorio"),
            simbolo("lim", "lim", "límite"), simbolo("→", "to", "tiende a"), simbolo("∞", "infinity", "infinito")
        )),
        GrupoPractica("numeros", "Números", (0..9).map { Ejercicio("digit_$it", it.toString(), "número", SIN_POSICION, Perfil.MOLDE) },
            "Si los dibujas aquí, tus cálculos usan estos números aunque el texto lleve otra tipografía."),
        GrupoPractica("funciones", "Funciones", listOf("sen", "cos", "tan", "log", "ln").map { simbolo(it, it, "función") }),
        GrupoPractica("griegas", "Letras griegas", listOf(
            "α" to "alpha", "β" to "beta", "γ" to "gamma", "δ" to "delta", "ε" to "epsilon", "ζ" to "zeta", "η" to "eta", "θ" to "theta",
            "ι" to "iota", "κ" to "kappa", "λ" to "lambda", "μ" to "mu", "ν" to "nu", "ξ" to "xi", "π" to "pi", "ρ" to "rho", "σ" to "sigma",
            "τ" to "tau", "υ" to "upsilon", "φ" to "phi", "χ" to "chi", "ψ" to "psi", "ω" to "omega", "Γ" to "uGamma", "Δ" to "uDelta",
            "Θ" to "uTheta", "Λ" to "uLambda", "Ξ" to "uXi", "Π" to "uPi", "Σ" to "uSigma", "Φ" to "uPhi", "Ψ" to "uPsi", "Ω" to "uOmega"
        ).map { (ch, clave) -> simbolo(ch, clave, nombreGriego(clave)) }),
        GrupoPractica("conjuntos", "Conjuntos, lógica y geometría", listOf(
            simbolo("∈", "in", "pertenece"), simbolo("∉", "notin", "no pertenece"), simbolo("⊂", "subset", "subconjunto"), simbolo("⊆", "subseteq", "subconjunto o igual"),
            simbolo("∪", "cup", "unión"), simbolo("∩", "cap", "intersección"), simbolo("∅", "empty", "conjunto vacío"), simbolo("∀", "forall", "para todo"),
            simbolo("∃", "exists", "existe"), simbolo("∴", "therefore", "por lo tanto"), simbolo("←", "from", "flecha izquierda"), simbolo("↔", "tofrom", "doble flecha"),
            simbolo("⇒", "implies", "implica"), simbolo("⇔", "iff", "si y solo si"), simbolo("∝", "propto", "proporcional a"), simbolo("⊥", "perp", "perpendicular"),
            simbolo("∥", "parallel", "paralela"), simbolo("∠", "angle", "ángulo"), simbolo("°", "degree", "grados"), simbolo("…", "dots", "puntos suspensivos"),
            simbolo("!", "exclam", "factorial")
        ))
    )

    private fun nombreGriego(clave: String): String {
        val base = clave.removePrefix("u").lowercase().let { if (clave == "upsilon") "upsilon" else it }
        val es = mapOf(
            "alpha" to "alfa", "epsilon" to "épsilon", "theta" to "theta", "kappa" to "kappa", "mu" to "mi", "nu" to "ni", "omega" to "omega",
            "upsilon" to "ípsilon", "phi" to "fi", "chi" to "ji", "psi" to "psi", "rho" to "ro"
        )[base] ?: base
        return if (clave.startsWith("u") && clave != "upsilon") "$es mayúscula" else es
    }

    fun grupos(estilo: String): List<GrupoPractica> = when (estilo) {
        Perfil.CURSIVA -> cursiva
        Perfil.MATE -> mate
        else -> molde
    }

    fun ejercicio(estilo: String, clave: String): Ejercicio? = grupos(estilo).firstNotNullOfOrNull { g -> g.ejercicios.firstOrNull { it.clave == clave } }

    /** Muestras hechas y muestras que pide el estilo. En molde el total es 26 x 2 x 5 = 260. */
    fun avance(p: Perfil): Pair<Int, Int> {
        val lista = grupos(p.estilo).flatMap { it.ejercicios }.filter { it.obligatorio }
        return lista.sumOf { minOf(p.conteos[it.clave] ?: 0, it.muestras) } to lista.sumOf { it.muestras }
    }

    fun completo(p: Perfil, e: Ejercicio) = (p.conteos[e.clave] ?: 0) >= e.muestras

    /**
     * Qué sigue después de [desde]: el próximo ejercicio incompleto, dando la vuelta si hace falta.
     * Primero lo obligatorio; los extras solo cuando ya se está practicando uno de ellos.
     */
    fun siguiente(p: Perfil, desde: String? = null): Ejercicio? {
        val todos = grupos(p.estilo).flatMap { it.ejercicios }
        val i = todos.indexOfFirst { it.clave == desde }
        val lista = if (i >= 0 && !todos[i].obligatorio) todos else todos.filter { it.obligatorio }
        val k = lista.indexOfFirst { it.clave == desde }
        return (lista.drop(k + 1) + lista.take(k + 1)).firstOrNull { !completo(p, it) }
    }

    /** Vecino en el orden de práctica, esté o no completo. */
    fun vecino(estilo: String, clave: String, paso: Int): Ejercicio? {
        val todos = grupos(estilo).flatMap { it.ejercicios }
        return todos.getOrNull(todos.indexOfFirst { it.clave == clave } + paso)
    }

    /** Cómo se muestra el signo en una casilla o un título. */
    fun rotulo(e: Ejercicio): String = when (e.signo) {
        "raya" -> "—"
        "exponente" -> "x²"
        "subindice" -> "x₁"
        else -> e.signo
    }

    /** Lugar de la palabra, dicho para la persona. */
    fun lugar(pos: String): String? = when (pos) {
        "aislada" -> "suelta"
        "inicial" -> "al empezar la palabra"
        "media" -> "en medio de la palabra"
        "final" -> "al terminar la palabra"
        else -> null
    }
}
