package com.typeflow.app.pantallas

import com.typeflow.app.datos.Perfil

/** Cómo va un signo: con todas sus variantes, con algunas o sin ninguna. */
internal enum class Avance { Completo, Incompleto, Pendiente }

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
    /** Sin él la tipografía no está completa. Los demás ayudan, pero se pueden armar o completar con otra letra. */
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
    const val MINIMO = 3
    const val MAXIMO = 10
    private const val LETRAS = "abcdefghijklmnopqrstuvwxyz"
    private val SIN_POSICION = List(POR_SIGNO) { "" }
    // El orden es siempre el mismo: al pedir más o menos variantes, cada muestra conserva su lugar en la palabra.
    /** Una muestra suelta, una al empezar palabra, dos en medio, una al terminar y luego se repite. */
    private val EN_PALABRA = listOf("aislada", "inicial", "media", "media", "final", "media", "inicial", "final", "media", "aislada")
    private val AL_EMPEZAR = listOf("aislada", "aislada", "inicial", "inicial", "inicial", "aislada", "inicial", "inicial", "aislada", "inicial")

    /** Parejas frecuentes en español que además cubren todos los tipos de enlace (bajo, medio y alto). */
    val UNIONES = listOf(
        "al", "ar", "as", "br", "ca", "ci", "co", "de", "el", "en", "es", "ie", "la", "lo", "me", "na", "no", "on", "or", "os",
        "pa", "qu", "ra", "re", "se", "ta", "te", "ti", "un", "vi"
    )
    val PALABRAS = listOf("hola", "gracias", "mañana", "tarea", "ejemplo", "familia", "trabajo", "pregunta")
    val FRASES = listOf("cómo estás", "buenos días", "mi nombre es", "TypeFlow es mi aplicación", "el zorro veloz", "quiero escribir bien")

    private fun letra(ch: Char, estilo: String, n: Int): Ejercicio {
        val mayuscula = ch.isUpperCase()
        val pos = if (estilo != Perfil.CURSIVA) List(n) { "" } else (if (mayuscula) AL_EMPEZAR else EN_PALABRA).take(n)
        return Ejercicio((if (mayuscula) "upper_" else "lower_") + ch, ch.toString(), if (mayuscula) "mayúscula" else "minúscula", pos, estilo)
    }

    private fun signo(ch: String, clave: String, nombre: String, n: Int, hace: Boolean = false) = Ejercicio(clave, ch, nombre, List(n) { "" }, Perfil.MOLDE, obligatorio = hace)

    private fun nombreArchivo(t: String) = t.replace(' ', '_')

    /** Números y signos, iguales en molde y en cursiva. */
    private fun comunes(n: Int) = listOf(
        GrupoPractica("numeros", "Números", (0..9).map { signo(it.toString(), "digit_$it", "número", n, true) }),
        GrupoPractica(
            "acentos", "Acento y tilde", listOf(signo("´", "acute", "acento de á, é, í, ó, ú", n, true), signo("~", "tilde", "tilde de la ñ", n, true)),
            "Se ponen encima de tus propias letras: con ellos salen á, é, í, ó, ú y ñ."
        ),
        GrupoPractica(
            "signos", "Puntuación", listOf(
                signo(".", "period", "punto", n, true), signo(",", "comma", "coma", n, true), signo(":", "colon", "dos puntos", n, true), signo(";", "semicolon", "punto y coma", n, true),
                signo("¿", "iquestion", "abre pregunta", n, true), signo("?", "question", "cierra pregunta", n, true), signo("¡", "iexclam", "abre admiración", n, true),
                signo("!", "exclam", "cierra admiración", n, true)
            )
        ),
        GrupoPractica(
            "otros", "Otros signos", listOf(
                signo("(", "lparen", "abre paréntesis", n), signo(")", "rparen", "cierra paréntesis", n), signo("\"", "quote", "comillas", n), signo("'", "apostrophe", "apóstrofo", n),
                signo("-", "minus", "guion", n), signo("_", "underscore", "guion bajo", n), signo("/", "slash", "diagonal", n), signo("+", "plus", "más", n), signo("=", "equals", "igual", n),
                signo("%", "percent", "porcentaje", n), signo("*", "asterisk", "asterisco", n), signo("@", "at", "arroba", n), signo("$", "dollar", "pesos", n), signo("€", "euro", "euro", n),
                signo("&", "ampersand", "et", n), signo("#", "hash", "número", n), signo("°", "degree", "grados", n)
            ), "Son opcionales: los que falten salen con la letra que elijas para completar."
        ),
        GrupoPractica(
            "acentuadas", "Letras con acento", listOf(
                signo("ñ", "virgulilla_n", "minúscula", n), signo("á", "acento_a", "minúscula", n), signo("é", "acento_e", "minúscula", n), signo("í", "acento_i", "minúscula", n),
                signo("ó", "acento_o", "minúscula", n), signo("ú", "acento_u", "minúscula", n), signo("ü", "dieresis_u", "minúscula", n), signo("Ñ", "virgulilla_may_n", "mayúscula", n),
                signo("Á", "acento_may_a", "mayúscula", n), signo("É", "acento_may_e", "mayúscula", n), signo("Í", "acento_may_i", "mayúscula", n), signo("Ó", "acento_may_o", "mayúscula", n),
                signo("Ú", "acento_may_u", "mayúscula", n), signo("Ü", "dieresis_may_u", "mayúscula", n)
            ), "También opcionales: sin ellas se arman con tu letra y tu acento."
        )
    )

    private fun molde(n: Int) = listOf(
        GrupoPractica("minusculas", "Minúsculas", LETRAS.map { letra(it, Perfil.MOLDE, n) }),
        GrupoPractica("mayusculas", "Mayúsculas", LETRAS.uppercase().map { letra(it, Perfil.MOLDE, n) })
    ) + comunes(n)

    private fun cursiva(n: Int) = listOf(
        GrupoPractica("minusculas", "Minúsculas", LETRAS.map { letra(it, Perfil.CURSIVA, n) }, "Cada letra se practica suelta, al empezar, en medio y al terminar una palabra."),
        GrupoPractica("mayusculas", "Mayúsculas", LETRAS.uppercase().map { letra(it, Perfil.CURSIVA, n) }),
        GrupoPractica("uniones", "Uniones", UNIONES.map { Ejercicio("union_$it", it, "unión", listOf("", ""), Ejercicio.TEXTO) }, "Dos letras sin levantar la mano. De aquí sale tu forma de enlazarlas."),
        GrupoPractica("palabras", "Palabras", PALABRAS.map { Ejercicio("palabra_" + nombreArchivo(it), it, "palabra", listOf("", ""), Ejercicio.TEXTO) }),
        GrupoPractica("frases", "Frases", FRASES.map { Ejercicio("frase_" + nombreArchivo(it), it, "frase", listOf("", ""), Ejercicio.TEXTO) }, "Enseñan la distancia entre palabras y afinan las uniones.")
    ) + comunes(n)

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

    private val hechos = HashMap<Pair<String, Int>, List<GrupoPractica>>()

    /** Todo lo que se dibuja en un estilo cuando cada signo lleva [variantes] versiones. */
    fun grupos(estilo: String, variantes: Int = POR_SIGNO): List<GrupoPractica> = synchronized(hechos) {
        hechos.getOrPut(estilo to variantes) { val n = variantes.coerceIn(MINIMO, MAXIMO); when (estilo) { Perfil.CURSIVA -> cursiva(n); Perfil.MATE -> mate; else -> molde(n) } }
    }
    fun grupos(p: Perfil) = grupos(p.estilo, p.variantes)

    fun ejercicio(estilo: String, clave: String, variantes: Int = POR_SIGNO): Ejercicio? = grupos(estilo, variantes).firstNotNullOfOrNull { g -> g.ejercicios.firstOrNull { it.clave == clave } }
    fun ejercicio(p: Perfil, clave: String) = ejercicio(p.estilo, clave, p.variantes)
    /** Dónde se guarda un signo suelto: «R» → upper_R. */
    fun claveDe(signo: String): String? = grupos(Perfil.MOLDE).firstNotNullOfOrNull { g -> g.ejercicios.firstOrNull { it.signo == signo }?.clave }

    /** Muestras hechas y muestras que hacen falta para que la tipografía esté completa. */
    fun avance(p: Perfil): Pair<Int, Int> {
        val lista = necesarios(p)
        return lista.sumOf { minOf(p.conteos[it.clave] ?: 0, it.muestras) } to lista.sumOf { it.muestras }
    }
    fun necesarios(p: Perfil) = grupos(p).flatMap { it.ejercicios }.filter { it.obligatorio }

    fun completo(p: Perfil, e: Ejercicio) = (p.conteos[e.clave] ?: 0) >= e.muestras
    fun estado(p: Perfil, e: Ejercicio): Avance { val n = p.conteos[e.clave] ?: 0; return if (n >= e.muestras) Avance.Completo else if (n > 0) Avance.Incompleto else Avance.Pendiente }
    /** Solo está terminada cuando no le falta ninguna variante de ningún signo necesario. */
    fun terminada(p: Perfil) = necesarios(p).all { completo(p, it) }
    /** Los signos necesarios a los que les faltan muestras, con cuántas les faltan. */
    fun faltan(p: Perfil): List<Pair<Ejercicio, Int>> = necesarios(p).mapNotNull { e -> (e.muestras - (p.conteos[e.clave] ?: 0)).takeIf { it > 0 }?.let { e to it } }

    /**
     * Qué sigue después de [desde]: el próximo ejercicio incompleto, dando la vuelta si hace falta.
     * Primero lo necesario; los opcionales solo cuando ya se está practicando uno de ellos.
     */
    fun siguiente(p: Perfil, desde: String? = null): Ejercicio? {
        val todos = grupos(p).flatMap { it.ejercicios }
        val i = todos.indexOfFirst { it.clave == desde }
        val lista = if (i >= 0 && !todos[i].obligatorio) todos else todos.filter { it.obligatorio }
        val k = lista.indexOfFirst { it.clave == desde }
        return (lista.drop(k + 1) + lista.take(k + 1)).firstOrNull { !completo(p, it) }
    }

    /** Vecino en el orden de práctica, esté o no completo. */
    fun vecino(p: Perfil, clave: String, paso: Int): Ejercicio? {
        val todos = grupos(p).flatMap { it.ejercicios }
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
