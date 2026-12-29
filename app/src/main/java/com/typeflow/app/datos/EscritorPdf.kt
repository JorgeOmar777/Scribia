package com.typeflow.app.datos

import java.io.OutputStream
import java.util.Locale

/** Una palabra y el lugar que ocupa en su página, en fracciones de 0 a 1 del ancho y del alto. */
internal class PalabraEnPagina(val texto: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float)

/** Una página lista para el PDF: su imagen JPEG, lo que mide en puntos (72 por pulgada) y lo que dice. */
internal class PaginaPdf(val jpg: ByteArray, val ancho: Float, val alto: Float, val palabras: List<PalabraEnPagina> = emptyList())

/**
 * PDF con una imagen por página. Mete el JPEG de cada hoja tal cual, sin volver a comprimirlo: pesa varias veces menos
 * que PdfDocument (que guarda los píxeles sueltos) y no pierde calidad. Encima va, invisible, lo que dice cada palabra:
 * así un documento escrito a mano se puede buscar y copiar.
 */
internal object EscritorPdf {
    /** Las páginas se piden de una en una, para no tenerlas todas en la memoria. */
    fun escribir(salida: OutputStream, cuantas: Int, titulo: String, pagina: (Int) -> PaginaPdf) {
        require(cuantas > 0) { "El documento no tiene páginas." }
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
        // 1 catálogo, 2 páginas, 3 información, 4 letra del texto invisible; después, tres objetos por hoja
        objeto(1) { poner("<< /Type /Catalog /Pages 2 0 R /Lang (es) >>") }
        objeto(2) { poner("<< /Type /Pages /Count $cuantas /Kids [${(0 until cuantas).joinToString(" ") { "${5 + it * 3} 0 R" }}] >>") }
        objeto(3) { poner("<< /Title "); poner(cadena(titulo)); poner(" /Producer (TypeFlow) >>") }
        objeto(4) { poner("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>") }
        for (i in 0 until cuantas) {
            val p = pagina(i)
            val (w, h) = tamanoJpeg(p.jpg)
            val k = 5 + i * 3
            objeto(k) { poner("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(p.ancho)} ${num(p.alto)}] /Resources << /XObject << /Im0 ${k + 2} 0 R >> /Font << /F1 4 0 R >> >> /Contents ${k + 1} 0 R >>") }
            val dibujo = ("q ${num(p.ancho)} 0 0 ${num(p.alto)} 0 0 cm /Im0 Do Q\n" + texto(p)).toByteArray(Charsets.ISO_8859_1)
            objeto(k + 1) { poner("<< /Length ${dibujo.size} >>\nstream\n"); poner(dibujo); poner("\nendstream") }
            objeto(k + 2) {
                poner("<< /Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpg.size} >>\nstream\n")
                poner(p.jpg)
                poner("\nendstream")
            }
        }
        val xref = n
        poner("xref\n0 ${pos.size}\n0000000000 65535 f \n")
        for (i in 1 until pos.size) poner(String.format(Locale.US, "%010d 00000 n \n", pos[i]))
        poner("trailer\n<< /Size ${pos.size} /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xref\n%%EOF\n")
        salida.flush()
    }

    private fun num(v: Float) = String.format(Locale.US, "%.2f", v)

    /** Las palabras, sin tinta (modo 3) y estiradas para quedar justo encima de lo que se ve. */
    private fun texto(p: PaginaPdf): String {
        if (p.palabras.isEmpty()) return ""
        val s = StringBuilder("BT 3 Tr\n")
        for (t in p.palabras) {
            val b = StringBuilder(); var ancho = 0
            for (c in t.texto) { val k = winAnsi(c); ancho += anchoDe(k); if (k == '('.code || k == ')'.code || k == '\\'.code) b.append('\\'); b.append(k.toChar()) }
            val alto = ((t.y1 - t.y0) * p.alto).coerceIn(2f, 200f); val w = (t.x1 - t.x0) * p.ancho
            if (ancho == 0 || w <= 0) continue
            val cuerpo = alto * 0.9f
            s.append("/F1 ").append(num(cuerpo)).append(" Tf ").append(num((w / (ancho * cuerpo / 1000f) * 100f).coerceIn(5f, 900f))).append(" Tz 1 0 0 1 ")
                .append(num(t.x0 * p.ancho)).append(' ').append(num(p.alto - t.y1 * p.alto + alto * 0.18f)).append(" Tm (").append(b).append(" ) Tj\n")
        }
        return s.append("ET").toString()
    }

    private fun winAnsi(c: Char): Int = when (c) { '€' -> 0x80; '…' -> 0x85; '‘' -> 0x91; '’' -> 0x92; '“' -> 0x93; '”' -> 0x94; '•' -> 0x95; '–' -> 0x96; '—' -> 0x97; else -> if (c.code in 32..126 || c.code in 160..255) c.code else '?'.code }
    /** Lo que mide cada letra de Helvetica, en milésimas; alcanza para que la selección caiga en su lugar. */
    private fun anchoDe(k: Int): Int = when (k.toChar()) {
        ' ', '!', ',', '.', '/', ':', ';', '[', '\\', ']', 'I', 'f', 't' -> 278; 'i', 'j', 'l', '\'' , '|' -> 222; '(', ')', '-', 'r', '`' -> 333; 'm', 'M' -> 833; 'W', '@' -> 944; 'w' -> 722
        'c', 'k', 's', 'v', 'x', 'y', 'z', 'J' -> 500; 'A', 'B', 'E', 'K', 'P', 'S', 'V', 'X', 'Y' -> 667; 'C', 'D', 'H', 'N', 'R', 'U' -> 722; 'F', 'T', 'Z' -> 611; 'G', 'O', 'Q' -> 778; '%' -> 889; else -> 556
    }

    /** Texto PDF en UTF-16 y hexadecimal: los acentos del título se leen bien y ningún byte se confunde con un salto. */
    private fun cadena(s: String): String =
        "<FEFF" + s.toByteArray(Charsets.UTF_16BE).joinToString("") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) } + ">"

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
