package dev.howard.colorosenhance

import dev.howard.colorosenhance.icons.IconStyles
import dev.howard.colorosenhance.icons.SpeedStyle
import org.junit.Assert.*
import org.junit.Test

class NumberScaleTest {
    @Test fun everyNumericCatalogControlKeepsItsOriginalRangeAndDefault() {
        val numbers = SettingsCatalog.GROUPS.flatMap { it.items() }
            .filter { it.adjustable() && it.options().isEmpty() }
        assertTrue(numbers.isNotEmpty())
        for (item in numbers) {
            val scale = NumberScale(item)
            for (value in listOf(item.min(), item.valueDefault(), item.max())) {
                assertEquals(item.key(), value, scale.parse(scale.decimal(value)))
                assertEquals(item.key(), value, scale.align(value))
            }
        }
    }

    @Test fun inputAndSliderAgreeOnNegativeQuarterDpAndHalfDp() {
        val margin = NumberScale(-32..64, 0, "dp", divisor = 4)
        assertEquals("-0.75 dp", margin.label(-3))
        assertEquals(-3, margin.parse("-0.75"))
        assertEquals(5, margin.parse("1,25"))
        for (invalid in listOf("-8.25", "16.25", "0.1", "", "NaN")) assertNull(margin.parse(invalid))
        val speed = NumberScale(12..40, SpeedStyle.DEFAULT.numberSize(), "dp", divisor = 2)
        assertEquals("10.5 dp", speed.label(speed.default))
        assertNull(speed.parse("10.25"))
        assertEquals(21, speed.parse("10.5"))
    }

    @Test fun weightRoundTripUsesTenUnitStepsWithoutForcingAnInvalidEntry() {
        val weight = NumberScale(100..1000, IconStyles.Lettering.DEFAULT.weight(), step = 10)
        assertEquals(590, weight.default)
        assertEquals("590", weight.label(weight.default))
        assertEquals(590, weight.align(594))
        assertEquals(600, weight.align(595))
        assertNull(weight.parse("595"))
        assertEquals(1000, weight.parse("1000"))
        assertEquals(89, weight.steps)
    }

    @Test fun privatePreviewLevelsHaveSeparateDefaultsAndLimits() {
        for ((state, range) in mapOf("low" to 0..20, "normal" to 21..100, "charging" to 0..100, "lowpower" to 0..100)) {
            val scale = NumberScale(range, previewLevel("battery", state), "%")
            assertTrue(scale.default in range)
            assertEquals("${scale.default}%", scale.label(scale.default))
            assertNull(scale.parse((range.last + 1).toString()))
            assertNull(scale.parse((range.first - 1).toString()))
        }
        val hue = NumberScale(0..3600, 0, "°", divisor = 10)
        assertEquals("123.4°", hue.label(1234))
        assertEquals(1234, hue.parse("123.4"))
    }
}
