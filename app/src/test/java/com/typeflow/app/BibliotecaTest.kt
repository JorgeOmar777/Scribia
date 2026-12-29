package com.typeflow.app

import com.typeflow.app.datos.Arbol
import com.typeflow.app.datos.Biblioteca
import com.typeflow.app.datos.Borrador
import com.typeflow.app.datos.Caida
import com.typeflow.app.datos.Carpeta
import com.typeflow.app.datos.Colores
import com.typeflow.app.datos.Cosa
import com.typeflow.app.datos.Historial
import com.typeflow.app.datos.Orden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BibliotecaTest {
    private fun carpeta(id: Long, nombre: String, padre: Long = 0, orden: Long = 0, creada: Long = id) = Carpeta(id, nombre, padre, orden = orden, creada = creada, modificada = creada)

    private val arbol = listOf(
        carpeta(1, "Universidad"), carpeta(2, "Matemáticas", 1), carpeta(3, "Cálculo", 2), carpeta(4, "Álgebra", 2), carpeta(5, "Historia", 1), carpeta(6, "Recetas")
    )

    @Test
    fun elArbolSeRecorreYNoAdmiteVueltas() {
        assertEquals(listOf("Universidad", "Matemáticas", "Cálculo"), Arbol.ruta(arbol, 3).map { it.nombre })
        assertEquals(setOf(2L, 3L, 4L, 5L), Arbol.dentro(arbol, 1))
        assertFalse("una carpeta dentro de sí misma", Arbol.puedeMover(arbol, 1, 1))
        assertFalse("ni dentro de lo que contiene", Arbol.puedeMover(arbol, 1, 3))
        assertTrue(Arbol.puedeMover(arbol, 3, 6)); assertTrue(Arbol.puedeMover(arbol, 2, 0))
        // un dato dañado (dos carpetas que se contienen) no deja la app dando vueltas
        val roto = listOf(carpeta(1, "A", 2), carpeta(2, "B", 1))
        assertEquals(2, Arbol.ruta(roto, 1).size); assertEquals(setOf(2L), Arbol.dentro(roto, 1))
    }

    @Test
    fun elOrdenEsElQuePideLaPersona() {
        fun nombres(l: List<Carpeta>, o: Orden) = Arbol.ordenar(l.map { Cosa.DeCarpeta(it) }, o).map { it.nombre }
        val l = listOf(carpeta(1, "Tema 10", orden = 2), carpeta(2, "tema 2", orden = 1), carpeta(3, "Álgebra", orden = 3), carpeta(4, "Zoología"))
        assertEquals("sin distinguir acentos ni mayúsculas, y con los números como números", listOf("Álgebra", "tema 2", "Tema 10", "Zoología"), nombres(l, Orden.Nombre))
        assertEquals(listOf("Zoología", "Álgebra", "tema 2", "Tema 10"), nombres(l, Orden.Creado))
        assertEquals("lo que nunca se acomodó queda arriba", listOf("Zoología", "tema 2", "Tema 10", "Álgebra"), nombres(l, Orden.Mio))
    }

    @Test
    fun moverDentroDeUnaLista() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), Arbol.mover(l, 0, 3)); assertEquals(listOf("d", "a", "b", "c"), Arbol.mover(l, 3, 0)); assertEquals(l, Arbol.mover(l, 1, 1))
        assertEquals("Cálculo 3", Biblioteca.nombreLibre("Cálculo", listOf("cálculo", "Cálculo 2", "Historia")))
    }

    @Test
    fun dondeCaeLoQueSeArrastra() {
        val cs = arbol.map { Cosa.DeCarpeta(it) }
        fun hoja(id: Long) = Cosa.DeTrabajo(com.typeflow.app.datos.Trabajo(id, "Hoja $id", "texto", "", "", "", "", "", "", "", "", 1, "c$id", id, id))
        val uni = cs[0]; val rec = cs[5]
        assertEquals("en medio de una carpeta, dentro", Caida.Dentro(6), Caida.sobre(listOf(uni), rec, 0.5f, arbol, false))
        assertEquals("en su orilla, a un lado", Caida.Junto("c6", false), Caida.sobre(listOf(uni), rec, 0.08f, arbol, false)); assertEquals(Caida.Junto("c6", true), Caida.sobre(listOf(uni), rec, 0.93f, arbol, false))
        assertEquals("una hoja entra a la carpeta en cualquier parte", Caida.Dentro(1), Caida.sobre(listOf(hoja(9)), uni, 0.05f, arbol, false))
        assertEquals("una carpeta no entra en lo que ella contiene", Caida.Junto("c3", false), Caida.sobre(listOf(uni), cs[2], 0.4f, arbol, false))
        assertEquals("en una búsqueda no hay orden que cambiar", Caida.Nada, Caida.sobre(listOf(hoja(9)), hoja(8), 0.1f, arbol, true))
        assertEquals("sobre sí misma no pasa nada", Caida.Nada, Caida.sobre(listOf(uni), uni, 0.5f, arbol, false))
        val v = listOf(rec, uni, hoja(1), hoja(2), hoja(3))
        fun claves(l: List<Cosa>?) = l?.map { it.clave }
        assertEquals(listOf("c1", "c6", "t1", "t2", "t3"), claves(Caida.acomodar(v, listOf(uni), Caida.Junto("c6", false))))
        assertEquals("varias a la vez conservan su orden", listOf("c6", "c1", "t2", "t1", "t3"), claves(Caida.acomodar(v, listOf(hoja(1), hoja(3)), Caida.Junto("t2", true))))
        assertNull("soltar donde ya estaba no cambia nada", Caida.acomodar(v, listOf(uni), Caida.Junto("c6", true)))
    }

    @Test
    fun deshacerYRehacerPorPalabras() {
        var t = 0L
        val h = Historial("", reloj = { t })
        fun teclear(s: String) { for (c in s) { val nuevo = h.actual + c; t += 90; h.cambiar(nuevo, Historial.grupoDe(h.actual, nuevo)) } }
        teclear("hola mundo")
        assertEquals("hola mundo", h.actual)
        assertEquals("hola ", h.deshacer()); assertEquals("hola", h.deshacer()); assertEquals("", h.deshacer()); assertFalse(h.puedeDeshacer)
        h.rehacer(); h.rehacer()
        assertEquals("hola ", h.actual)
        teclear("x")
        assertFalse("escribir después de deshacer olvida lo que se había rehecho", h.puedeRehacer)
        h.cambiar("")                                    // vaciar de golpe es un paso y se puede deshacer
        assertEquals("hola x", h.deshacer())
        t += 10_000
        teclear("y")                                     // después de una pausa empieza otro paso
        assertEquals("hola x", h.deshacer())
    }

    @Test
    fun loBorradoNoReapareceEnElBorrador() {
        var guardado = "algo de la vez pasada"
        fun abrir() = Borrador({ guardado }, { guardado = it })
        abrir().run { cambio(""); assertEquals("abrir y salir sin tocar nada conserva lo pendiente", "algo de la vez pasada", guardado) }
        abrir().run {
            assertEquals("algo de la vez pasada", recuperar())
            cambio("algo")
            assertEquals("algo", guardado)
            cambio("")                                   // la persona lo borra todo
        }
        assertEquals("", guardado); assertEquals("", abrir().pendiente)
        guardado = "otra vez"
        abrir().run { recuperar(); cambio("") }          // recuperar y vaciar enseguida, antes de la primera pausa
        assertEquals("", guardado)
        abrir().run { cambio("tarea"); terminar(); cambio("tarea") }
        assertEquals("lo que ya es un documento no queda como borrador", "", guardado)
        abrir().run { cambio("otra cosa") }
        abrir().descartar()
        assertEquals("", guardado)
    }

    @Test
    fun losColoresTienenNombreYCodigo() {
        assertEquals("1D8F6E", Colores.normalizar(" #1d8f6e ")); assertEquals("AABBCC", Colores.normalizar("abc")); assertNull(Colores.normalizar("12")); assertNull(Colores.normalizar("zzzzzz"))
        assertEquals("Verde azulado", Colores.nombrar("1D8F8E")); assertEquals("Rojo", Colores.nombrar("D32020")); assertEquals("Negro suave", Colores.nombrar("141414")); assertEquals("Azul claro", Colores.nombrar("A9BEFF"))
    }
}
