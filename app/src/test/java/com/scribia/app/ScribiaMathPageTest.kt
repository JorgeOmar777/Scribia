package com.scribia.app

import com.scribia.app.ScribiaMathTestSupport.gray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribiaMathPageTest {
    private val w = 420
    private val h = 260

    /** Hoja clara con cuadrícula tenue (como un cuaderno) donde se pintan trazos oscuros. */
    private fun sheet(paint: (IntArray) -> Unit): IntArray {
        val px = IntArray(w * h) { gray(236) }
        for (y in 0 until h step 24) for (x in 0 until w) px[y * w + x] = gray(204)
        for (x in 0 until w step 24) for (y in 0 until h) px[y * w + x] = gray(204)
        paint(px)
        return px
    }

    /** Trazo grueso (relleno): sirve para rayas y cruces, que son delgadas como el bolígrafo de verdad. */
    private fun block(px: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 28) {
        for (y in y0 until y1) for (x in x0 until x1) px[y * w + x] = gray(v)
    }

    /** Un "símbolo": contorno de 4 px de grosor (un relleno ancho no se parece a un trazo y el fondo lo absorbería). */
    private fun glyph(px: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 28) {
        for (y in y0 until y1) for (x in x0 until x1) {
            if (x < x0 + 4 || x >= x1 - 4 || y < y0 + 4 || y >= y1 - 4) px[y * w + x] = gray(v)
        }
    }

    @Test
    fun aFaintGridIsNotInk() {
        val px = sheet {
            glyph(it, 40, 100, 56, 134)
            glyph(it, 90, 100, 106, 134)
            glyph(it, 140, 100, 156, 134)
            glyph(it, 190, 100, 206, 134)
        }
        val page = ScribiaMathPageBuilder.build(px, w, h)
        assertNotNull(page)
        assertEquals(4, page!!.symbols.size)
        assertEquals(0, page.bars.size)
    }

    @Test
    fun aFractionBarIsKeptApartFromItsDigits() {
        val px = sheet {
            glyph(it, 40, 100, 56, 134)
            glyph(it, 90, 100, 106, 134)
            glyph(it, 150, 100, 166, 134)
            // 1/2: cifras arriba y abajo de una raya larga y delgada
            glyph(it, 250, 40, 266, 74)
            block(it, 215, 86, 305, 91)
            glyph(it, 250, 103, 266, 137)
        }
        val page = ScribiaMathPageBuilder.build(px, w, h)!!
        assertEquals(1, page.bars.size)
        assertEquals(5, page.symbols.size)
        val bar = page.bars[0]
        assertTrue(bar.width >= 80)
    }

    @Test
    fun theTwoStrokesOfAnEqualsSignBecomeOneSymbol() {
        val px = sheet {
            glyph(it, 40, 100, 56, 134)
            glyph(it, 90, 100, 106, 134)
            glyph(it, 150, 100, 166, 134)
            block(it, 220, 108, 258, 114)
            block(it, 220, 124, 258, 130)
        }
        val page = ScribiaMathPageBuilder.build(px, w, h)!!
        assertEquals(4, page.symbols.size)
    }

    @Test
    fun aPlusSignIsNotAFractionBar() {
        val px = sheet {
            glyph(it, 40, 100, 56, 134)
            glyph(it, 90, 100, 106, 134)
            glyph(it, 150, 100, 166, 134)
            // un "+" grande: ambos trazos son largos
            block(it, 220, 100, 262, 106)
            block(it, 238, 82, 244, 124)
        }
        val page = ScribiaMathPageBuilder.build(px, w, h)!!
        assertEquals(0, page.bars.size)
        assertEquals(4, page.symbols.size)
    }

    @Test
    fun tooSmallAndEmptyImagesGiveNothing() {
        assertNull(ScribiaMathPageBuilder.build(IntArray(100), 10, 10))
        val blank = IntArray(w * h) { gray(240) }
        val page = ScribiaMathPageBuilder.build(blank, w, h)
        assertTrue(page == null || page.symbols.isEmpty())
    }

    @Test
    fun readingByRowsGivesTheSameAsReadingAnArray() {
        val px = sheet {
            glyph(it, 40, 100, 56, 134)
            glyph(it, 90, 100, 106, 134)
            glyph(it, 250, 40, 266, 74)
            block(it, 215, 86, 305, 91)
            glyph(it, 250, 103, 266, 137)
        }
        val a = ScribiaMathPageBuilder.build(px, w, h)!!
        val byRows = object : MathPixels {
            override val width = w
            override val height = h
            override fun row(y: Int, out: IntArray) = System.arraycopy(px, y * w, out, 0, w)
        }
        val b = ScribiaMathPageBuilder.build(byRows)!!
        assertEquals(a.symbols.size, b.symbols.size)
        assertEquals(a.bars.size, b.bars.size)
    }

    @Test
    fun aLargePhotoIsShrunkToTheWorkingSize() {
        val bigW = 2400
        val bigH = 1800
        val px = IntArray(bigW * bigH) { gray(235) }
        for (k in 0 until 6) for (y in 900 until 980) for (x in 300 + k * 300 until 340 + k * 300) {
            if (x < 308 + k * 300 || x >= 332 + k * 300 || y < 908 || y >= 972) px[y * bigW + x] = gray(25)
        }
        val page = ScribiaMathPageBuilder.build(px, bigW, bigH)!!
        assertTrue(maxOf(page.width, page.height) <= 1800)
        assertEquals(6, page.symbols.size)
    }
}
