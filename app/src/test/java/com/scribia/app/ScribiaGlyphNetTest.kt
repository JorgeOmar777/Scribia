package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

class ScribiaGlyphNetTest {
    private val net = ScribiaMathTestSupport.loadNet()

    @Test
    fun loadsEveryClassTheReaderNeeds() {
        for (c in listOf("0", "5", "9", "x", "y", "d", "+", "-", "=", "(", ")", "'", "√", "∫", "π", "#")) {
            assertTrue("falta la clase $c", c in net.classes)
        }
        assertEquals(net.classes.size, net.classCount)
        assertEquals(net.classes.size, net.classes.toSet().size)
    }

    @Test
    fun probabilitiesAddUpToOne() {
        val w = 12
        val h = 30
        val mask = BooleanArray(w * h) { it % w in 4..7 } // una barra vertical
        val p = net.predict(mask, w, h)
        assertEquals(net.classCount, p.size)
        assertEquals(1f, p.sum(), 0.001f)
        assertTrue(p.all { it >= 0f })
    }

    @Test
    fun aVerticalBarIsAOneOrAStroke() {
        val w = 10
        val h = 40
        val mask = BooleanArray(w * h) { it % w in 3..6 }
        val p = net.predict(mask, w, h)
        val best = net.classes[p.indices.maxByOrNull { p[it] }!!]
        assertTrue("una barra vertical no debería leerse como '$best'", best in listOf("1", "l", "|", "'", "i", "#"))
    }

    @Test
    fun emptyInputDoesNotCrash() {
        val p = net.predict(BooleanArray(0), 0, 0)
        assertEquals(1f, p.sum(), 0.001f)
        val q = net.predict(BooleanArray(25), 5, 5)
        assertEquals(1f, q.sum(), 0.001f)
    }

    @Test
    fun recognisesMostOfTheAppsOwnHandwritingTemplates() {
        val slugs = mapOf(
            "digit_0" to "0", "digit_1" to "1", "digit_2" to "2", "digit_3" to "3", "digit_4" to "4", "digit_5" to "5",
            "digit_6" to "6", "digit_7" to "7", "digit_8" to "8", "digit_9" to "9",
            "lower_x" to "x", "lower_y" to "y", "lower_a" to "a", "lower_n" to "n", "lower_d" to "d",
            "plus" to "+", "minus" to "-", "equals" to "=", "lparen" to "(", "rparen" to ")",
            "times" to "×", "divide" to "÷", "check" to "√", "integral" to "∫", "pi" to "π",
        )
        var total = 0
        var ok = 0
        val wrong = ArrayList<String>()
        for (font in listOf("Ian", "Jorge")) {
            for ((slug, cls) in slugs) {
                val dir = ScribiaMathTestSupport.moduleFile("src/main/python/tipografias/$font/glyphs/$slug")
                for (png in dir.listFiles { f -> f.name.endsWith(".png") }!!.sortedBy { it.name }) {
                    val img = ImageIO.read(png) ?: continue
                    val w = img.width
                    val h = img.height
                    val mask = BooleanArray(w * h) { (img.getRGB(it % w, it / w) and 0xff) > 76 }
                    // recorte ajustado a la tinta, como lo entrega el lector de páginas
                    var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
                    for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
                        if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                    }
                    if (x1 < 0) continue
                    val tw = x1 - x0 + 1
                    val th = y1 - y0 + 1
                    val tight = BooleanArray(tw * th) { mask[(y0 + it / tw) * w + (x0 + it % tw)] }
                    val p = net.predict(tight, tw, th)
                    val best = net.classes[p.indices.maxByOrNull { p[it] }!!]
                    total++
                    if (best == cls) ok++ else wrong.add("$font/$slug->$best")
                }
            }
        }
        assertTrue("no se encontraron plantillas", total > 100)
        val acc = ok.toDouble() / total
        assertTrue("exactitud con las plantillas ${"%.3f".format(acc)} ($ok/$total); fallos: ${wrong.take(12)}", acc >= 0.9)
    }

    @Test
    fun aBrokenFileIsRejected() {
        try {
            ScribiaGlyphNet.load(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
            fail("debería rechazar un archivo que no es de pesos")
        } catch (expected: Exception) {
            // bien: ni se carga ni se queda a medias
        }
    }
}
