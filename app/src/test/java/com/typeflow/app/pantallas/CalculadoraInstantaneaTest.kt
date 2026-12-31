package com.typeflow.app.pantallas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculadoraInstantaneaTest {
    @Test fun sumaBasicaSeResuelveEnElMismoTexto() {
        assertEquals("2 + 2 = 4", CalculadoraInstantanea.resolver("2 + 2"))
        assertEquals("2 + 2 = 4", CalculadoraInstantanea.resolver("2 + 2="))
    }

    @Test fun respetaPrioridadYParentesis() {
        assertEquals("2 + 3 × 4 = 14", CalculadoraInstantanea.resolver("2 + 3 × 4"))
        assertEquals("(2 + 3) × 4 = 20", CalculadoraInstantanea.resolver("(2 + 3) × 4"))
        assertEquals("2^3 + 1 = 9", CalculadoraInstantanea.resolver("2^3 + 1"))
    }

    @Test fun aceptaSignosUnariosDecimalesYPorcentajes() {
        assertEquals("-2^2 = -4", CalculadoraInstantanea.resolver("-2^2"))
        assertEquals("1,5 + 2.5 = 4", CalculadoraInstantanea.resolver("1,5 + 2.5"))
        assertEquals("0.1 + 0.2 = 0.3", CalculadoraInstantanea.resolver("0.1 + 0.2"))
        assertEquals("20% × 50 = 10", CalculadoraInstantanea.resolver("20% × 50"))
    }

    @Test fun noInventaResultadosParaOperacionesIncompletasOInvalidas() {
        assertNull(CalculadoraInstantanea.resolver("2"))
        assertNull(CalculadoraInstantanea.resolver("2 +"))
        assertNull(CalculadoraInstantanea.resolver("5 / 0"))
        assertNull(CalculadoraInstantanea.resolver("hola"))
    }
}
