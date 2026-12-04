package com.scribia.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribiaLineLayoutTest {
    private fun quad(cx: Double, cy: Double, length: Double, thick: Double, deg: Double): List<LinePoint> {
        val a = deg * PI / 180.0
        val c = cos(a)
        val s = sin(a)
        return listOf(
            -length / 2 to -thick / 2, length / 2 to -thick / 2,
            length / 2 to thick / 2, -length / 2 to thick / 2
        ).map { (dx, dy) -> LinePoint((cx + dx * c - dy * s).toFloat(), (cy + dx * s + dy * c).toFloat()) }
    }

    /** Builds [lines] text lines with several fragments each; returns quads and expected order. */
    private fun page(
        lines: Int, spacing: Double, thick: Double, deg: Double, fragments: Int = 1
    ): Pair<List<List<LinePoint>>, List<Int>> {
        val lengths = listOf(2300.0, 1500.0, 2200.0, 600.0, 2100.0, 900.0)
        val quads = ArrayList<List<LinePoint>>()
        val keys = ArrayList<Pair<Int, Int>>()
        val tan = tan(deg * PI / 180.0)
        for (line in 0 until lines) {
            val total = lengths[line % lengths.size]
            val part = total / fragments
            for (f in 0 until fragments) {
                val cx = 300 + part * f + part / 2
                // Text baseline follows the page tilt.
                val cy = 300 + line * spacing + (cx - 1500) * tan + (if (f % 2 == 0) 6 else -6)
                quads.add(quad(cx, cy, part - 20, thick, deg))
                keys.add(line to f)
            }
        }
        // Shuffle deterministically so the input order is not already the answer.
        val shuffled = quads.indices.sortedBy { (it * 7919) % quads.size }
        val expected = shuffled.indices.sortedWith(compareBy({ keys[shuffled[it]].first }, { keys[shuffled[it]].second }))
        return shuffled.map { quads[it] } to expected
    }

    @Test
    fun keepsReadingOrderOnTiltedPages() {
        for (deg in listOf(0.0, 2.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0, -7.0)) {
            val (quads, expected) = page(lines = 12, spacing = 230.0, thick = 120.0, deg = deg)
            assertEquals("tilt $deg", expected, ScribiaLineLayout.readingOrder(quads))
        }
    }

    @Test
    fun keepsReadingOrderWhenUnclippedBoxesOverlapNeighbourLines() {
        for (deg in listOf(0.0, 3.0, 8.0)) {
            val (quads, expected) = page(lines = 10, spacing = 170.0, thick = 260.0, deg = deg)
            assertEquals("tilt $deg", expected, ScribiaLineLayout.readingOrder(quads))
        }
    }

    @Test
    fun keepsFragmentsOfTheSameLineTogetherLeftToRight() {
        for (deg in listOf(0.0, 6.0)) {
            val (quads, expected) = page(lines = 8, spacing = 220.0, thick = 120.0, deg = deg, fragments = 3)
            assertEquals("tilt $deg", expected, ScribiaLineLayout.readingOrder(quads))
        }
    }

    @Test
    fun groupsDetectorFragmentsIntoTheirOriginalHandwrittenRows() {
        for (deg in listOf(0.0, 4.0, 8.0, -6.0)) {
            val (quads, expectedOrder) = page(
                lines = 8, spacing = 220.0, thick = 120.0, deg = deg, fragments = 3
            )
            assertEquals(
                "tilt $deg",
                expectedOrder.chunked(3),
                ScribiaLineLayout.readingRows(quads)
            )
        }
    }

    @Test
    fun measuresHorizontalSpaceAfterCompensatingForPageSkew() {
        val angle = 7.0 * PI / 180.0
        val left = quad(100.0, 100.0, 80.0, 20.0, 7.0)
        val right = quad(
            100.0 + 100.0 * cos(angle),
            100.0 + 100.0 * sin(angle),
            80.0,
            20.0,
            7.0
        )
        assertEquals(20.0, ScribiaLineLayout.horizontalGap(left, right, angle), 0.1)
    }

    @Test
    fun restoresWordSpacesAfterCompensatingForDetectorUnclip() {
        val lineHeight = 100.0
        // A split inside a word has only the artificial detector overlap, so no space is added.
        assertTrue(!ScribiaLineLayout.isWordBoundary(-170.0, lineHeight))
        // A normal inter-word gap remains detectable even though detector boxes were expanded.
        assertTrue(ScribiaLineLayout.isWordBoundary(-130.0, lineHeight))
        assertTrue(ScribiaLineLayout.isWordBoundary(10.0, lineHeight))
    }

    @Test
    fun handlesEmptyAndSingleBox() {
        assertTrue(ScribiaLineLayout.readingOrder(emptyList()).isEmpty())
        assertEquals(listOf(0), ScribiaLineLayout.readingOrder(listOf(quad(100.0, 100.0, 300.0, 50.0, 0.0))))
    }

    private fun profileWithLines(height: Int, centers: List<Int>, half: Int, ink: Double = 400.0): DoubleArray =
        DoubleArray(height) { y -> if (centers.any { kotlin.math.abs(it - y) <= half }) ink else 5.0 }

    @Test
    fun splitsARegionThatSwallowedThreeLines() {
        val profile = profileWithLines(240, listOf(40, 120, 200), half = 22)
        val bands = ScribiaLineLayout.splitBands(profile, lineThickness = 80.0, width = 1500)
        assertEquals(3, bands.size)
        assertTrue(bands[0].end in 55..95)
        assertTrue(bands[1].start < 80 && bands[1].end > 160)
    }

    @Test
    fun doesNotSplitASingleLine() {
        val profile = profileWithLines(80, listOf(40), half = 25)
        assertEquals(1, ScribiaLineLayout.splitBands(profile, 80.0, 1500).size)
    }

    @Test
    fun doesNotSplitATallRegionWithoutAClearGap() {
        // One big, continuous drawing/letter: no empty valley, so no cut.
        val profile = DoubleArray(200) { 380.0 }
        assertEquals(1, ScribiaLineLayout.splitBands(profile, 80.0, 1500).size)
    }

    @Test
    fun bandQuadMapsBackIntoThePhoto() {
        val q = listOf(LinePoint(100f, 100f), LinePoint(900f, 100f), LinePoint(900f, 300f), LinePoint(100f, 300f))
        val b = ScribiaLineLayout.bandQuad(q, LineBand(100, 200), 200)
        assertEquals(200f, b[0].y, 0.01f)
        assertEquals(300f, b[2].y, 0.01f)
        assertEquals(900f, b[1].x, 0.01f)
    }

    @Test
    fun typicalThicknessIgnoresTallMergedRegions() {
        val quads = listOf(
            quad(500.0, 300.0, 1500.0, 100.0, 0.0), quad(500.0, 420.0, 1400.0, 105.0, 0.0),
            quad(500.0, 540.0, 1450.0, 98.0, 0.0), quad(500.0, 800.0, 1500.0, 330.0, 0.0)
        )
        assertTrue(ScribiaLineLayout.typicalLineThickness(quads) < 120.0)
    }
}
