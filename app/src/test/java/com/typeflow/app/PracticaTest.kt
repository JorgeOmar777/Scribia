package com.typeflow.app

import com.typeflow.app.datos.Perfil
import com.typeflow.app.pantallas.Avance
import com.typeflow.app.pantallas.Practica
import com.typeflow.app.pantallas.paraEscribir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticaTest {
    private fun perfil(estilo: String, conteos: Map<String, Int> = emptyMap()) = Perfil("x", "x", estilo, 0, 0, conteos = conteos)

    @Test
    fun loNecesarioSonLetrasNumerosYPuntuacion() {
        val letras = Practica.grupos(Perfil.MOLDE).take(2).flatMap { it.ejercicios }
        assertEquals(52, letras.size)
        assertEquals(('a'..'z').map { "lower_$it" } + ('A'..'Z').map { "upper_$it" }, letras.map { it.clave })
        // 52 letras, 10 números, acento y tilde, y 8 signos de puntuación, cinco veces cada uno
        assertEquals(0 to 360, Practica.avance(perfil(Perfil.MOLDE)))
        val soloLetras = perfil(Perfil.MOLDE, letras.associate { it.clave to 5 })
        assertEquals(260 to 360, Practica.avance(soloLetras))
        assertFalse("sin números ni puntuación no está terminada", Practica.terminada(soloLetras))
        assertEquals("digit_0" to 5, Practica.faltan(soloLetras).first().let { it.first.clave to it.second })
    }

    @Test
    fun cuantasVariantesLoDecideLaPersona() {
        val tres = perfil(Perfil.MOLDE).copy(variantes = 3); val diez = perfil(Perfil.MOLDE).copy(variantes = 10)
        assertEquals(72 * 3 to 72 * 10, Practica.avance(tres).second to Practica.avance(diez).second)
        assertEquals("nunca menos de tres ni más de diez", 3 to 10, Practica.grupos(Perfil.MOLDE, 1)[0].ejercicios[0].muestras to Practica.grupos(Perfil.MOLDE, 40)[0].ejercicios[0].muestras)
        // con tres de cinco pide las dos restantes; bajando a tres ya está completa
        val r = perfil(Perfil.MOLDE, mapOf("upper_R" to 3))
        val e = Practica.ejercicio(r, "upper_R")!!
        assertEquals(Avance.Incompleto, Practica.estado(r, e)); assertEquals(2, Practica.faltan(r).first { it.first.clave == "upper_R" }.second)
        assertEquals(Avance.Pendiente, Practica.estado(r, Practica.ejercicio(r, "upper_Z")!!))
        val menos = r.copy(variantes = 3)
        assertEquals(Avance.Completo, Practica.estado(menos, Practica.ejercicio(menos, "upper_R")!!))
        // en cursiva cada muestra conserva su lugar en la palabra al cambiar la cantidad
        fun lugares(n: Int) = Practica.ejercicio(Perfil.CURSIVA, "lower_a", n)!!.posiciones
        assertEquals(lugares(10).take(5), lugares(5)); assertEquals(lugares(5).take(3), lugares(3))
    }

    @Test
    fun laListaParaElPapelDiceSoloLoQueFalta() {
        val casi = perfil(Perfil.MOLDE, Practica.necesarios(perfil(Perfil.MOLDE)).associate { it.clave to 5 } + mapOf("upper_R" to 3, "upper_Z" to 0, "digit_7" to 4))
        assertEquals(listOf("RR ZZZZZ", "7"), paraEscribir(casi))
        assertTrue(paraEscribir(perfil(Perfil.MOLDE)).all { it.length <= 26 })
        assertTrue(paraEscribir(perfil(Perfil.MOLDE, Practica.necesarios(perfil(Perfil.MOLDE)).associate { it.clave to 5 })).isEmpty())
    }

    @Test
    fun cadaSignoTieneSuLugar() {
        assertEquals(listOf("lower_a", "upper_A", "digit_7", "iquestion", "virgulilla_n", "acento_may_e", "dollar"), listOf("a", "A", "7", "¿", "ñ", "É", "$").map { Practica.claveDe(it) })
        assertNull(Practica.claveDe("√"))
    }

    @Test
    fun lasClavesNoSeRepiten() {
        for (e in listOf(Perfil.MOLDE, Perfil.CURSIVA, Perfil.MATE)) {
            val claves = Practica.grupos(e).flatMap { it.ejercicios }.map { it.clave }
            assertEquals(e, claves.size, claves.toSet().size)
            assertTrue(claves.all { it.matches(Regex("[\\p{L}0-9_]+")) })
        }
    }

    @Test
    fun laCursivaPracticaPosicionesUnionesPalabrasYFrases() {
        val g = Practica.grupos(Perfil.CURSIVA).associateBy { it.id }
        assertTrue(g.getValue("minusculas").ejercicios.all { it.posiciones.toSet() == setOf("aislada", "inicial", "media", "final") })
        val textos = (g.getValue("palabras").ejercicios + g.getValue("frases").ejercicios).map { it.signo }
        for (f in listOf("hola", "cómo estás", "buenos días", "mi nombre es", "TypeFlow es mi aplicación")) assertTrue(f, f in textos)
        assertTrue(g.getValue("uniones").ejercicios.size >= 30)
    }

    @Test
    fun lasMatematicasCubrenLoPedido() {
        val claves = Practica.grupos(Perfil.MATE).flatMap { it.ejercicios }.map { it.clave }
        for (k in listOf(
            "plus", "minus", "times", "divide", "equals", "noteq", "lt", "gt", "le", "ge", "pm", "percent", "lparen", "rparen", "lbracket", "rbracket", "lbrace", "rbrace",
            "root", "rule", "exponente", "subindice", "integral", "partial", "prime", "sum", "lim", "infinity", "alpha", "uOmega"
        )) assertTrue(k, k in claves)
        assertTrue(Practica.grupos(Perfil.MATE).flatMap { it.ejercicios }.all { it.muestras == 5 })
    }

    @Test
    fun siempreSigueLoPrimeroQueFalta() {
        val p = perfil(Perfil.MOLDE)
        assertEquals("lower_a", Practica.siguiente(p)?.clave)
        assertEquals("lower_b", Practica.siguiente(p, "lower_a")?.clave)
        // con el final completo da la vuelta y regresa a lo que quedó pendiente
        val casi = perfil(Perfil.MOLDE, Practica.necesarios(p).associate { it.clave to if (it.clave == "lower_c") 2 else 5 })
        assertEquals("lower_c", Practica.siguiente(casi, "exclam")?.clave)
        val completo = perfil(Perfil.MOLDE, Practica.necesarios(p).associate { it.clave to 5 })
        assertNull("los demás signos son opcionales", Practica.siguiente(completo))
        assertEquals("pero practicando uno se sigue con el otro", "rparen", Practica.siguiente(completo, "lparen")?.clave)
    }

    @Test
    fun seBuscaPorClave() {
        assertEquals("√", Practica.ejercicio(Perfil.MATE, "root")?.signo)
        assertNotNull(Practica.ejercicio(Perfil.CURSIVA, "frase_mi_nombre_es"))
        assertNull(Practica.ejercicio(Perfil.MOLDE, "union_al"))
    }
}
