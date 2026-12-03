package dev.howard.colorosenhance.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class HandleHsvTest {
    @Test
    fun normalizedSliderUsesTheWholeHueRange() {
        val initial = HandleHsv(0f, 0.4f, 0.7f)
        val midpoint = initial.withHueFraction(0.5f)
        assertEquals(HandleHsv(180f, 0.4f, 0.7f), midpoint)
        assertEquals(0.5f, midpoint.hueFraction, 0f)
        val end = initial.withHueFraction(1f)
        assertEquals(360f, end.hue, 0f)
        assertEquals(1f, end.hueFraction, 0f)
    }

    @Test
    fun hueIsImmediatelyVisibleFromTheDefaultBlackAndWhiteColors() {
        val black = HandleHsv(0f, 0f, 0f)
        val white = HandleHsv(0f, 0f, 1f)
        val gray = HandleHsv(0f, 0f, 0.5f)
        val green = HandleHsv(120f, 1f, 1f)
        assertEquals(green, black.withHueFraction(1f / 3f))
        assertEquals(green, white.withHueFraction(1f / 3f))
        assertEquals(green.copy(value = 0.5f), gray.withHueFraction(1f / 3f))
    }
}
