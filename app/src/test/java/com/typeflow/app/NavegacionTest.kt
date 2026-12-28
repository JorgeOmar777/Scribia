package com.typeflow.app

import androidx.compose.runtime.mutableStateListOf
import com.typeflow.app.ui.Destino
import com.typeflow.app.ui.Navegador
import com.typeflow.app.ui.Pantalla
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavegacionTest {
    private fun nuevo() = Navegador(mutableStateListOf(Destino(Pantalla.Inicio)))

    @Test
    fun cadaEntradaANuevoTextoEsOtra() {
        val n = nuevo()
        n.ir(Pantalla.CrearTexto)
        val primera = n.actual.clave
        n.atras()
        n.ir(Pantalla.CrearTexto)
        assertNotEquals("si fuera la misma, conservaría lo escrito antes", primera, n.actual.clave)
        val tamano = n.pila.size
        n.ir(Pantalla.CrearTexto)
        assertEquals("pulsar dos veces no abre dos pantallas", tamano, n.pila.size)
    }

    @Test
    fun lasPestanasSeEncuentranComoSeDejaron() {
        val n = nuevo()
        n.ir(Pantalla.Trabajos)
        val clave = n.actual.clave
        n.ir(Pantalla.Ajustes)
        n.ir(Pantalla.Trabajos)
        assertEquals(clave, n.actual.clave)
        assertEquals("debajo de una pestaña siempre está Inicio", listOf(Pantalla.Inicio, Pantalla.Trabajos), n.pila.map { it.pantalla })
        assertTrue(n.atras())
        assertFalse("en Inicio, atrás sale de la app", n.atras())
    }

    @Test
    fun alTerminarDeGenerarNoSeVuelveAlCampo() {
        val n = nuevo()
        n.ir(Pantalla.CrearTexto)
        n.reemplazar(Pantalla.Documento, "7")
        n.ir(Pantalla.Editor, "7", "0")
        n.atras()
        assertEquals(Pantalla.Documento, n.actual.pantalla)
        n.atras()
        assertEquals(Pantalla.Inicio, n.actual.pantalla)
    }
}
