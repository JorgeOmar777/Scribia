package com.scribia.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScribiaCtcFramesTest {
    @Test
    fun copiesOnlyTheAllowedColumns() {
        // 2 fotogramas, 5 clases del modelo; se permiten el blanco (0) y las clases 2 y 4
        val output = floatArrayOf(
            0.1f, 0.2f, 0.3f, 0.4f, 0.5f,
            0.6f, 0.7f, 0.8f, 0.9f, 1.0f
        )
        val allowed = intArrayOf(0, 2, 4)
        val characters = listOf("a", "b", "c", "d")
        val names = CtcFrames.classChars(characters, allowed)
        assertEquals(listOf("", "b", "d"), names.toList())
        val frames = CtcFrames.fromModelOutput(output, 0, 2, 5, allowed, names)
        assertEquals(2, frames.frames)
        assertEquals(3, frames.classes)
        assertEquals(0.3f, frames.probability(0, 1), 1e-6f)
        assertEquals(0.5f, frames.probability(0, 2), 1e-6f)
        assertEquals(0.6f, frames.probability(1, 0), 1e-6f)
        assertEquals(1.0f, frames.probability(1, 2), 1e-6f)
    }
}
