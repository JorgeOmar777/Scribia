package com.scribia.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Plain 2-D point so the layout logic can be unit-tested without Android classes. */
internal data class LinePoint(val x: Float, val y: Float)

/** Half-open row range [start, end) inside a rectified text crop. */
internal data class LineBand(val start: Int, val end: Int)

/**
 * Geometry helpers for the handwriting scanner. They are independent of OpenCV/ONNX:
 *
 *  - [readingOrder] sorts detected quads into lines, compensating for page skew.
 *  - [splitBands] cuts a detected region that swallowed several lines of text.
 *
 * Both exist because detecting a line is not enough: the old axis-aligned sorter merged
 * neighbouring lines on tilted photos, and a lowered detector threshold can fuse lines.
 */
internal object ScribiaLineLayout {

    private class Geo(
        val index: Int,
        val cx: Double,
        val cy: Double,
        val length: Double,
        val thickness: Double,
        val angle: Double
    ) {
        var x = 0.0
        var y = 0.0
    }

    private fun geometry(index: Int, quad: List<LinePoint>): Geo {
        require(quad.size == 4) { "A text quad needs 4 points." }
        val cx = quad.sumOf { it.x.toDouble() } / 4.0
        val cy = quad.sumOf { it.y.toDouble() } / 4.0
        // Quad order is top-left, top-right, bottom-right, bottom-left.
        val w = (dist(quad[0], quad[1]) + dist(quad[3], quad[2])) / 2.0
        val h = (dist(quad[0], quad[3]) + dist(quad[1], quad[2])) / 2.0
        val a = if (w >= h) quad[1] to quad[0] else quad[3] to quad[0]
        var dx = (a.first.x - a.second.x).toDouble()
        var dy = (a.first.y - a.second.y).toDouble()
        if (dx < 0) { dx = -dx; dy = -dy }
        val angle = atan2(dy, dx)
        return Geo(index, cx, cy, max(w, h), max(1.0, min(w, h)), angle)
    }

    private fun dist(a: LinePoint, b: LinePoint) =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())

    /** Thickness (short side) of a quad: the real height of the line, independent of tilt. */
    fun thickness(quad: List<LinePoint>): Double = geometry(0, quad).thickness

    /** Length (long side) of a quad. */
    fun length(quad: List<LinePoint>): Double = geometry(0, quad).length

    /**
     * Typical height of a single text line. A low percentile is used on purpose: if some
     * regions have swallowed several lines they are the tall outliers, not the norm.
     */
    fun typicalLineThickness(quads: List<List<LinePoint>>): Double {
        val values = quads.map { geometry(0, it) }
            .filter { it.length >= it.thickness * 1.5 }
            .map { it.thickness }
            .sorted()
        if (values.isEmpty()) return 0.0
        return values[((values.size - 1) * 0.3).roundToInt()]
    }

    /** Page skew in radians, estimated from the long edges of the detected regions. */
    fun estimateSkew(quads: List<List<LinePoint>>): Double {
        val lines = quads.mapIndexed { i, q -> geometry(i, q) }
            .filter { it.length >= it.thickness * 2.0 }
        if (lines.isEmpty()) return 0.0
        val sorted = lines.sortedBy { it.angle }
        val half = sorted.sumOf { it.length } / 2.0
        var acc = 0.0
        var skew = sorted.last().angle
        for (g in sorted) {
            acc += g.length
            if (acc >= half) { skew = g.angle; break }
        }
        return if (abs(skew) <= 25.0 * PI / 180.0) skew else 0.0
    }

    /**
     * Returns box indices in natural reading order: top to bottom by text line,
     * left to right inside each line. Works on tilted pages and with boxes much taller
     * than the line pitch (the detector's unclip step makes neighbours overlap).
     */
    /**
     * Groups detected text fragments by their physical handwritten row. Keeping the row groups
     * prevents each detector crop from being mistaken for a separate handwritten line.
     */
    fun readingRows(quads: List<List<LinePoint>>): List<List<Int>> {
        if (quads.size <= 1) return quads.indices.map { listOf(it) }
        val geos = quads.mapIndexed { i, q -> geometry(i, q) }
        val skew = estimateSkew(quads)
        val c = cos(skew)
        val s = sin(skew)
        geos.forEach { g ->
            // Rotate by -skew so text lines become horizontal.
            g.x = g.cx * c + g.cy * s
            g.y = -g.cx * s + g.cy * c
        }

        val sorted = geos.sortedBy { it.y }
        val medianThickness = sorted.map { it.thickness }.sorted().let { it[it.size / 2] }

        // Ignore tiny centre changes between fragments of one row when estimating line pitch.
        val gaps = sorted.zipWithNext { a, b -> b.y - a.y }.filter { it > 0.3 * medianThickness }
        val pitch = if (gaps.isEmpty()) Double.MAX_VALUE else gaps.sorted()[gaps.size / 2]

        class Row {
            val members = ArrayList<Geo>()
            var sumY = 0.0
            var minThickness = Double.MAX_VALUE
            val centerY get() = sumY / members.size
            fun add(g: Geo) {
                members.add(g)
                sumY += g.y
                minThickness = min(minThickness, g.thickness)
            }
        }

        val rows = ArrayList<Row>()
        for (g in sorted) {
            val last = rows.lastOrNull()
            // Boxes arrive sorted by y, so only the most recent row can still accept a member.
            val tolerance = if (last == null) 0.0 else
                min(0.35 * min(g.thickness, last.minThickness), 0.4 * pitch)
            if (last != null && abs(g.y - last.centerY) <= max(tolerance, 4.0)) {
                last.add(g)
            } else {
                rows.add(Row().also { it.add(g) })
            }
        }
        return rows.map { row -> row.members.sortedBy { it.x }.map { it.index } }
    }

    /** Flatten [readingRows] for callers that only need a total top-to-bottom ordering. */
    fun readingOrder(quads: List<List<LinePoint>>): List<Int> =
        readingRows(quads).flatten()

    /**
     * Horizontal space between two adjacent boxes after compensating for page skew. A positive
     * value means there is a gap; a negative value means their polygons overlap.
     */
    fun horizontalGap(
        left: List<LinePoint>,
        right: List<LinePoint>,
        skewRadians: Double
    ): Double {
        val c = cos(skewRadians)
        val s = sin(skewRadians)
        val leftEdge = left.maxOf { it.x * c + it.y * s }
        val rightEdge = right.minOf { it.x * c + it.y * s }
        return rightEdge - leftEdge
    }

    /**
     * DB text boxes are expanded by the detector's unclip operation. Compensate for that overlap
     * before deciding whether two neighbouring boxes had a real word space in the photograph.
     */
    fun isWordBoundary(
        observedGap: Double,
        lineThickness: Double,
        unclipRatio: Double = 1.7
    ): Boolean {
        val estimatedInkGap = observedGap + lineThickness * unclipRatio
        return estimatedInkGap > max(6.0, lineThickness * 0.12)
    }

    /**
     * Splits a rectified crop that contains several text lines into one band per line.
     *
     * @param profile ink pixels per crop row, with ruled paper lines already removed.
     * @param lineThickness expected height of one text line in the same units.
     * @param width crop width, used to ignore bands with almost no ink.
     * @return a single band covering everything when the region does not look merged.
     */
    fun splitBands(profile: DoubleArray, lineThickness: Double, width: Int): List<LineBand> {
        val h = profile.size
        val whole = listOf(LineBand(0, h))
        if (h < 8 || lineThickness < 4.0) return whole
        val n = (h / lineThickness).roundToInt()
        if (n < 2 || n > 12) return whole

        val r = max(1, (lineThickness / 8).toInt())
        val smooth = DoubleArray(h) { i ->
            var sum = 0.0
            var cnt = 0
            for (j in max(0, i - r)..min(h - 1, i + r)) { sum += profile[j]; cnt++ }
            sum / cnt
        }
        val peak = smooth.max()
        if (peak <= 0.0) return whole
        val reference = smooth.filter { it > 0.15 * peak }.sorted().let { it[it.size / 2] }

        val cuts = ArrayList<Int>()
        for (k in 1 until n) {
            val target = k * h.toDouble() / n
            val lo = max(1, (target - 0.4 * lineThickness).toInt())
            val hi = min(h - 1, (target + 0.4 * lineThickness).toInt())
            if (lo > hi) return whole
            var best = lo
            for (j in lo..hi) if (smooth[j] < smooth[best]) best = j
            // A real gap between lines must be clearly emptier than the writing itself.
            if (smooth[best] > 0.5 * reference) return whole
            cuts.add(best)
        }

        val edges = listOf(0) + cuts + listOf(h)
        // Overlap neighbouring bands slightly so ascenders/descenders are not clipped.
        val pad = (0.12 * lineThickness).toInt()
        val bands = ArrayList<LineBand>()
        for (i in 0 until edges.size - 1) {
            val start = if (i == 0) 0 else max(0, edges[i] - pad)
            val end = if (i == edges.size - 2) h else min(h, edges[i + 1] + pad)
            var ink = 0.0
            for (j in edges[i] until edges[i + 1]) ink += profile[j]
            val area = width.toDouble() * (edges[i + 1] - edges[i])
            if (area > 0 && ink >= 0.004 * area) bands.add(LineBand(start, end))
        }
        return if (bands.size >= 2) bands else whole
    }

    /**
     * Maps a band of a rectified crop back to a quad in photo coordinates.
     * The source quad must be ordered top-left, top-right, bottom-right, bottom-left
     * with the text running along the top edge.
     */
    fun bandQuad(quad: List<LinePoint>, band: LineBand, cropHeight: Int): List<LinePoint> {
        val v0 = band.start.toFloat() / cropHeight
        val v1 = band.end.toFloat() / cropHeight
        fun at(top: LinePoint, bottom: LinePoint, v: Float) =
            LinePoint(top.x + (bottom.x - top.x) * v, top.y + (bottom.y - top.y) * v)
        return listOf(
            at(quad[0], quad[3], v0), at(quad[1], quad[2], v0),
            at(quad[1], quad[2], v1), at(quad[0], quad[3], v1)
        )
    }
}
