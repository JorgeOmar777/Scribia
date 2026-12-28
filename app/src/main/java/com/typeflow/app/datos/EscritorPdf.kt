package com.typeflow.app.datos

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.Locale

/**
 * PDF con una imagen por página. Mete el JPEG de cada hoja tal cual, sin volver a comprimirlo: pesa
 * varias veces menos que PdfDocument (que guarda los píxeles sueltos) y no pierde calidad.
 */
internal object EscritorPdf {
    private const val ANCHO_PT = 612f          // carta: 8.5 pulgadas

    fun escribir(salida: OutputStream, paginas: List<File>, titulo: String) {
        require(paginas.isNotEmpty()) { "El documento no tiene páginas." }
        val pos = ArrayList<Long>()
        var n = 0L
        fun poner(b: ByteArray) { salida.write(b); n += b.size }
        fun poner(s: String) = poner(s.toByteArray(Charsets.ISO_8859_1))
        fun objeto(i: Int, cuerpo: () -> Unit) {
            while (pos.size <= i) pos.add(0)
            pos[i] = n
            poner("$i 0 obj\n"); cuerpo(); poner("\nendobj\n")
        }
        poner("%PDF-1.5\n%\u00e2\u00e3\u00cf\u00d3\n")
        // 1 catálogo, 2 páginas, 3 información; después, tres objetos por hoja
        objeto(1) { poner("<< /Type /Catalog /Pages 2 0 R >>") }
        objeto(2) { poner("<< /Type /Pages /Count ${paginas.size} /Kids [${paginas.indices.joinToString(" ") { "${4 + it * 3} 0 R" }}] >>") }
        objeto(3) { poner("<< /Title "); poner(cadena(titulo)); poner(" /Producer (TypeFlow) >>") }
        paginas.forEachIndexed { i, f ->
            val jpg = f.readBytes()
            val (w, h) = tamanoJpeg(jpg)
            val alto = ANCHO_PT * h / w
            val media = String.format(Locale.US, "%.2f %.2f", ANCHO_PT, alto)
            val k = 4 + i * 3
            objeto(k) { poner("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $media] /Resources << /XObject << /Im0 ${k + 2} 0 R >> >> /Contents ${k + 1} 0 R >>") }
            val dibujo = String.format(Locale.US, "q %.2f 0 0 %.2f 0 0 cm /Im0 Do Q", ANCHO_PT, alto)
            objeto(k + 1) { poner("<< /Length ${dibujo.length} >>\nstream\n$dibujo\nendstream") }
            objeto(k + 2) {
                poner("<< /Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpg.size} >>\nstream\n")
                poner(jpg)
                poner("\nendstream")
            }
        }
        val xref = n
        poner("xref\n0 ${pos.size}\n0000000000 65535 f \n")
        for (i in 1 until pos.size) poner(String.format(Locale.US, "%010d 00000 n \n", pos[i]))
        poner("trailer\n<< /Size ${pos.size} /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xref\n%%EOF\n")
        salida.flush()
    }

    /** Texto PDF en UTF-16, para que los acentos del título se lean bien. */
    private fun cadena(s: String): ByteArray {
        val o = ByteArrayOutputStream()
        o.write('('.code)
        for (b in byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + s.toByteArray(Charsets.UTF_16BE)) {
            if (b.toInt() == '('.code || b.toInt() == ')'.code || b.toInt() == '\\'.code) o.write('\\'.code)
            o.write(b.toInt())
        }
        o.write(')'.code)
        return o.toByteArray()
    }

    /** Ancho y alto leídos del encabezado del JPEG. */
    fun tamanoJpeg(b: ByteArray): Pair<Int, Int> {
        fun u8(i: Int) = b[i].toInt() and 0xFF
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        require(b.size > 4 && u8(0) == 0xFF && u8(1) == 0xD8) { "La página no es una imagen JPEG." }
        var i = 2
        while (i + 9 < b.size) {
            if (u8(i) != 0xFF) { i++; continue }
            val m = u8(i + 1)
            if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return u16(i + 7) to u16(i + 5)
            i += if (m == 0xFF) 1 else 2 + u16(i + 2)
        }
        error("La página no tiene un tamaño válido.")
    }
}
