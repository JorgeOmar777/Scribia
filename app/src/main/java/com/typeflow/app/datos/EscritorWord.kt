package com.typeflow.app.datos

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Documento de Word con el texto, para seguir editándolo en otro programa. Cada página del original empieza en una nueva. */
internal object EscritorWord {
    /** [ancho] y [alto] en milímetros; [margen] también. */
    fun escribir(salida: OutputStream, paginas: List<String>, titulo: String, ancho: Float, alto: Float, margen: Float) {
        fun tw(mm: Float) = (mm / 25.4f * 1440).toInt()
        val cuerpo = StringBuilder()
        paginas.forEachIndexed { i, p ->
            p.trimEnd().split('\n').forEachIndexed { j, r ->
                cuerpo.append("<w:p>")
                if (i > 0 && j == 0) cuerpo.append("<w:pPr><w:pageBreakBefore/></w:pPr>")
                if (r.isNotEmpty()) cuerpo.append("<w:r><w:t xml:space=\"preserve\">").append(xml(r)).append("</w:t></w:r>")
                cuerpo.append("</w:p>")
            }
        }
        val m = tw(margen.coerceAtLeast(5f))
        ZipOutputStream(salida).use { z ->
            fun poner(ruta: String, t: String) { z.putNextEntry(ZipEntry(ruta)); z.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$t").toByteArray()); z.closeEntry() }
            poner("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>""")
            poner("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/></Relationships>""")
            poner("word/_rels/document.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            poner("docProps/core.xml", """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>${xml(titulo)}</dc:title><dc:creator>TypeFlow</dc:creator></cp:coreProperties>""")
            poner("word/styles.xml", """<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="24"/><w:lang w:val="es-MX"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="80" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style></w:styles>""")
            poner(
                "word/document.xml",
                """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$cuerpo<w:sectPr><w:pgSz w:w="${tw(ancho)}" w:h="${tw(alto)}"${if (ancho > alto) " w:orient=\"landscape\"" else ""}/><w:pgMar w:top="$m" w:right="$m" w:bottom="$m" w:left="$m" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr></w:body></w:document>"""
            )
        }
    }

    /** Texto válido dentro de XML. Los signos de control que no se permiten se quitan. */
    fun xml(s: String) = buildString(s.length + 16) { for (c in s) when { c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c == '"' -> append("&quot;"); c == '\t' || c >= ' ' && c != '\uFFFE' && c != '\uFFFF' -> append(c) } }
}
