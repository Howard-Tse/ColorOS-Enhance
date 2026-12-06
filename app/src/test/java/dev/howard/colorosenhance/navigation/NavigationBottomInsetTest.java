package dev.howard.colorosenhance.navigation;

import android.graphics.Insets;
import android.graphics.Rect;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import dev.howard.colorosenhance.SettingsCatalog;
import java.lang.reflect.Array;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationBottomInsetTest {
    @Test public void onlyReplacesTheBottomInsetAndLeavesWindowGeometryAlone() {
        var layout = new WindowManager.LayoutParams();
        layout.width = WindowManager.LayoutParams.MATCH_PARENT;
        layout.height = 90;
        layout.gravity = Gravity.BOTTOM;
        Insets stock = Insets.of(0, 0, 0, 56);
        assertEquals(Insets.NONE, NavigationBottomInset.smallerInset(layout, stock, 0, 3.5f));
        assertEquals(Insets.of(0, 0, 0, 28), NavigationBottomInset.smallerInset(layout, stock, 8, 3.5f));
        assertNull(NavigationBottomInset.smallerInset(layout, stock, 16, 3.5f));
        assertNull(NavigationBottomInset.smallerInset(layout, stock, 48, 3.5f));
        assertEquals(90, layout.height);
        assertEquals(56, stock.bottom);
        layout.gravity = Gravity.RIGHT;
        assertNull(NavigationBottomInset.smallerInset(layout, stock, 0, 3.5f));
        layout.gravity = Gravity.BOTTOM;
        assertNull(NavigationBottomInset.smallerInset(layout, Insets.of(0, 0, 20, 56), 0, 3.5f));
        assertNull(NavigationBottomInset.smallerInset(layout, null, 0, 3.5f));
    }

    @Test public void copiesTheNavigationProviderWithoutChangingItsIdentityOrTheGestureProviders() throws Exception {
        var adapter = new NavigationBottomInset.Providers();
        var layout = new WindowManager.LayoutParams();
        layout.width = WindowManager.LayoutParams.MATCH_PARENT;
        layout.height = 90;
        layout.gravity = Gravity.BOTTOM;
        Class<?> provider = adapter.field.getType().getComponentType();
        var constructor = provider.getConstructor(Object.class, int.class, int.class);
        var size = provider.getMethod("getInsetsSize");
        var setSize = provider.getMethod("setInsetsSize", Insets.class);
        var id = provider.getMethod("getId");
        var owner = new Object();
        var nav = constructor.newInstance(owner, 0, WindowInsets.Type.navigationBars());
        var gestures = constructor.newInstance(owner, 0, WindowInsets.Type.mandatorySystemGestures());
        setSize.invoke(nav, Insets.of(0, 0, 0, 56));
        setSize.invoke(gestures, Insets.of(0, 0, 0, 70));
        var stock = (Object[]) Array.newInstance(provider, 2);
        stock[0] = nav;
        stock[1] = gestures;
        adapter.field.set(layout, stock);

        var zero = adapter.replacement(layout, 0, 3.5f);
        assertEquals(id.invoke(nav), id.invoke(zero[0]));
        assertEquals(Insets.NONE, size.invoke(zero[0]));
        assertSame(gestures, zero[1]);
        var half = adapter.replacement(layout, 8, 3.5f);
        assertEquals(Insets.of(0, 0, 0, 28), size.invoke(half[0]));
        assertNull(adapter.replacement(layout, 48, 3.5f));
        assertSame(stock, adapter.field.get(layout));
        assertEquals(Insets.of(0, 0, 0, 56), size.invoke(nav));
    }

    @Test public void samplesTheVisibleHandleWithItsActualSizeAndOffsetEvenAtZeroInset() {
        Rect sample = new Rect();
        Rect window = new Rect(0, 2682, 1272, 2772);
        assertTrue(NavigationBottomInset.handleBounds(sample, 404, 2700, 464, 26.5f, 43.5f, window));
        assertEquals(new Rect(404, 2726, 868, 2744), sample);
        assertTrue(NavigationBottomInset.handleBounds(sample, 354, 2710, 564, 51f, 68f, window));
        assertEquals(new Rect(354, 2761, 918, 2772), sample);
        assertFalse(NavigationBottomInset.handleBounds(sample, 404, 2760, 464, 26.5f, 43.5f, window));
    }

    @Test public void exposesTheSliderOnlyWhenTheIndependentSwitchIsOn() {
        var options = SettingsCatalog.find("navigation").items();
        var toggle = options.stream().filter(item -> item.key().equals(NavigationBottomInset.ENABLED))
                .findFirst().orElseThrow();
        var slider = options.stream().filter(item -> item.key().equals(NavigationBottomInset.SIZE))
                .findFirst().orElseThrow();
        assertFalse(toggle.defaultFlag());
        assertFalse(slider.visible(Map.of()));
        assertTrue(slider.visible(Map.of(NavigationBottomInset.ENABLED, true)));
        assertFalse(slider.visible(Map.of(NavigationBottomInset.ENABLED, false)));
    }

    @Test public void localLandscapeSamplingCanWorkWithoutChangingTheAppInset() {
        assertTrue(NativeNavigationInsets.useLocalSample(false, true, Configuration.ORIENTATION_LANDSCAPE));
        assertFalse(NativeNavigationInsets.useLocalSample(false, false, Configuration.ORIENTATION_LANDSCAPE));
        assertFalse(NativeNavigationInsets.useLocalSample(false, true, Configuration.ORIENTATION_PORTRAIT));
        assertTrue(NativeNavigationInsets.useLocalSample(true, false, Configuration.ORIENTATION_PORTRAIT));
        var toggle = SettingsCatalog.find("navigation").items().stream()
                .filter(item -> item.key().equals(NavigationBottomInset.LANDSCAPE_SAMPLING))
                .findFirst().orElseThrow();
        assertFalse(toggle.defaultFlag());
        assertTrue(toggle.visible(Map.of()));
    }
}
