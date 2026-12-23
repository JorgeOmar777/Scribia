package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ScribiaPaperRegionTest {
    private fun gray(v: Int) = (0xff shl 24) or (v shl 16) or (v shl 8) or v

    /** Mesa oscura (30), hoja clara (220) con tinta (80) y, opcionalmente, una tarjeta clara aparte. */
    private fun photo(width: Int, height: Int, withCard: Boolean): IntArray {
        val random = Random(7)
        val px = IntArray(width * height) { gray(30 + random.nextInt(8)) }
        for (y in height * 20 / 100 until height * 95 / 100) for (x in width * 12 / 100 until width * 88 / 100) {
            px[y * width + x] = gray(215 + random.nextInt(10))
            if (random.nextInt(100) < 18) px[y * width + x] = gray(80) // tinta
        }
        if (withCard) {
            for (y in 2 until height * 12 / 100) for (x in 2 until width * 30 / 100) px[y * width + x] = gray(200)
        }
        return px
    }

    @Test
    fun findsTheSheetAndIgnoresACardNextToIt() {
        val w = 100
        val h = 130
        val region = ScribiaPaperRegion.detect(photo(w, h, withCard = true), w, h)
        assertNotNull(region)
        val onSheet = region!!.coverage(floatArrayOf(0.3f, 0.7f, 0.7f, 0.3f), floatArrayOf(0.5f, 0.5f, 0.55f, 0.55f))
        assertEquals(1f, onSheet, 0.001f)
        val onCard = region.coverage(floatArrayOf(0.02f, 0.25f, 0.25f, 0.02f), floatArrayOf(0.03f, 0.03f, 0.09f, 0.09f))
        assertTrue("la tarjeta debería quedar fuera: $onCard", onCard < 0.1f)
    }

    @Test
    fun inkInsideTheSheetDoesNotCreateHoles() {
        val w = 100
        val h = 130
        val region = ScribiaPaperRegion.detect(photo(w, h, withCard = false), w, h)!!
        for (y in listOf(0.3f, 0.5f, 0.8f)) for (x in listOf(0.2f, 0.5f, 0.8f)) {
            assertTrue("($x, $y) debería ser hoja", region.contains(x, y))
        }
        assertTrue(!region.contains(0.02f, 0.02f))
    }

    @Test
    fun givesNothingWhenTheSheetFillsThePhoto() {
        val w = 80
        val h = 100
        val random = Random(3)
        val px = IntArray(w * h) { gray(200 + random.nextInt(20)) }
        assertNull(ScribiaPaperRegion.detect(px, w, h))
    }

    @Test
    fun givesNothingWhenThereIsNoClearSheet() {
        val w = 80
        val h = 100
        val px = IntArray(w * h) { gray(25) }
        for (y in 5 until 12) for (x in 5 until 20) px[y * w + x] = gray(230)
        assertNull(ScribiaPaperRegion.detect(px, w, h))
    }

    @Test
    fun aBoxWithNoPointsIsKept() {
        val region = ScribiaPaperRegion.detect(photo(100, 130, true), 100, 130)!!
        assertEquals(1f, region.coverage(FloatArray(0), FloatArray(0)), 0f)
    }
}
