package com.typeflow.app

import com.typeflow.app.datos.Perfil
import com.typeflow.app.pantallas.Practica
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticaTest {
    private fun perfil(estilo: String, conteos: Map<String, Int> = emptyMap()) = Perfil("x", "x", estilo, 0, 0, conteos = conteos)

    @Test
    fun elMoldePideDoscientasSesentaMuestras() {
        assertEquals(0 to 260, Practica.avance(perfil(Perfil.MOLDE)))
        val letras = Practica.grupos(Perfil.MOLDE).take(2).flatMap { it.ejercicios }
        assertEquals(52, letras.size)
        assertEquals(('a'..'z').map { "lower_$it" } + ('A'..'Z').map { "upper_$it" }, letras.map { it.clave })
        assertTrue(letras.all { it.muestras == 5 })
        val todo = letras.associate { it.clave to 5 }
        assertEquals(260 to 260, Practica.avance(perfil(Perfil.MOLDE, todo)))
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
        val casi = perfil(Perfil.MOLDE, Practica.grupos(Perfil.MOLDE).take(2).flatMap { it.ejercicios }.associate { it.clave to if (it.clave == "lower_c") 2 else 5 })
        assertEquals("lower_c", Practica.siguiente(casi, "upper_Z")?.clave)
        val completo = perfil(Perfil.MOLDE, Practica.grupos(Perfil.MOLDE).take(2).flatMap { it.ejercicios }.associate { it.clave to 5 })
        assertNull("los números no son obligatorios", Practica.siguiente(completo))
        assertEquals("pero practicando uno se sigue con el otro", "digit_1", Practica.siguiente(completo, "digit_0")?.clave)
    }

    @Test
    fun seBuscaPorClave() {
        assertEquals("√", Practica.ejercicio(Perfil.MATE, "root")?.signo)
        assertNotNull(Practica.ejercicio(Perfil.CURSIVA, "frase_mi_nombre_es"))
        assertNull(Practica.ejercicio(Perfil.MOLDE, "union_al"))
    }
}
