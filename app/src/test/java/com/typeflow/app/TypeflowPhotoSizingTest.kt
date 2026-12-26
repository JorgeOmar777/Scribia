package com.typeflow.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeflowPhotoSizingTest {
    @Test
    fun smallPhotosAreNotSampledOrEnlarged() {
        assertEquals(1, photoSampleSize(3000, 4000))
        assertEquals(3000 to 4000, photoTargetSize(3000, 4000, 4000))
        assertEquals(1000 to 800, photoTargetSize(1000, 800))
    }

    @Test
    fun hugeSensorPhotosAreSampledDownBeforeDecoding() {
        // 200 MP (16320 x 12240): decoded in full it needs ~800 MB.
        val sample = photoSampleSize(16320, 12240)
        assertEquals(4, sample)
        assertTrue(16320 / sample >= TYPEFLOW_MAX_PHOTO_SIDE)
        // 50 MP (8160 x 6120)
        assertEquals(2, photoSampleSize(8160, 6120))
        // 12 MP (4000 x 3000) is decoded at full size and then scaled to the cap.
        assertEquals(1, photoSampleSize(4000, 3000))
    }

    @Test
    fun targetSizeKeepsAspectRatioAndCap() {
        val (w, h) = photoTargetSize(8160, 6120)
        assertEquals(TYPEFLOW_MAX_PHOTO_SIDE, w)
        assertEquals(2400, h)
        val (pw, ph) = photoTargetSize(6120, 8160)
        assertEquals(2400, pw)
        assertEquals(TYPEFLOW_MAX_PHOTO_SIDE, ph)
    }

    @Test
    fun fullSelectionIsTheWholeImage() {
        val rect = cropPixels(3200, 2400, 0f, 0f, 1f, 1f)
        assertTrue(rect.isWholeImage(3200, 2400))
    }

    @Test
    fun selectionGetsASmallSafetyMargin() {
        val rect = cropPixels(1000, 1000, 0.2f, 0.3f, 0.8f, 0.6f, margin = 0.01f)
        assertEquals(190, rect.left)
        assertEquals(290, rect.top)
        assertEquals(810, rect.right)
        assertEquals(610, rect.bottom)
        assertFalse(rect.isWholeImage(1000, 1000))
    }

    @Test
    fun degenerateSelectionStillHasPositiveSize() {
        val rect = cropPixels(500, 400, 1f, 1f, 1f, 1f, margin = 0f)
        assertTrue(rect.width >= 1 && rect.height >= 1)
        assertTrue(rect.right <= 500 && rect.bottom <= 400)
    }
}
