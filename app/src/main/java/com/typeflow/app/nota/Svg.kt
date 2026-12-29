package com.typeflow.app.nota

import android.graphics.Path
import android.util.Base64
import com.typeflow.app.Tinta
import com.typeflow.app.datos.EscritorWord
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Una hoja en SVG, que se puede abrir y modificar en Inkscape, Illustrator, Figma o un navegador. Los trazos son contornos
 * con su grosor; el texto sigue siendo texto. El grafito va con su color, sin el grano del papel, que en un dibujo
 * vectorial no existe.
 */
internal class Svg(private val pintor: Pintor, private val imagenes: File, private val tinta: (String) -> Tinta) {
    private fun n(v: Float) = String.format(Locale.US, "%.1f", v).removeSuffix(".0")
    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
    private fun opaco(c: Int, nombre: String = "fill-opacity") = (c ushr 24).let { if (it == 255) "" else " $nombre=\"${n3(it / 255f)}\"" }
    private fun n3(v: Float) = String.format(Locale.US, "%.3f", v)

    /** [ancho] y [alto]: lo que mide la página que sale, en milímetros; (k, x, y) lleva la hoja a ella. */
    fun hoja(h: Hoja, papel: Boolean, blanco: Boolean, sin: (Elemento) -> Boolean, ancho: Float, alto: Float, k: Float, x: Float, y: Float): String {
        val s = StringBuilder()
        val w = mm(ancho); val a = mm(alto)
        s.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"${n(ancho)}mm\" height=\"${n(alto)}mm\" viewBox=\"0 0 ${n(w)} ${n(a)}\">\n")
        if (blanco || papel) s.append("<rect width=\"100%\" height=\"100%\" fill=\"${if (papel && x <= 0f) hex(h.papel.color) else "#FFFFFF"}\"/>\n")
        s.append("<g transform=\"translate(${n(x)} ${n(y)}) scale(${n3(k)})\">\n")
        if (papel) hojaDePapel(s, h.papel)
        for (c in h.capas) {
            if (!c.visible) continue
            s.append("<g id=\"capa${c.id}\" data-nombre=\"${EscritorWord.xml(c.nombre)}\">\n")
            h.elementos.filter { it.capa == c.id && !sin(it) }.forEach { elemento(s, it) }
            s.append("</g>\n")
        }
        return s.append("</g>\n</svg>\n").toString()
    }

    private fun hojaDePapel(s: StringBuilder, p: Papel) {
        s.append("<g id=\"papel\"><rect width=\"${n(p.ancho)}\" height=\"${n(p.alto)}\" fill=\"${hex(p.color)}\"/>")
        if (p.imagen.isNotEmpty()) imagen(s, p.imagen, 0f, 0f, p.ancho, p.alto)
        val r = "stroke=\"${hex(p.tinta)}\" stroke-width=\"1.7\""
        fun raya(x0: Float, y0: Float, x1: Float, y1: Float, extra: String = "") = s.append("<path d=\"M${n(x0)} ${n(y0)}L${n(x1)} ${n(y1)}\" $r$extra/>")
        val paso = max(8f, p.paso)
        fun cada(desde: Float, hasta: Float, salto: Float, f: (Float) -> Unit) { var v = desde; while (v <= hasta) { f(v); v += salto } }
        when (p.patron) {
            Patron.Blanco -> Unit
            Patron.Rayas -> cada(p.superior, p.alto - p.inferior, paso) { raya(0f, it, p.ancho, it) }
            Patron.Cuadros -> { cada(p.superior % paso, p.alto, paso) { raya(0f, it, p.ancho, it) }; cada(p.izquierdo % paso, p.ancho, paso) { raya(it, 0f, it, p.alto) } }
            Patron.Puntos -> cada(p.superior % paso, p.alto, paso) { y -> cada(p.izquierdo % paso, p.ancho, paso) { x -> s.append("<circle cx=\"${n(x)}\" cy=\"${n(y)}\" r=\"2.6\" fill=\"${hex(p.tinta)}\"/>") } }
            Patron.Caligrafia -> cada(p.superior, p.alto - p.inferior, paso * 1.6f) { raya(0f, it, p.ancho, it); raya(0f, it - paso * 0.5f, p.ancho, it - paso * 0.5f, " stroke-dasharray=\"10 9\""); raya(0f, it - paso, p.ancho, it - paso) }
            Patron.Pentagrama -> cada(p.superior, p.alto - p.inferior - paso, paso * 2.4f) { y -> for (i in 0..4) raya(p.izquierdo * 0.5f, y + i * paso * 0.28f, p.ancho - p.derecho, y + i * paso * 0.28f) }
        }
        if (p.margen && p.patron != Patron.Pentagrama) s.append("<path d=\"M${n(p.izquierdo)} 0V${n(p.alto)}\" stroke=\"${hex(Pintor.MARGEN)}\" stroke-width=\"1.7\"/>")
        s.append("</g>\n")
    }

    private fun elemento(s: StringBuilder, e: Elemento) {
        when (e) {
            is Rasgo -> rasgo(s, e)
            is Linea -> linea(s, e)
            is Objeto -> {
                if (e is MarcaDeAudio) return                       // un sonido no cabe en un dibujo
                s.append(if (e.giro == 0f) "<g>" else "<g transform=\"rotate(${n(e.giro)} ${n(e.cx)} ${n(e.cy)})\">")
                when (e) {
                    is Figura -> s.append("<path d=\"${camino(Pintor.contorno(e))}\" fill=\"${if (e.relleno == 0) "none" else hex(e.relleno)}\"${if (e.relleno == 0) "" else opaco(e.relleno)} ${orilla(e.color, e.grosor, e.lineado)}/>")
                    is Foto -> imagen(s, e.archivo, e.x, e.y, e.ancho, e.alto)
                    is Letrero -> letrero(s, e)
                    else -> Unit
                }
                s.append("</g>\n")
            }
        }
    }

    private fun orilla(c: Int, g: Float, l: Lineado) = if (g <= 0) "stroke=\"none\"" else "stroke=\"${hex(c)}\"${opaco(c, "stroke-opacity")} stroke-width=\"${n(g)}\" stroke-linecap=\"round\" stroke-linejoin=\"round\"" + when (l) { Lineado.Continua -> ""; Lineado.Rayas -> " stroke-dasharray=\"${n(g * 3.2f)} ${n(g * 2.8f)}\""; Lineado.Puntos -> " stroke-dasharray=\"0.1 ${n(g * 2.4f)}\"" }

    private fun camino(p: Path): String {
        val a = p.approximate(0.4f); val s = StringBuilder()
        for (i in a.indices step 3) s.append(if (i == 0) "M" else "L").append(n(a[i + 1])).append(' ').append(n(a[i + 2]))
        return s.append('Z').toString()
    }

    private fun linea(s: StringBuilder, l: Linea) {
        val p = l.camino(); val d = StringBuilder()
        for (i in p.indices step 2) d.append(if (i == 0) "M" else "L").append(n(p[i])).append(' ').append(n(p[i + 1]))
        s.append("<path d=\"$d\" fill=\"none\" ${orilla(l.color, l.grosor, l.lineado)}/>")
        val k = l.grosor * 3.2f + 6f; val u = p.size - 2
        fun flecha(x: Float, y: Float, a: Float) = s.append("<path d=\"M${n(x + k * 0.2f * cos(a))} ${n(y + k * 0.2f * sin(a))}L${n(x - k * cos(a - 0.42f))} ${n(y - k * sin(a - 0.42f))}L${n(x - k * 0.72f * cos(a))} ${n(y - k * 0.72f * sin(a))}L${n(x - k * cos(a + 0.42f))} ${n(y - k * sin(a + 0.42f))}Z\" fill=\"${hex(l.color)}\"/>")
        val i = if (l.forma == Linea.Forma.Curva) 6 else 2
        if (l.puntaFin) flecha(p[u], p[u + 1], atan2(p[u + 1] - p[max(0, u - i) + 1], p[u] - p[max(0, u - i)]))
        if (l.puntaInicio) flecha(p[0], p[1], atan2(p[1] - p[minOf(u, i) + 1], p[0] - p[minOf(u, i)]))
        s.append('\n')
    }

    /** El contorno de un trazo: un lado de ida, el otro de regreso y las puntas redondas. */
    private fun rasgo(s: StringBuilder, r: Rasgo) {
        val t = tinta(r.util); val radio = t.radio * r.grosor
        val x = ArrayList<Float>(); val y = ArrayList<Float>(); val g = ArrayList<Float>()
        for (i in 0 until r.n) {
            val a = r.puntos[i * 4]; val b = r.puntos[i * 4 + 1]
            if (x.isNotEmpty() && i < r.n - 1 && hypot(a - x.last(), b - y.last()) < 2.2f) continue
            x += a; y += b; g += (radio * r.puntos[i * 4 + 3]).coerceAtLeast(0.4f)
        }
        val color = hex(t.color); val velo = when { r.util.startsWith("marcador:") -> " style=\"mix-blend-mode:multiply\" fill-opacity=\"0.75\""; t.esGrafito -> " fill-opacity=\"0.88\""; else -> "" }
        val m = x.size
        if (m == 1 || (m == 2 && hypot(x[1] - x[0], y[1] - y[0]) < 0.5f)) { s.append("<circle cx=\"${n(x[0])}\" cy=\"${n(y[0])}\" r=\"${n(g.max())}\" fill=\"$color\"$velo/>\n"); return }
        val d = StringBuilder()
        fun p(a: Float, b: Float) { d.append(if (d.isEmpty()) "M" else "L").append(n(a)).append(' ').append(n(b)) }
        fun rumbo(i: Int) = atan2(y[minOf(m - 1, i + 1)] - y[max(0, i - 1)], x[minOf(m - 1, i + 1)] - x[max(0, i - 1)])
        for (i in 0 until m) { val a = rumbo(i) - PI.toFloat() / 2; p(x[i] + g[i] * cos(a), y[i] + g[i] * sin(a)) }
        rumbo(m - 1).let { a -> for (j in -1..1) { val q = a + j * 0.7f; p(x[m - 1] + g[m - 1] * cos(q), y[m - 1] + g[m - 1] * sin(q)) } }
        for (i in m - 1 downTo 0) { val a = rumbo(i) + PI.toFloat() / 2; p(x[i] + g[i] * cos(a), y[i] + g[i] * sin(a)) }
        (rumbo(0) + PI.toFloat()).let { a -> for (j in -1..1) { val q = a + j * 0.7f; p(x[0] + g[0] * cos(q), y[0] + g[0] * sin(q)) } }
        s.append("<path d=\"").append(d).append("Z\" fill=\"").append(color).append('"').append(velo).append("/>\n")
    }

    private fun letrero(s: StringBuilder, l: Letrero) {
        if (l.fondo != 0) s.append("<rect x=\"${n(l.x - 14)}\" y=\"${n(l.y - 10)}\" width=\"${n(l.ancho + 28)}\" height=\"${n(l.alto + 20)}\" rx=\"12\" fill=\"${hex(l.fondo)}\"${opaco(l.fondo)}/>")
        if (l.manuscrito) { l.rasgos.forEach { rasgo(s, it.mover(Afin.mover(l.x, l.y))) }; return }
        val c = pintor.composicion(l)
        val familia = when (l.fuente) { "serif" -> "Noto Serif, Georgia, serif"; "mono" -> "Roboto Mono, monospace"; else -> "Fira Sans, Helvetica, Arial, sans-serif" }
        s.append("<text font-family=\"$familia\" font-size=\"${n(l.tamano)}\" fill=\"${hex(l.color)}\"${if (l.negrita) " font-weight=\"600\"" else ""}${if (l.cursiva) " font-style=\"italic\"" else ""} xml:space=\"preserve\">")
        for (i in 0 until c.lineCount) {
            val t = l.texto.substring(c.getLineStart(i), c.getLineEnd(i)).trimEnd('\n', ' ')
            if (t.isNotEmpty()) s.append("<tspan x=\"${n(l.x + c.getLineLeft(i))}\" y=\"${n(l.y + c.getLineBaseline(i))}\">${EscritorWord.xml(t)}</tspan>")
        }
        s.append("</text>")
    }

    private fun imagen(s: StringBuilder, archivo: String, x: Float, y: Float, w: Float, h: Float) {
        val f = File(imagenes, archivo).takeIf { it.isFile } ?: return
        val tipo = when (f.extension.lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; else -> "image/jpeg" }
        s.append("<image x=\"${n(x)}\" y=\"${n(y)}\" width=\"${n(w)}\" height=\"${n(h)}\" preserveAspectRatio=\"none\" xlink:href=\"data:$tipo;base64,").append(Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)).append("\"/>")
    }
}
