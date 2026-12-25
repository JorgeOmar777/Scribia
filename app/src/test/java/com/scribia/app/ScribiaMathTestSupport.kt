package com.scribia.app

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Ayudas comunes de las pruebas del lector de cálculo (archivos del módulo y distancia entre textos). */
internal object ScribiaMathTestSupport {
    /** Los tests de Gradle corren con el módulo `app/` como carpeta de trabajo; se acepta también la raíz del repo. */
    fun moduleFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        val fromRoot = File("app/$path")
        check(fromRoot.exists()) { "No se encontró $path (ni app/$path)" }
        return fromRoot
    }

    fun loadNet(): ScribiaGlyphNet = moduleFile("src/main/assets/math/glyphnet.bin").inputStream().use { ScribiaGlyphNet.load(it) }

    fun resource(name: String): BufferedImage {
        val stream = ScribiaMathTestSupport::class.java.getResourceAsStream("/math/$name") ?: error("Falta el recurso de prueba $name")
        return stream.use { ImageIO.read(it) }
    }

    fun pixels(img: BufferedImage): IntArray {
        val px = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return px
    }

    fun gray(v: Int): Int = (0xff shl 24) or (v shl 16) or (v shl 8) or v

    /** Distancia de edición (Levenshtein) entre dos textos: cuántos caracteres hay que cambiar para igualarlos. */
    fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
