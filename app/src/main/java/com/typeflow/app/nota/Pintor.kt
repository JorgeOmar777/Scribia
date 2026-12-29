package com.typeflow.app.nota

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import com.typeflow.app.lienzo.Nativo
import java.io.File
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Las letras de imprenta que se pueden usar en un texto. */
internal class Fuentes(private val sans: Typeface, private val sansFuerte: Typeface) {
    fun de(l: Letrero): Typeface {
        val estilo = (if (l.negrita) Typeface.BOLD else 0) or (if (l.cursiva) Typeface.ITALIC else 0)
        return when (l.fuente) {
            "serif" -> Typeface.create(Typeface.SERIF, estilo)
            "mono" -> Typeface.create(Typeface.MONOSPACE, estilo)
            else -> if (l.cursiva) Typeface.create(if (l.negrita) sansFuerte else sans, Typeface.ITALIC) else if (l.negrita) sansFuerte else sans
        }
    }

    companion object { val NOMBRES = listOf("sans" to "Fira Sans", "serif" to "Serif", "mono" to "Monoespaciada") }
}

/** Alto de un renglón de texto respecto a su letra, cuando la hoja no tiene rayas que seguir. */
private const val SEPARACION = 1.18f

/**
 * Pinta hojas. Es el único lugar donde se decide cómo se ve cada cosa: lo usan la pantalla, las miniaturas, la vista
 * previa del papel y la exportación, a la escala que cada una necesite.
 */
internal class Pintor(private val imagenes: File, private val fuentes: Fuentes, private val perfil: (String) -> FloatArray) {
    private val fotos = object : LruCache<String, Bitmap>(72 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount }

    /**
     * Pinta en [b] la parte de la hoja que cae dentro de [recorte] (en píxeles del mapa). (k, x, y) lleva la hoja a la
     * superficie, y el mapa es el pedazo de ella que empieza en (ox, oy). [solo] limita a unos elementos; [omitir] los deja
     * fuera. Con [papel] falso el fondo queda como estaba.
     */
    fun pintar(
        b: Bitmap, h: Hoja, k: Float, x: Float = 0f, y: Float = 0f, ox: Int = 0, oy: Int = 0, recorte: Rect = Rect(0, 0, b.width, b.height),
        papel: Boolean = true, omitir: Set<Long> = emptySet(), solo: Set<Long>? = null
    ) {
        val c = Canvas(b)
        c.clipRect(recorte)
        val tx = x - ox; val ty = y - oy
        if (papel) papel(c, h.papel, k, tx, ty, recorte)
        val zona = Marco((recorte.left - tx) / k, (recorte.top - ty) / k, (recorte.right - tx) / k, (recorte.bottom - ty) / k).mas(24f / k + 2f)
        val lote = Lote(b, recorte, k, x, y, ox, oy, h.grano)
        for (e in h.enOrden()) {
            if (e.id in omitir || (solo != null && e.id !in solo) || !e.marco.toca(zona)) continue
            if (e is Rasgo) lote.agregar(e)
            else {
                lote.pintar()
                if (e is Letrero && e.manuscrito) {
                    if (e.fondo != 0) { c.save(); c.translate(tx, ty); c.scale(k, k); c.rotate(e.giro, e.cx, e.cy); fondoDeTexto(c, e); c.restore() }
                    val t = Afin.mover(e.x, e.y).let { if (e.giro == 0f) it else it.luego(Afin.girar(e.giro, e.cx, e.cy)) }
                    e.rasgos.forEach { lote.agregar(it.mover(t)) }
                } else { c.save(); c.translate(tx, ty); c.scale(k, k); objeto(c, e, k); c.restore() }
            }
        }
        lote.pintar()
    }

    /** Trazos seguidos de la misma punta: van al núcleo en una sola llamada. */
    private inner class Lote(val b: Bitmap, val z: Rect, val k: Float, val tx: Float, val ty: Float, val ox: Int, val oy: Int, val grano: Int) {
        private var util = ""; private var grosor = 0f
        private var puntos = FloatArray(4096); private var n = 0
        private var cuentas = IntArray(64); private var semillas = IntArray(64); private var desde = FloatArray(64); private var t = 0

        fun agregar(r: Rasgo) {
            if (t > 0 && (r.util != util || r.grosor != grosor)) pintar()
            util = r.util; grosor = r.grosor
            if (n + r.puntos.size > puntos.size) puntos = puntos.copyOf(max(puntos.size * 2, n + r.puntos.size))
            r.puntos.copyInto(puntos, n); n += r.puntos.size
            if (t == cuentas.size) { cuentas = cuentas.copyOf(t * 2); semillas = semillas.copyOf(t * 2); desde = desde.copyOf(t * 2) }
            cuentas[t] = r.n; semillas[t] = r.semilla; desde[t] = r.desde; t++
        }
        fun pintar() {
            if (t > 0) Nativo.pintar(b, ox, oy, z.left, z.top, z.right, z.bottom, k, tx, ty, puntos, cuentas, semillas, desde, t, punta(util, grosor), grano)
            t = 0; n = 0
        }
    }

    /** La hoja completa en chico. */
    fun miniatura(h: Hoja, ancho: Int): Bitmap { val k = ancho / h.papel.ancho; return Bitmap.createBitmap(ancho, (h.papel.alto * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { pintar(it, h, k) } }

    /** La punta tal como la recibe el núcleo, con el grosor elegido. */
    fun punta(util: String, grosor: Float): FloatArray = perfil(util).copyOf().also { if (it.size > 1) it[1] *= grosor }

    // ------------------------------------------------------------ papel
    private val raya = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private fun papel(c: Canvas, p: Papel, k: Float, tx: Float, ty: Float, z: Rect) = synchronized(raya) {
        c.drawColor(p.color)
        c.save(); c.translate(tx, ty); c.scale(k, k)
        if (p.imagen.isNotEmpty()) foto(p.imagen, p.ancho * k, Marco((z.left - tx) / k, (z.top - ty) / k, (z.right - tx) / k, (z.bottom - ty) / k), 0f, 0f, p.ancho, p.alto) { m, b -> c.drawBitmap(b, m, suave) }
        raya.color = p.tinta; raya.pathEffect = null
        raya.strokeWidth = max(1.7f, 0.9f / k)              // una raya nunca desaparece al alejarse
        val x0 = (z.left - tx) / k; val x1 = (z.right - tx) / k; val y0 = (z.top - ty) / k; val y1 = (z.bottom - ty) / k
        val paso = max(8f, p.paso)
        fun horizontales(desde: Float, hasta: Float, salto: Float, f: (Float) -> Unit) { var y = desde + max(0f, ceil((y0 - desde - 40f) / salto)) * salto; while (y <= hasta && y <= y1 + 40f) { f(y); y += salto } }
        when (p.patron) {
            Patron.Blanco -> Unit
            Patron.Rayas -> horizontales(p.superior, p.alto - p.inferior, paso) { y -> c.drawLine(0f, y, p.ancho, y, raya) }
            Patron.Cuadros -> {
                val ox = p.izquierdo % paso; val oy = p.superior % paso
                horizontales(oy, p.alto, paso) { y -> c.drawLine(0f, y, p.ancho, y, raya) }
                var x = ox + max(0f, floor((x0 - ox) / paso)) * paso
                while (x <= p.ancho && x <= x1) { c.drawLine(x, 0f, x, p.alto, raya); x += paso }
            }
            Patron.Puntos -> {
                val ox = p.izquierdo % paso; val oy = p.superior % paso
                raya.style = Paint.Style.FILL
                horizontales(oy, p.alto, paso) { y -> var x = ox + max(0f, floor((x0 - ox) / paso)) * paso; while (x <= p.ancho && x <= x1 + 4) { c.drawCircle(x, y, max(2.6f, 1.1f / k), raya); x += paso } }
                raya.style = Paint.Style.STROKE
            }
            Patron.Caligrafia -> horizontales(p.superior, p.alto - p.inferior, paso * 1.6f) { y ->
                c.drawLine(0f, y, p.ancho, y, raya)
                raya.pathEffect = DashPathEffect(floatArrayOf(10f, 9f), 0f); c.drawLine(0f, y - paso * 0.5f, p.ancho, y - paso * 0.5f, raya); raya.pathEffect = null
                c.drawLine(0f, y - paso, p.ancho, y - paso, raya)
            }
            Patron.Pentagrama -> horizontales(p.superior, p.alto - p.inferior - paso, paso * 2.4f) { y -> for (i in 0..4) c.drawLine(p.izquierdo * 0.5f, y + i * paso * 0.28f, p.ancho - p.derecho, y + i * paso * 0.28f, raya) }
        }
        if (p.margen && p.patron != Patron.Pentagrama) { raya.color = MARGEN; raya.alpha = if (oscuro(p.color)) 120 else 255; c.drawLine(p.izquierdo, 0f, p.izquierdo, p.alto, raya); raya.alpha = 255 }
        c.restore()
    }

    // ------------------------------------------------------------ objetos
    private val suave = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** Dibuja con Canvas algo que no es un trazo. El lienzo ya está en medidas de hoja. */
    fun objeto(c: Canvas, e: Elemento, k: Float) {
        when (e) {
            is Linea -> linea(c, e)
            is Objeto -> {
                c.save()
                if (e.giro != 0f) c.rotate(e.giro, e.cx, e.cy)
                when (e) {
                    is Figura -> figura(c, e)
                    is Foto -> { val z = c.clipBounds; foto(e.archivo, e.ancho * k, Marco(z.left.toFloat(), z.top.toFloat(), z.right.toFloat(), z.bottom.toFloat()), e.x, e.y, e.ancho, e.alto) { m, b -> c.drawBitmap(b, m, suave) } }
                    is Letrero -> { fondoDeTexto(c, e); c.translate(e.x, e.y); composicion(e).draw(c) }
                    is MarcaDeAudio -> audio(c, e)
                }
                c.restore()
            }
            is Rasgo -> Unit
        }
    }

    private fun orilla(color: Int, grosor: Float, l: Lineado) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; this.color = color; strokeWidth = grosor; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        pathEffect = when (l) { Lineado.Continua -> null; Lineado.Rayas -> DashPathEffect(floatArrayOf(grosor * 3.2f, grosor * 2.8f), 0f); Lineado.Puntos -> DashPathEffect(floatArrayOf(0.1f, grosor * 2.4f), 0f) }
    }

    private fun figura(c: Canvas, f: Figura) {
        val p = contorno(f)
        if (f.relleno != 0) c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = f.relleno })
        if (f.grosor > 0) c.drawPath(p, orilla(f.color, f.grosor, f.lineado))
    }

    private fun linea(c: Canvas, l: Linea) {
        val p = l.camino()
        val o = orilla(l.color, l.grosor, l.lineado)
        val punta = l.grosor * 3.2f + 6f
        // la línea se acorta para no asomar por delante de la flecha
        fun corta(i: Int, j: Int) { val d = hypot(p[j] - p[i], p[j + 1] - p[i + 1]).coerceAtLeast(1e-3f); val t = min(punta * 0.7f, d * 0.8f) / d; p[i] += (p[j] - p[i]) * t; p[i + 1] += (p[j + 1] - p[i + 1]) * t }
        fun direccion(i: Int, j: Int) = atan2(p[i + 1] - p[j + 1], p[i] - p[j])
        val u = p.size - 2
        val aFin = direccion(u, max(0, u - if (l.forma == Linea.Forma.Curva) 6 else 2)); val aIni = direccion(0, min(u, if (l.forma == Linea.Forma.Curva) 6 else 2))
        if (l.puntaFin) corta(u, u - 2)
        if (l.puntaInicio) corta(0, 2)
        c.drawPath(Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]) }, o)
        val r = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.color; style = Paint.Style.FILL_AND_STROKE; strokeWidth = l.grosor * 0.4f; strokeJoin = Paint.Join.ROUND }
        fun flecha(x: Float, y: Float, a: Float) = c.drawPath(Path().apply { moveTo(x, y); lineTo(x - punta * cos(a - 0.42f), y - punta * sin(a - 0.42f)); lineTo(x - punta * 0.72f * cos(a), y - punta * 0.72f * sin(a)); lineTo(x - punta * cos(a + 0.42f), y - punta * sin(a + 0.42f)); close() }, r)
        if (l.puntaFin) flecha(l.x1, l.y1, aFin)
        if (l.puntaInicio) flecha(l.x0, l.y0, aIni)
    }

    private fun fondoDeTexto(c: Canvas, l: Letrero) { if (l.fondo != 0) c.drawRoundRect(l.x - 14, l.y - 10, l.x + l.ancho + 14, l.y + l.alto + 10, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.fondo }) }

    /** Acomodo del texto en renglones: el mismo para pintarlo, para medirlo y para saber dónde se tocó. */
    fun composicion(l: Letrero): StaticLayout {
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = l.tamano; color = l.color; typeface = fuentes.de(l) }
        return StaticLayout.Builder.obtain(l.texto, 0, l.texto.length, t, l.ancho.toInt().coerceAtLeast(20)).setLineSpacing(if (l.renglon > 0) l.renglon - natural(t) else 0f, if (l.renglon > 0) 1f else SEPARACION).setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setAlignment(when (l.alineado) { Alineado.Izquierda -> Layout.Alignment.ALIGN_NORMAL; Alineado.Centro -> Layout.Alignment.ALIGN_CENTER; Alineado.Derecha -> Layout.Alignment.ALIGN_OPPOSITE }).build()
    }

    private fun natural(t: TextPaint) = t.fontMetrics.let { it.descent - it.ascent }
    /** De un renglón al siguiente, en píxeles de la hoja: lo que hay que usar también al escribirlo en pantalla. */
    fun altoDeRenglon(l: Letrero): Float = if (l.renglon > 0) l.renglon else natural(TextPaint().apply { textSize = l.tamano; typeface = fuentes.de(l) }) * SEPARACION

    /** El letrero con el alto que de verdad ocupa su texto. */
    fun medir(l: Letrero): Letrero = if (l.manuscrito) l else l.copy(alto = composicion(l).height.toFloat().coerceAtLeast(l.tamano * 1.2f))

    private fun audio(c: Canvas, m: MarcaDeAudio) {
        val r = m.alto / 2
        c.drawRoundRect(m.x, m.y, m.x + m.ancho, m.y + m.alto, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE2ECF9.toInt() })
        c.drawCircle(m.x + r, m.y + r, r - 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F63AE.toInt() })
        c.drawPath(Path().apply { val x = m.x + r - 7f; val y = m.y + r; moveTo(x, y - 14f); lineTo(x + 23f, y); lineTo(x, y + 14f); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 })
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f; color = 0xFF24272D.toInt(); typeface = fuentes.de(Letrero(0, 0, "", 0f, 0f, 0f, 0f)) }
        val s = android.text.TextUtils.ellipsize(m.nombre, t, m.ancho - m.alto - 26f, android.text.TextUtils.TruncateAt.END)
        c.drawText(s, 0, s.length, m.x + m.alto + 4f, m.y + r + 10f, t)
    }

    // ------------------------------------------------------------ fotos
    /**
     * Entrega la imagen con la resolución justa para verse nítida: si se va a ver más grande de lo que cabe en memoria,
     * lee del archivo original solo el pedazo que está a la vista.
     */
    private fun foto(archivo: String, anchoEnMapa: Float, visible: Marco, x: Float, y: Float, w: Float, h: Float, dibujar: (Matrix, Bitmap) -> Unit) {
        val f = File(imagenes, archivo)
        val d = Datos.de(f) ?: return
        val (iw, ih) = if (d.giro % 180 == 0) d.ancho to d.alto else d.alto to d.ancho
        val sobra = iw / max(1f, anchoEnMapa)
        var s = 1
        while (s * 2 <= sobra && s < 64) s *= 2
        // cabe entera en unos 12 millones de píxeles: se guarda y se reutiliza
        if (iw.toLong() * ih / (s.toLong() * s) <= 12_000_000L) {
            val b = fotos.get("$archivo|$s") ?: (BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return).let { girada(it, d) }.also { fotos.put("$archivo|$s", it) }
            dibujar(Matrix().apply { postScale(w / b.width, h / b.height); postTranslate(x, y) }, b)
            return
        }
        if (d.giro != 0 || d.espejo) { // una foto enorme y girada: se conforma con la mitad de la resolución
            while (iw.toLong() * ih / (s.toLong() * s) > 12_000_000L) s *= 2
            val b = fotos.get("$archivo|$s") ?: (BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return).let { girada(it, d) }.also { fotos.put("$archivo|$s", it) }
            dibujar(Matrix().apply { postScale(w / b.width, h / b.height); postTranslate(x, y) }, b)
            return
        }
        val r = Rect(
            floor((visible.x0 - x) / w * iw).toInt().coerceIn(0, iw), floor((visible.y0 - y) / h * ih).toInt().coerceIn(0, ih),
            ceil((visible.x1 - x) / w * iw).toInt().coerceIn(0, iw), ceil((visible.y1 - y) / h * ih).toInt().coerceIn(0, ih)
        )
        if (r.isEmpty) return
        @Suppress("DEPRECATION") val lector = runCatching { BitmapRegionDecoder.newInstance(f.path, false) }.getOrNull() ?: return
        try {
            val b = lector.decodeRegion(r, BitmapFactory.Options().apply { inSampleSize = s }) ?: return
            dibujar(Matrix().apply { postScale(r.width().toFloat() / b.width * w / iw, r.height().toFloat() / b.height * h / ih); postTranslate(x + r.left * w / iw, y + r.top * h / ih) }, b)
        } finally { lector.recycle() }
    }

    private fun girada(b: Bitmap, d: Datos): Bitmap = if (d.giro == 0 && !d.espejo) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { if (d.espejo) postScale(-1f, 1f); postRotate(d.giro.toFloat()) }, true)

    /** Tamaño y orientación de una imagen, sin abrirla entera. */
    internal class Datos(val ancho: Int, val alto: Int, val giro: Int, val espejo: Boolean) {
        /** Ancho y alto tal como se ve. */
        val visible get() = if (giro % 180 == 0) ancho to alto else alto to ancho

        companion object {
            private val leidos = HashMap<String, Datos>()
            fun de(f: File): Datos? = synchronized(leidos) {
                leidos[f.path] ?: run {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, o)
                    if (o.outWidth <= 0) null else {
                        val e = runCatching { ExifInterface(f) }.getOrNull()
                        Datos(o.outWidth, o.outHeight, e?.rotationDegrees ?: 0, e?.isFlipped ?: false).also { leidos[f.path] = it }
                    }
                }
            }
        }
    }

    companion object {
        const val MARGEN = 0xFFE59A9D.toInt()
        fun oscuro(c: Int) = (c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f < 128

        /** Contorno de una figura dentro de su caja. */
        fun contorno(f: Figura): Path = Path().apply {
            val x = f.x; val y = f.y; val w = f.ancho; val h = f.alto
            fun poligono(vararg p: Pair<Float, Float>) { p.forEachIndexed { i, (a, b) -> if (i == 0) moveTo(x + a * w, y + b * h) else lineTo(x + a * w, y + b * h) }; close() }
            fun regular(n: Int, giro: Double, dentro: Float = 0f) {
                val m = if (dentro > 0) n * 2 else n
                val l = List(m) { i -> val a = giro + i * 2 * Math.PI / m; val r = if (dentro > 0 && i % 2 == 1) dentro else 1f; (r * cos(a)).toFloat() to (r * sin(a)).toFloat() }
                val a0 = l.minOf { it.first }; val a1 = l.maxOf { it.first }; val b0 = l.minOf { it.second }; val b1 = l.maxOf { it.second }
                poligono(*l.map { (a, b) -> (a - a0) / (a1 - a0) to (b - b0) / (b1 - b0) }.toTypedArray())
            }
            when (f.clase) {
                Clase.Rectangulo -> addRect(x, y, x + w, y + h, Path.Direction.CW)
                Clase.Redondeado -> { val r = min(w, h) * 0.18f; addRoundRect(x, y, x + w, y + h, r, r, Path.Direction.CW) }
                Clase.Elipse -> addOval(x, y, x + w, y + h, Path.Direction.CW)
                Clase.Triangulo -> poligono(0.5f to 0f, 1f to 1f, 0f to 1f)
                Clase.Rombo -> poligono(0.5f to 0f, 1f to 0.5f, 0.5f to 1f, 0f to 0.5f)
                Clase.Pentagono -> regular(5, -Math.PI / 2)
                Clase.Hexagono -> regular(6, 0.0)
                Clase.Estrella -> regular(5, -Math.PI / 2, 0.42f)
                Clase.Nube -> {
                    // arcos alrededor de una elipse
                    val n = 9
                    for (i in 0 until n) {
                        val a = i * 2 * Math.PI / n - 2.6; val b = (i + 1) * 2 * Math.PI / n - 2.6
                        fun p(t: Double, r: Double) = (x + w * (0.5 + 0.40 * r * cos(t))).toFloat() to (y + h * (0.5 + 0.38 * r * sin(t))).toFloat()
                        val (px, py) = p(a, 1.0); val (qx, qy) = p(b, 1.0); val (mx, my) = p((a + b) / 2, 1.42)
                        if (i == 0) moveTo(px, py)
                        cubicTo(px + (mx - px) * 0.85f, py + (my - py) * 0.85f, qx + (mx - qx) * 0.85f, qy + (my - qy) * 0.85f, qx, qy)
                    }
                    close()
                }
                Clase.Globo -> {
                    val r = min(w, h) * 0.16f; val b = y + h * 0.80f
                    moveTo(x + r, y); lineTo(x + w - r, y); quadTo(x + w, y, x + w, y + r); lineTo(x + w, b - r); quadTo(x + w, b, x + w - r, b)
                    lineTo(x + w * 0.42f, b); lineTo(x + w * 0.20f, y + h); lineTo(x + w * 0.24f, b); lineTo(x + r, b); quadTo(x, b, x, b - r); lineTo(x, y + r); quadTo(x, y, x + r, y); close()
                }
            }
        }
    }
}

/** Una superficie de píxeles repartida en cuadros: al escribir solo cambian, y se vuelven a mandar a la pantalla, los que se tocan. */
internal class Mosaico(val ancho: Int, val alto: Int, val k: Float, val tx: Float, val ty: Float) {
    val columnas = (ancho + LADO - 1) / LADO
    val filas = (alto + LADO - 1) / LADO
    private val cuadros = arrayOfNulls<Bitmap>(columnas * filas)
    val completo get() = cuadros.all { it != null }

    fun cuadro(i: Int, j: Int): Bitmap? = cuadros[j * columnas + i]
    fun poner(i: Int, j: Int, b: Bitmap) { cuadros[j * columnas + i] = b }
    fun nuevoCuadro(i: Int, j: Int): Bitmap = Bitmap.createBitmap(min(LADO, ancho - i * LADO), min(LADO, alto - j * LADO), Bitmap.Config.ARGB_8888).apply { setHasMipMap(true) }

    /** Cuadros que toca una zona, en píxeles de la superficie. */
    inline fun enZona(z: Rect, f: (Int, Int) -> Unit) {
        for (j in max(0, z.top / LADO)..min(filas - 1, (z.bottom - 1) / LADO)) for (i in max(0, z.left / LADO)..min(columnas - 1, (z.right - 1) / LADO)) f(i, j)
    }

    /** Pega un pedazo ya pintado cuya esquina va en (x, y). */
    fun pegar(b: Bitmap, x: Int, y: Int) = enZona(Rect(x, y, x + b.width, y + b.height)) { i, j -> cuadro(i, j)?.let { Canvas(it).drawBitmap(b, (x - i * LADO).toFloat(), (y - j * LADO).toFloat(), PEGAR) } }

    fun dibujar(c: Canvas, p: Paint?) { for (j in 0 until filas) for (i in 0 until columnas) cuadro(i, j)?.let { c.drawBitmap(it, (i * LADO).toFloat(), (j * LADO).toFloat(), p) } }

    /** Zona de la superficie que ocupa un marco de la hoja, con aire para el polvo del grafito. */
    fun zona(m: Marco): Rect {
        val aire = 26f * max(1f, k)
        return Rect(floor(m.x0 * k + tx - aire).toInt(), floor(m.y0 * k + ty - aire).toInt(), ceil(m.x1 * k + tx + aire).toInt(), ceil(m.y1 * k + ty + aire).toInt()).apply { if (!intersect(0, 0, ancho, alto)) setEmpty() }
    }

    companion object {
        const val LADO = 256
        private val PEGAR = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC) }
    }
}

internal fun RectF.aMarco() = Marco(left, top, right, bottom)
