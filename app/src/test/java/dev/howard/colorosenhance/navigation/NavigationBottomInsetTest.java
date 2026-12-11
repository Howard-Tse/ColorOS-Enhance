package dev.howard.colorosenhance.navigation;

import android.graphics.Insets;
import android.graphics.Rect;
import android.content.ComponentName;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import dev.howard.colorosenhance.SettingsCatalog;
import java.lang.reflect.Array;
import java.util.List;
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
        assertNull(NavigationBottomInset.smallerInset(layout, stock, NavigationInsetRules.SYSTEM, 3.5f));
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

    @Test public void overlappingActivitiesReceiveIndependentNavigationSources() throws Exception {
        Class<?> stateType = Class.forName("android.view.InsetsState");
        Class<?> sourceType = Class.forName("android.view.InsetsSource");
        var sources = new NativeNavigationWindowInsets.WindowSources(stateType, sourceType);
        Object shared = stateType.getConstructor().newInstance();
        var add = stateType.getMethod("addSource", sourceType);
        var peek = stateType.getMethod("peekSource", int.class);
        var source = sourceType.getConstructor(int.class, int.class);
        var frame = sourceType.getMethod("setFrame", Rect.class);
        var getFrame = sourceType.getMethod("getFrame");
        var setVisible = sourceType.getMethod("setVisible", boolean.class);
        var display = new Rect(0, 0, 1080, 2340);
        stateType.getMethod("setDisplayFrame", Rect.class).invoke(shared, display);
        Object nav = source.newInstance(1, WindowInsets.Type.navigationBars());
        Object gestures = source.newInstance(2, WindowInsets.Type.mandatorySystemGestures());
        Object ime = source.newInstance(3, WindowInsets.Type.ime());
        frame.invoke(nav, new Rect(0, 2280, 1080, 2340));
        frame.invoke(gestures, new Rect(0, 2260, 1080, 2340));
        frame.invoke(ime, new Rect(0, 1800, 1080, 2340));
        setVisible.invoke(ime, false);
        add.invoke(shared, nav);
        add.invoke(shared, gestures);
        add.invoke(shared, ime);

        String pkg = "com.example.reader";
        var oldPage = new ComponentName(pkg, pkg + ".Home");
        var newPage = new ComponentName(pkg, pkg + ".Details");
        var profile = new NavigationInsetRules.Profile(8, List.of())
                .withActivity(newPage.getClassName(), 0);
        var rules = new NavigationInsetRules(Map.of(pkg, profile));
        int oldDp = rules.resolve(pkg, oldPage, null, 4);
        int newDp = rules.resolve(pkg, newPage, null, 4);
        Object opening = sources.resize(shared, display, newDp, 480, false);
        Object outgoing = sources.resize(shared, display, oldDp, 480, false);
        assertEquals(new Rect(0, 2340, 1080, 2340), getFrame.invoke(peek.invoke(opening, 1)));
        assertEquals(new Rect(0, 2316, 1080, 2340), getFrame.invoke(peek.invoke(outgoing, 1)));
        assertEquals(new Rect(0, 2280, 1080, 2340), getFrame.invoke(nav));
        assertSame(gestures, peek.invoke(opening, 2));
        assertSame(gestures, peek.invoke(outgoing, 2));
        assertSame(shared, sources.resize(shared, display, NavigationInsetRules.SYSTEM, 480, false));

        setVisible.invoke(ime, true);
        assertSame(shared, sources.resize(shared, display, newDp, 480, false));
        assertEquals(new Rect(0, 2340, 1080, 2340), getFrame.invoke(peek.invoke(opening, 1)));
    }

    @Test public void windowRulesLeaveTopAndSideBarsIntact() {
        Rect landscape = new Rect(0, 0, 2340, 1080);
        assertNull(NavigationBottomInset.windowInsetFrame(new Rect(2280, 0, 2340, 1080), landscape, 0, 480));
        assertNull(NavigationBottomInset.windowInsetFrame(new Rect(0, 0, 2340, 60), landscape, 0, 480));
        assertEquals(new Rect(0, 1080, 2340, 1080),
                NavigationBottomInset.windowInsetFrame(new Rect(0, 1020, 2340, 1080), landscape, 0, 480));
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

    @Test public void showsTheGlobalChoiceAndHidesTheSliderWhenKeepingStock() {
        var options = SettingsCatalog.find("navigation").items();
        var toggle = options.stream().filter(item -> item.key().equals(NavigationBottomInset.ENABLED))
                .findFirst().orElseThrow();
        var mode = options.stream().filter(item -> item.key().equals(NavigationBottomInset.GLOBAL_MODE))
                .findFirst().orElseThrow();
        var slider = options.stream().filter(item -> item.key().equals(NavigationBottomInset.SIZE))
                .findFirst().orElseThrow();
        var stock = Map.of(NavigationBottomInset.ENABLED, true, NavigationBottomInset.GLOBAL_MODE, NavigationBottomInset.STOCK);
        assertFalse(toggle.defaultFlag());
        assertFalse(mode.visible(Map.of()));
        assertTrue(mode.visible(stock));
        assertEquals("保持原厂", mode.options().get(mode.selectedOption(stock)));
        assertEquals(NavigationBottomInset.CUSTOM, mode.selectedOption(Map.of(NavigationBottomInset.ENABLED, true)));
        assertFalse(slider.visible(Map.of()));
        assertTrue(slider.visible(Map.of(NavigationBottomInset.ENABLED, true)));
        assertFalse(slider.visible(Map.of(NavigationBottomInset.ENABLED, false)));
        assertFalse(slider.visible(stock));
        assertTrue(dev.howard.colorosenhance.SettingsCoordinator.validValue("navigation",
                NavigationBottomInset.GLOBAL_MODE, NavigationBottomInset.STOCK));
        assertFalse(dev.howard.colorosenhance.SettingsCoordinator.validValue("navigation",
                NavigationBottomInset.GLOBAL_MODE, NavigationInsetRules.SYSTEM));
    }

    @Test public void stockDefaultKeepsTheSavedCustomSizeAndStillAllowsPageOverrides() {
        String pkg = "com.example.reader";
        var home = new ComponentName(pkg, pkg + ".Home");
        var detail = new ComponentName(pkg, pkg + ".Details");
        var profile = new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of())
                .withActivity(detail.getClassName(), 0);
        var rules = new NavigationInsetRules(Map.of(pkg, profile));
        var saved = new java.util.HashMap<String, Object>(Map.of(NavigationBottomInset.SIZE, 8));
        assertEquals(8, NavigationBottomInset.globalDp(saved));
        saved.put(NavigationBottomInset.GLOBAL_MODE, NavigationBottomInset.STOCK);
        int stock = NavigationBottomInset.globalDp(saved);
        assertEquals(NavigationInsetRules.SYSTEM, rules.resolve(pkg, home, null, stock));
        assertEquals(NavigationInsetRules.SYSTEM, rules.resolve("com.example.other", null, stock));
        assertEquals(0, rules.resolve(pkg, detail, null, stock));
        saved.put(NavigationBottomInset.GLOBAL_MODE, NavigationBottomInset.CUSTOM);
        assertEquals(8, NavigationBottomInset.globalDp(saved));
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
