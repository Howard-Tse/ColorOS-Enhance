package dev.howard.colorosenhance.navigation;

import static org.junit.Assert.*;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationAppearanceTest {
    @Test public void widthsUseEachNativeLayoutAndRestoreWithoutCompounding() {
        var width = new NavigationAppearance.Width();
        var wide = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true, NavigationAppearance.LENGTH, 150));
        assertEquals(150, width.update(100, false, wide));
        assertEquals(150, width.update(150, false, wide));
        assertEquals(120, width.update(80, true, wide));
        assertEquals(80, width.update(120, false, NavigationAppearance.from(Map.of())));
    }

    @Test public void pressAndVerticalOffsetFitTheNativeDrawingViewport() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.THICKNESS, 200, NavigationAppearance.BOTTOM, 15));
        var idle = style.shape(160, 40, 6, 6, 5, 3, 2);
        var pressed = style.shape(160, 40, 6, 24, 5, 3, 2);
        assertEquals(new NavigationAppearance.Shape(20, 32, 6), idle);
        assertEquals(new NavigationAppearance.Shape(0, 32, 16), pressed);
    }

    @Test public void differentBackgroundTintsBlendAndKeepTheNativeAlpha() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.DARK_BACKGROUND, "ff0000", NavigationAppearance.LIGHT_BACKGROUND, "#0000FF"));
        assertEquals(0x90ff0000, style.color(0x90cccccc, 0));
        int halfway = style.color(0x90cccccc, .5f);
        assertEquals(0x90, halfway >>> 24);
        assertTrue(((halfway >> 16) & 255) > 0 && (halfway & 255) > 0);
        assertEquals(0x900000ff, style.color(0x90cccccc, 1));
    }

    @Test public void missingOrInvalidColorsKeepTheirOwnNativeEndpoint() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.DARK_BACKGROUND, "bad", NavigationAppearance.LIGHT_BACKGROUND, "102030"));
        assertEquals(0x80dddddd, style.color(0x80dddddd, 0f));
        assertEquals(0x80102030, style.color(0x80dddddd, 1f));
        assertEquals("", NavigationAppearance.normalizeColor(" "));
        assertEquals("#AABB00", NavigationAppearance.normalizeColor(" aabb00 "));
        assertNull(NavigationAppearance.normalizeColor("#aabb"));
    }
}
