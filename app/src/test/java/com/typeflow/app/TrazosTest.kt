package com.typeflow.app

import com.typeflow.app.lienzo.Caja
import com.typeflow.app.lienzo.DisenoRespuesta
import com.typeflow.app.lienzo.HojaPractica
import com.typeflow.app.lienzo.Medidas
import com.typeflow.app.lienzo.Muestra
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.lienzo.cajaDe
import com.typeflow.app.lienzo.esMuestraValida
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun linea(vararg xy: Pair<Float, Float>, presion: Float = -1f): Trazo {
    val pasos = xy.toList().zipWithNext().flatMap { (a, b) -> (0 until 10).map { k -> (a.first + (b.first - a.first) * k / 10f) to (a.second + (b.second - a.second) * k / 10f) } } + xy.last()
    return Trazo(FloatArray(pasos.size * 4) { i -> when (i % 4) { 0 -> pasos[i / 4].first; 1 -> pasos[i / 4].second; 2 -> presion; else -> (i / 4) * 8f } })
}

class TrazosTest {
    @Test
    fun laMuestraVuelveIgualDelArchivo() {
        val m = Muestra("k1", listOf(linea(0f to -1f, 0.5f to 0f, 1f to -1f, presion = 0.4f), linea(0.2f to -0.5f, 0.8f to -0.5f)), "media", "a", true, 1234L)
        val v = Muestra.deJson(m.aJson())
        assertEquals("k1", v.id); assertEquals("media", v.pos); assertTrue(v.lapiz); assertEquals(1234L, v.hecha)
        assertEquals(2, v.trazos.size)
        for (i in m.trazos.indices) assertArrayEquals(m.trazos[i].datos, v.trazos[i].datos, 6e-4f)
    }

    @Test
    fun cadaMuestraRegistraDeDondeADondeVa() {
        // una «v» inclinada: baja a la derecha y vuelve a subir
        val d = Medidas.de(listOf(linea(0f to -1f, 0.5f to 0f, 1f to -1.2f)))
        assertEquals(0f, d.inicio.first, 1e-3f); assertEquals(-1f, d.inicio.second, 1e-3f)
        assertEquals(1f, d.fin.first, 1e-3f); assertEquals(-1.2f, d.fin.second, 1e-3f)
        assertTrue("entra bajando", d.anguloEntrada < -45f)
        assertTrue("sale subiendo", d.anguloSalida > 45f)
        assertEquals(1.2f, d.alto, 1e-3f); assertEquals(1f, d.ancho, 1e-3f); assertEquals(1.2f, d.sobreBase, 1e-3f); assertEquals(0f, d.bajoBase, 1e-3f)
        assertTrue(d.direccion.startsWith("S") && d.direccion.endsWith("NE"))
        val o = d.aJson()
        for (k in listOf("inicio", "fin", "entrada", "salida", "alto", "ancho", "proporcion", "inclinacion", "direccion", "largo", "trazos")) assertTrue(k, o.has(k))
    }

    @Test
    fun laInclinacionTieneSigno() {
        assertTrue(Medidas.de(listOf(linea(0.4f to -1.9f, 0f to 0f))).inclinacion > 8f)
        assertTrue(Medidas.de(listOf(linea(0f to -1.9f, 0.4f to 0f))).inclinacion < -8f)
        assertEquals(0f, Medidas.de(listOf(linea(0f to -1.9f, 0f to 0f))).inclinacion, 0.5f)
    }

    @Test
    fun unToqueAccidentalNoEsUnaLetra() {
        assertFalse(esMuestraValida(emptyList(), false))
        assertFalse(esMuestraValida(listOf(linea(0f to 0f, 0.02f to 0f)), false))
        assertTrue("un punto sí es un toque", esMuestraValida(listOf(linea(0f to 0f, 0.02f to 0f)), true))
        assertTrue(esMuestraValida(listOf(linea(0f to -1f, 0f to 0f)), false))
    }

    @Test
    fun laLetraSeGuardaEnUnidadesDeGuia() {
        val h = HojaPractica.paraSigno(0.9f, 900f, 700f, 300f)
        val t = linea(0f to -1f, 0.9f to 0f)
        assertArrayEquals(t.datos, h.aGuia(h.aLienzo(t)).datos, 2e-3f)
        val c = cajaDe(listOf(h.aLienzo(t)))!!
        assertTrue("cabe en la hoja", c.x0 > 0 && c.x1 < 900 && c.y0 > 0 && c.y1 < 700)
        assertEquals("centrada", 450f, (c.x0 + c.x1) / 2, 1f)
    }

    @Test
    fun unaFraseSeReparteEnRenglonesYSeGuardaSeguida() {
        val anchos = listOf(8f, 2f, 1.5f, 9f)              // «TypeFlow es mi aplicación»
        val h = HojaPractica.paraTexto(anchos, 1000f, 1100f, 300f)
        assertTrue("en un teléfono necesita varios renglones", h.filas.size in 2..4)
        // más grande que si fuera en uno solo
        assertTrue(h.xh > 900f / (anchos.sum() + 3 * HojaPractica.ENTRE_PALABRAS))
        var x = 0f
        val bases = mutableListOf<Float>()
        for (a in anchos) {
            val t = linea(x + 0.1f to -1f, x + a - 0.1f to -0.1f)
            val px = h.aLienzo(t)
            val c = cajaDe(listOf(px))!!
            assertTrue("no se sale", c.x0 >= 0 && c.x1 <= 1000 && c.y0 >= 0 && c.y1 <= 1100)
            assertArrayEquals("vuelve a su lugar en la frase", t.datos, h.aGuia(px).datos, 4e-3f)
            bases += c.y1
            x += a + HojaPractica.ENTRE_PALABRAS
        }
        assertTrue("las palabras bajan de renglón en orden", bases.zipWithNext().all { (a, b) -> b >= a - 1f })
    }

    @Test
    fun elDisenoDeLaRespuestaSeMideContraElEjemplo() {
        val n = DisenoRespuesta.normalizar(listOf(linea(100f to 200f, 300f to 260f)), Caja(100f, 200f, 300f, 260f))[0]
        assertEquals(0f, n.x(0), 1e-4f); assertEquals(0f, n.y(0), 1e-4f); assertEquals(1f, n.x(n.n - 1), 1e-4f); assertEquals(1f, n.y(n.n - 1), 1e-4f)
    }
}
