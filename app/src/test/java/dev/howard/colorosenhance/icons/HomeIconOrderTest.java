package dev.howard.colorosenhance.icons;

import android.app.Activity;
import android.graphics.Rect;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
public class HomeIconOrderTest {
    @Test public void eachRowHasItsOwnVerticalBandAndRestorationThreshold() {
        var clearance = new CapsuleClearance();
        var smart = CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1));
        var gaps = new CapsuleAvoidance.Gaps(2, 5, 0);
        var pill = new android.graphics.RectF(200, 30, 700, 50);
        clearance.reset();
        for (float dx : new float[]{0, -1, -2, 0}) {
            clearance.begin();
            clearance.leftRow.add(10, 28);
            clearance.rightRow.add(32, 48);
            pill.right = 700 + dx;
            clearance.add(pill, smart, gaps, 2, 900);
            clearance.finish(2);
            assertTrue(Float.isInfinite(clearance.left));
            assertEquals(dx == -2 ? 708 : 710, clearance.right, .001);
        }
        clearance.begin();
        clearance.leftRow.add(32, 48);
        clearance.rightRow.add(10, 28);
        clearance.add(pill, smart, gaps, 2, 900);
        clearance.finish(2);
        assertEquals(196, clearance.left, .001);
        assertTrue(Float.isInfinite(clearance.right));
    }

    @Test public void smartAvoidanceKeepsCompactNetworkPriorityAndRespectsHiddenSlots() throws Exception {
        try (var f = new Fixture()) {
            var item = new StatusIconPainter.Item("mobile");
            item.styled = true;
            item.lastWidth = 40;
            item.fit = new IconOrderPlan.NetworkFit(36, 19, 16);
            f.wifi.layout(0, 0, 0, 40);
            f.adapter.styles(view -> view == f.mobile ? item : null, () -> true);
            var pill = new CapsuleView(f.activity.get());
            f.contents.addView(pill);
            pill.layout(510, 0, 881, 40);
            f.adapter.avoidance(CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1,
                    "capsule_avoid_left", 0)), null);
            assertTrue(f.adapter.target(f.mobile).visible());
            assertTrue(item.single);
            pill.setTranslationY(60);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(item.single);
            f.adapter.group(f.icons, new NativeIconPolicy(List.of(Set.of("mobile")), true));
            f.adapter.refresh();
            assertNull(f.adapter.target(f.mobile));
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }
    @Test public void offCenterPillFollowsBothAxesAndReleasesOnIgnoreOrHide() throws Exception {
        try (var f = new Fixture()) {
            var pill = new CapsuleView(f.activity.get());
            f.contents.addView(pill);
            pill.layout(65, 0, 250, 40);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            assertTrue(f.adapter.target(f.wifi).visible());
            var smart = CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1));
            f.adapter.avoidance(smart, null);
            assertFalse(f.adapter.target(f.wifi).visible());
            assertTrue(f.adapter.target(f.mobile).visible());
            pill.setTranslationX(640);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.wifi).visible());
            assertFalse(f.adapter.target(f.mobile).visible());
            pill.setTranslationY(41);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.mobile).visible());
            pill.setTranslationY(0);
            pill.setScaleX(.4f);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.mobile).visible());
            pill.setScaleX(1);
            pill.setTranslationX(0);
            pill.layout(55, 0, 890, 40);
            f.adapter.refresh();
            assertFalse(f.adapter.target(f.wifi).visible());
            assertFalse(f.adapter.target(f.mobile).visible());
            f.adapter.avoidance(CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 2)), null);
            assertTrue(f.adapter.target(f.mobile).visible());
            assertTrue(f.adapter.target(f.wifi).visible());
            f.adapter.avoidance(CapsuleAvoidance.DEFAULT, null);
            assertFalse(f.adapter.target(f.mobile).visible());
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }

    @Test public void stockBarReplaysChangedAreasOnlyAndRestoresLatestNativeReport() throws Exception {
        try (var f = new Fixture()) {
            var events = new ArrayList<Rect>();
            var nativeAreas = new NativeCapsuleAreas((owner, where, list) -> events.add(list.get(0)));
            var pill = new CapsuleView(f.activity.get());
            f.contents.addView(pill);
            pill.layout(200, 0, 680, 40);
            var owner = new Object();
            var stock = new Rect(260, 0, 740, 80);
            assertEquals(stock, nativeAreas.report(f.root.getRootView(), owner, "HOME", stock));
            f.adapter.avoidance(CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1,
                    "capsule_avoid_left", 0)), nativeAreas);
            int[] xy = new int[2];
            f.root.getLocationOnScreen(xy);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(List.of(new Rect(xy[0] + 200, 0, xy[0] + 680, 80)), events);
            assertNull(f.adapter.target(f.wifi));
            pill.setTranslationY(50);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(events.get(1).isEmpty());
            var resized = new Rect(170, 0, 830, 80);
            assertTrue(nativeAreas.report(f.root.getRootView(), owner, "HOME", resized).isEmpty());
            f.adapter.avoidance(CapsuleAvoidance.DEFAULT, nativeAreas);
            assertEquals(resized, events.get(2));
            f.adapter.avoidance(CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 2)), nativeAreas);
            assertTrue(events.get(3).isEmpty());
            assertTrue(nativeAreas.report(f.root.getRootView(), owner, "HOME", new Rect()).isEmpty());
            f.adapter.avoidance(CapsuleAvoidance.DEFAULT, nativeAreas);
            assertEquals(4, events.size());
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }
    @Test public void relocatedGlyphIgnoresOnlyTheRightPrivacyFade() throws Exception {
        try (var f = new Fixture()) {
            View right = f.icons;
            right.setAlpha(0);
            f.wifi.setAlpha(.75f);
            assertEquals(0, HomeIconOrder.nativeDrawAlpha(f.wifi, f.root, null), 0);
            assertEquals(.75f, HomeIconOrder.nativeDrawAlpha(f.wifi, f.root, right), 0);
            f.wifi.setVisibility(View.INVISIBLE);
            assertEquals(0, HomeIconOrder.nativeDrawAlpha(f.wifi, f.root, right), 0);
        }
    }
    @Test public void panelOverlayFollowsCarrierAlphaAndClippingDuringVerticalScroll() throws Exception {
        try (var f = new Fixture()) {
            var panel = new FrameLayout(f.activity.get());
            var carrier = new TextView(f.activity.get());
            var params = new FrameLayout.LayoutParams(120, 20);
            params.topMargin = 40;
            panel.addView(carrier, params);
            f.activity.get().setContentView(panel);
            panel.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, 300, 500);
            carrier.setAlpha(.5f);
            var rect = new android.graphics.Rect();
            assertEquals(.5f, ShadeIconOrder.carrierAlpha(carrier, panel, rect), 0);
            panel.scrollTo(0, 70);
            assertEquals(0, ShadeIconOrder.carrierAlpha(carrier, panel, rect), 0);
            panel.scrollTo(0, 0);
            assertEquals(.5f, ShadeIconOrder.carrierAlpha(carrier, panel, rect), 0);
        }
    }
    @Test public void crossSideLayoutPreservesNativeHolderIndicesAndParentsThenRestoresOwnedChanges()throws Exception{
        try(var f=new Fixture()){
            var order=new IconOrder(List.of("wifi","clock"),List.of("battery","mobile"));
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,order.encode()));f.adapter.refresh();
            assertSame(f.wifi,f.icons.getChildAt(0));assertSame(f.mobile,f.icons.getChildAt(1));assertSame(f.icons,f.wifi.getParent());
            assertEquals(140-600,f.adapter.target(f.wifi).x(),0);assertTrue(f.adapter.target(f.wifi).visible());
            assertEquals(0,f.clock.getTranslationX(),0);assertEquals(0,f.battery.getTranslationX(),0);
            assertEquals(0,f.notifications.getTranslationX(),0);assertTrue(f.notifications.getClipChildren());
            assertFalse(f.icons.getClipChildren());
            f.prefs.put("order_enabled",false);f.adapter.refresh();
            assertNull(f.adapter.target(f.wifi));assertEquals(0,f.clock.getTranslationX(),0);assertTrue(f.icons.getClipChildren());
            assertTrue(f.icons.updates>0);assertTrue(f.failures.isEmpty());
        }
    }
    @Test public void nativeBlockedOrUnavailableIconsAreNeverRevivedAndShadeOffsetsUseChosenSide()throws Exception{
        try(var f=new Fixture()){
            var order=new IconOrder(List.of("wifi","clock"),List.of("battery","mobile"));
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,order.encode(),"shade_only.wifi",true));f.adapter.refresh();
            assertEquals(0,f.clock.getTranslationX(),0);
            assertNull(f.adapter.offset(f.clock,0));assertNull(f.adapter.offset(f.clock,.5f));assertNull(f.adapter.offset(f.clock,1));
            f.wifi.blocked=true;f.adapter.refresh();assertNull(f.adapter.target(f.wifi));assertEquals(0,f.clock.getTranslationX(),0);
            f.wifi.blocked=false;f.wifi.available=false;f.adapter.refresh();assertNull(f.adapter.target(f.wifi));
        }
    }
    @Test public void nativeSourcePositionsMatchWhatIsDrawnWhileTheCombinedMirrorGraduallyRestoresItsSpacing()throws Exception{
        try(var f=new Fixture()){
            var order=new IconOrder(List.of("clock"),List.of("wifi","mobile","battery"));
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,order.encode(),"shade_only.mobile",true));f.adapter.refresh();
            float closed=f.adapter.target(f.wifi).x();
            assertEquals(0,f.adapter.offset(f.wifi,0),0);assertEquals(-20,f.adapter.offset(f.wifi,.5f),0);assertEquals(-40,f.adapter.offset(f.wifi,1),0);
            assertEquals(870-600,closed,0);
        }
    }
    @Test public void pluginResourcesCannotReplaceClockOrNotificationSourcesWithCollidingIds()throws Exception{
        try(var f=new Fixture()){
            FrameLayout plugin=new FrameLayout(f.activity.get());TextView impostor=new TextView(f.activity.get());impostor.setTag("notification_icon_area");plugin.addView(impostor);f.root.addView(plugin,0);
            impostor.layout(0,0,350,40);
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,new IconOrder(List.of("wifi","clock"),List.of("mobile","battery")).encode()));f.adapter.refresh();
            assertEquals(140-600,f.adapter.target(f.wifi).x(),0);
            assertEquals(0,f.clock.getTranslationX(),0);assertEquals(0,impostor.getTranslationX(),0);
        }
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void clockAppearanceKeepsNativeUpdatesAndRestoresStock() throws Exception {
        try (var f = new Fixture()) {
            f.clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20);
            var originalFace = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL);
            f.clock.setTypeface(originalFace);
            f.clock.setTranslationX(3);
            f.clock.setTranslationY(4);
            f.prefs.putAll(Map.of("enabled", true, "clock_weight", 650, "clock_size_percent", 115,
                    "clock_offset_x_dp", -2, "clock_offset_y_dp", 1));
            float density = f.clock.getResources().getDisplayMetrics().density;
            f.adapter.refresh();
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(23, f.clock.getTextSize(), .01f);
            assertEquals(650, f.clock.getTypeface().getWeight());
            assertEquals(3 - 2 * density, f.clock.getTranslationX(), .01f);
            assertEquals(4 + density, f.clock.getTranslationY(), .01f);
            assertNull(f.adapter.target(f.wifi));

            f.clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(27.6f, f.clock.getTextSize(), .01f);
            f.prefs.put("enabled", false);
            f.adapter.refresh();
            assertEquals(24, f.clock.getTextSize(), .01f);
            assertSame(originalFace, f.clock.getTypeface());
            assertEquals(3, f.clock.getTranslationX(), .01f);
            assertEquals(4, f.clock.getTranslationY(), .01f);
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void largeClockOffsetsStayRelativeToTheNativePositionWhenReversed() throws Exception {
        try (var f = new Fixture()) {
            f.clock.setTranslationX(3);
            f.clock.setTranslationY(4);
            float density = f.clock.getResources().getDisplayMetrics().density;
            f.prefs.putAll(Map.of("enabled", true, "clock_weight", 1000, "clock_size_percent", 150));
            for (int direction : new int[]{1, -1}) {
                f.prefs.put("clock_offset_x_dp", direction * 32);
                f.prefs.put("clock_offset_y_dp", direction * 16);
                f.adapter.refresh();
                f.root.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(3 + direction * 32 * density, f.clock.getTranslationX(), .01f);
                assertEquals(4 + direction * 16 * density, f.clock.getTranslationY(), .01f);
                assertEquals(1000, f.clock.getTypeface().getWeight());
            }
            f.prefs.put("enabled", false);
            f.adapter.refresh();
            assertEquals(3, f.clock.getTranslationX(), .01f);
            assertEquals(4, f.clock.getTranslationY(), .01f);
        }
    }

    @Test public void customGapsAndNotificationSizeFollowTheHomeOrderAndMirror() throws Exception {
        try (var f = new Fixture()) {
            var visibility = new IconVisibility(() -> StatusIconConfig.from(f.prefs));
            visibility.ordering(f.adapter);
            visibility.seamless(true);
            var order = new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS, "mobile"), List.of());
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, IconOrder.KEY, order.encode(),
                    "clock_gap_dp", 4, "status_icon_gap_dp", 2, "notification_area_gap_dp", 3,
                    "notification_icon_size_percent", 90));
            f.adapter.refresh();
            float density = f.root.getResources().getDisplayMetrics().density;
            assertEquals(90 + 4 * density - 600, f.adapter.target(f.wifi).x(), .01f);
            assertEquals(30 + 9 * density, visibility.mirrored(f.notifications).dx(), .01f);
            assertEquals(.9f, f.adapter.notificationScale(f.notifications), 0);
            assertEquals(1f, f.adapter.notificationScale(f.icons), 0);

            f.prefs.put("order_enabled", false);
            f.adapter.refresh();
            assertEquals(4 * density, visibility.mirrored(f.notifications).dx(), .01f);
            assertFalse(f.adapter.target(f.wifi).drawOnly());
            f.prefs.put("enabled", false);
            f.adapter.refresh();
            assertEquals(0, visibility.mirrored(f.notifications).dx(), 0);
            assertEquals(1f, f.adapter.notificationScale(f.notifications), 0);
        }
    }

    @Test public void oemClockUsesTheFirmwareSizeEvenWhenThePaintWasAlreadyScaled() throws Exception {
        try (var f = new Fixture()) {
            f.adapter.clockBaseline(clock -> clock == f.clock ? 46 : 0);
            f.clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 53);
            f.prefs.putAll(Map.of("enabled", true, "clock_size_percent", 116));
            f.adapter.refresh();
            assertEquals(53, f.clock.getTextSize(), .01f);
            f.prefs.put("clock_size_percent", 100);
            f.adapter.refresh();
            assertEquals(46, f.clock.getTextSize(), .01f);
        }
    }

    @Test public void notificationClockDrawingsKeepMatchingAsTheNativeHandoffReverses() throws Exception {
        try (var f = new Fixture()) {
            FrameLayout mirror = new FrameLayout(f.activity.get());
            TextView header = new TextView(f.activity.get());
            mirror.setAlpha(.4f);
            header.setAlpha(.6f);
            for (float ratio : new float[]{.75f, 1.16f, 1.35f}) {
                var appearance = new StatusBarClock.Motion(ratio, 12f, -8f, 2f);
                for (float progress : new float[]{0f, .25f, .7f, 1f, .7f, .25f, 0f}) {
                    float nativeScale = 1 + 2 * progress;
                    mirror.setScaleX(nativeScale); mirror.setScaleY(nativeScale);
                    header.setScaleX(nativeScale); header.setScaleY(nativeScale);
                    mirror.setTranslationX(80); mirror.setTranslationY(90);
                    header.setTranslationX(200); header.setTranslationY(120);

                    NotificationClockTransition.align(mirror, header, appearance, progress);

                    assertEquals(header.getScaleX(), mirror.getScaleX() * ratio, .001f);
                    assertEquals(header.getScaleY(), mirror.getScaleY() * ratio, .001f);
                    assertEquals(header.getTranslationX() - 200,
                            mirror.getTranslationX() - 80 + 12 * mirror.getScaleX(), .001f);
                    assertEquals(header.getTranslationY() - 120,
                            mirror.getTranslationY() - 90 - 6 * mirror.getScaleY(), .001f);
                    assertEquals(nativeScale + (ratio - 1) * (1 - progress), header.getScaleX(), .001f);
                    assertEquals(.4f, mirror.getAlpha(), 0);
                    assertEquals(.6f, header.getAlpha(), 0);
                }
            }
        }
    }

    @Test public void nativeBurnInShiftMovesTheCustomizedClockAndBothLeftGapsTogether() throws Exception {
        try (var f = new Fixture()) {
            var wrapper = new FrameLayout(f.activity.get());
            wrapper.setTag("clock_for_fake");
            f.leftRow.removeView(f.clock);
            f.leftRow.addView(wrapper, 0);
            wrapper.addView(f.clock);
            wrapper.layout(0, 0, 70, 40);
            f.clock.layout(0, 0, 70, 40);
            f.adapter.notificationDrawing(true);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS), List.of()).encode(),
                    "clock_size_percent", 116, "clock_offset_x_dp", 2, "clock_gap_dp", -4,
                    "notification_area_gap_dp", 1));
            f.adapter.refresh();
            var motion = f.adapter.clockMotion(wrapper);
            assertNotNull(motion);
            float sourceX = f.clock.getTranslationX();
            float iconX = f.adapter.target(f.wifi).x();
            float notificationX = f.adapter.notificationOffset(f.notifications);

            for (float shift : new float[] {-10f, 7f, 0f}) {
                f.contents.setTranslationX(shift);
                f.root.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(shift, f.contents.getTranslationX(), 0);
                assertEquals(sourceX, f.clock.getTranslationX(), 0);
                assertEquals(iconX, f.adapter.target(f.wifi).x(), .001f);
                assertEquals(notificationX, f.adapter.notificationOffset(f.notifications), .001f);
                assertEquals(motion, f.adapter.clockMotion(wrapper));
            }
        }
    }

    @Test public void growingNotificationRegionMovesAnOrderedIconOutOfItsWayAndThenRestoresIt()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,
                    new IconOrder(List.of("wifi"),List.of("mobile")).encode()));
            f.adapter.refresh();
            assertEquals(140-600,f.adapter.target(f.wifi).x(),0);

            f.notifications.layout(70,0,470,40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(f.adapter.target(f.wifi).visible());
            assertEquals(0,f.notifications.getTranslationX(),0);

            f.notifications.layout(70,0,180,40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(200-600,f.adapter.target(f.wifi).x(),0);
        }
    }

    @Test public void mergedRadioUsesOnlyItsPaintedWidthAtTheCapsuleAndExpandsWithoutRemeasuring() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.put("enabled", true);
            var item = new StatusIconPainter.Item("mobile");
            item.styled = true;
            item.lastWidth = 40;
            item.fit = new IconOrderPlan.NetworkFit(36, 19, 16);
            f.mobile.setPadding(8, 0, 9, 0);
            f.wifi.layout(0, 0, 0, 40);
            f.adapter.styles(view -> view == f.mobile ? item : null, () -> true);
            var pill = new CapsuleView(f.activity.get());
            f.contents.addView(pill);
            int buffer = Math.round(4 * f.root.getResources().getDisplayMetrics().density);
            for (int room : new int[]{40, 36, 35, 19, 16, 15, 0, 17, 40, 60}) {
                pill.layout(365, 0, 900 - buffer - room, 40);
                f.adapter.refresh();
                var target = f.adapter.target(f.mobile);
                assertEquals("room=" + room, room >= 16, target.visible());
                assertEquals("room=" + room, room >= 16 && room < 36, item.single);
                if (target.visible()) assertEquals(260, target.x(), .01);
                assertEquals(40, f.mobile.getWidth());
            }
            pill.layout(365, 0, 900 - buffer - 20, 40);
            f.adapter.refresh();
            assertTrue(item.single);
            pill.setVisibility(View.INVISIBLE);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(item.single);
            assertTrue(f.adapter.target(f.mobile).visible());
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }

    @Test public void hiddenCapsuleWithRetainedWidthReleasesBothSidesBeforeTheNextLayout() throws Exception {
        try (var f = new Fixture()) {
            FrameLayout host = new FrameLayout(f.activity.get());
            var longPill = new CapsuleView(f.activity.get());
            var shortPill = new CapsuleView(f.activity.get());
            f.contents.addView(host);
            host.addView(longPill);
            host.addView(shortPill);
            host.layout(0, 0, 1000, 60);
            longPill.layout(48, 0, 882, 40);
            shortPill.layout(420, 0, 576, 40);
            shortPill.setVisibility(View.INVISIBLE);
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,
                    IconOrder.KEY,new IconOrder(List.of("wifi"),List.of("mobile")).encode()));
            f.adapter.refresh();
            assertFalse(f.adapter.target(f.wifi).visible());
            assertFalse(f.adapter.target(f.mobile).visible());

            longPill.setVisibility(View.INVISIBLE);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(834, longPill.getWidth());
            assertTrue(f.adapter.target(f.wifi).visible());
            assertTrue(f.adapter.target(f.mobile).visible());

            longPill.setVisibility(View.VISIBLE);
            shortPill.setVisibility(View.VISIBLE);
            longPill.setAlpha(0);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.wifi).visible());
            assertTrue(f.adapter.target(f.mobile).visible());

            longPill.setAlpha(1);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(f.adapter.target(f.mobile).visible());
            host.setAlpha(0);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.wifi).visible());
            assertTrue(f.adapter.target(f.mobile).visible());
        }
    }

    @Test public void notificationAreaCanSitBetweenLeftIconsAndMovesAsOneNativeDrawing()throws Exception{
        try(var f=new Fixture()){
            var visibility=new IconVisibility(()->StatusIconConfig.from(f.prefs));
            visibility.ordering(f.adapter);visibility.seamless(true);
            var order=new IconOrder(List.of("wifi",IconOrder.NOTIFICATIONS,"mobile"),List.of());
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,order.encode()));
            f.adapter.refresh();

            assertEquals(90-600,f.adapter.target(f.wifi).x(),0);
            assertEquals(170-600,f.adapter.target(f.mobile).x(),0);
            assertTrue(f.adapter.target(f.wifi).drawOnly());
            assertEquals(0,f.wifi.getX(),0);
            assertEquals(30,visibility.transform(f.leftRow,f.notifications).dx(),0);
            assertEquals(30,visibility.mirrored(f.notifications).dx(),0);
            assertEquals(0,visibility.mirrored(f.leftRow).dx(),0);
            assertEquals(0,f.notifications.getTranslationX(),0);
            assertEquals(0,f.clock.getTranslationX(),0);
            assertEquals(0,f.battery.getTranslationX(),0);

            f.prefs.put("shade_only.wifi",true);
            f.adapter.refresh();
            assertEquals(140-600,f.adapter.target(f.mobile).x(),0);
            assertEquals(0,visibility.mirrored(f.notifications).dx(),0);

            f.prefs.remove("shade_only.wifi");
            f.adapter.notificationReflow(NotificationIconContainer.class.getMethod("updateState"));
            f.notifications.layout(70,0,470,40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(f.wifi).visible());
            assertFalse(f.adapter.target(f.mobile).visible());
            assertEquals(30,visibility.mirrored(f.notifications).dx(),0);
            int available = (int) (380 - 4 * f.root.getResources().getDisplayMetrics().density);
            assertEquals(available, f.adapter.notificationWidth(f.notifications, 400));
            assertEquals(1, f.notifications.updates);
            assertEquals(400, f.notifications.getWidth());

            f.notifications.layout(70,0,120,40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(30,visibility.mirrored(f.notifications).dx(),0);
            assertEquals(50, f.adapter.notificationWidth(f.notifications, 50));
            assertEquals(2, f.notifications.updates);
            f.prefs.put("order_enabled",false);
            f.adapter.refresh();
            assertEquals(0,visibility.transform(f.leftRow,f.notifications).dx(),0);
            assertEquals(0,visibility.mirrored(f.notifications).dx(),0);
        }
    }

    @Test public void unknownNativePolicyKeepsAllOriginalGeometryAndDoesNotRelaxClipping()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,new IconOrder(List.of("battery"),List.of("clock","wifi","mobile")).encode()));
            f.adapter.group(f.icons,new NativeIconPolicy(List.of(),false));f.adapter.refresh();
            assertNull(f.adapter.target(f.wifi));assertEquals(0,f.clock.getTranslationX(),0);assertEquals(0,f.battery.getTranslationX(),0);
            assertTrue(f.icons.getClipChildren());assertTrue(f.failures.isEmpty());
        }
    }
    @Test public void leftNotificationBudgetKeepsWholeScaledIconsAndRespectsEarlierSlots() throws Exception {
        try (var f = new Fixture()) {
            f.adapter.notificationDrawing(true);
            f.adapter.notificationReflow(NotificationIconContainer.class.getMethod("updateState"));
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, "clock_gap_dp", 2,
                    "notification_icon_size_percent", 120, IconOrder.KEY,
                    new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS), List.of("mobile")).encode()));
            var capsule = new CapsuleView(f.activity.get());
            f.root.addView(capsule);
            capsule.layout(156, 0, 844, 40);
            var notification = new View(f.activity.get());
            f.notifications.addView(notification);
            notification.layout(0, 0, 24, 32);
            f.adapter.refresh();
            assertTrue(f.adapter.target(f.wifi).visible());
            assertTrue(f.adapter.notificationFits(f.notifications, notification));
            notification.setTranslationX(10);
            assertFalse(f.adapter.notificationFits(f.notifications, notification));
            capsule.layout(111, 0, 889, 40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(f.adapter.target(f.wifi).visible());
            assertEquals(0, f.adapter.notificationWidth(f.notifications, 50));
            assertFalse(f.adapter.notificationFits(f.notifications, notification));
        }
    }
    @Test public void returningCapsuleAllocatesRingerBeforeBothFormsOfNotificationCount() throws Exception {
        try (var f = new Fixture()) {
            var area = new FrameLayout(f.activity.get());
            var badge = new NotificationBadgeView(f.activity.get());
            f.leftRow.removeView(f.notifications);
            f.notifications.setTag(null);
            area.setTag("notification_icon_area");
            area.addView(f.notifications);
            area.addView(badge);
            f.leftRow.addView(area);
            area.layout(70, 0, 120, 40);
            f.notifications.layout(0, 0, 50, 40);
            badge.layout(0, 0, 16, 32);
            var ringer = new NativeIcon(f.activity.get(), "mute");
            f.icons.addView(ringer);
            ringer.layout(0, 0, 30, 40);
            var capsule = new CapsuleView(f.activity.get());
            f.root.addView(capsule);
            capsule.layout(123, 0, 877, 40);
            capsule.setVisibility(View.INVISIBLE);
            var visibility = new IconVisibility(() -> StatusIconConfig.from(f.prefs));
            visibility.ordering(f.adapter);
            visibility.seamless(true);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, IconOrder.KEY,
                    new IconOrder(List.of("mute", IconOrder.NOTIFICATIONS), List.of("wifi", "mobile")).encode()));
            f.adapter.refresh();
            assertTrue(f.adapter.target(ringer).visible());
            assertEquals(1, visibility.transform(area, badge).alpha(), 0);

            // Native layout can hide the right-side source as the capsule returns.
            ringer.setVisibility(View.INVISIBLE);
            capsule.setVisibility(View.VISIBLE);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertNotNull(f.adapter.target(ringer));
            assertFalse(f.adapter.target(ringer).visible());
            assertTrue(f.adapter.overflowedOnLeft(ringer));
            assertEquals(0, f.adapter.notificationWidth(f.notifications, 50));
            assertEquals(0, visibility.transform(area, badge).alpha(), 0);
            assertEquals(0, visibility.mirrored(badge).alpha(), 0);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(0, visibility.transform(area, badge).alpha(), 0);

            capsule.layout(135, 0, 865, 40);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(f.adapter.target(ringer).visible());
            assertEquals(0, visibility.transform(area, badge).alpha(), 0);
            capsule.setVisibility(View.INVISIBLE);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(1, visibility.transform(area, badge).alpha(), 0);
        }
    }
    @Test public void lockExitRestoresPreviouslyCoveredLeftSlotsWithoutWaitingForNativeAddAnimation() throws Exception {
        try (var f = new Fixture()) {
            f.adapter.notificationDrawing(true);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, IconOrder.KEY,
                    new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS), List.of("mobile")).encode()));
            var bounds = new dev.lsposed.fluidcloud.StatusBarCapsuleBounds();
            var update = IconReflection.method(bounds.getClass(), "update", View.class, View.class,
                    android.graphics.RectF.class, boolean.class);
            update.invoke(bounds, f.root, f.root, new android.graphics.RectF(110, 0, 890, 40), true);
            f.adapter.refresh();
            assertTrue(f.adapter.overflowedOnLeft(f.wifi));
            f.icons.animationPasses.clear();
            try {
                update.invoke(bounds, f.root, f.root, new android.graphics.RectF(480, 0, 520, 40), true);
                f.root.getViewTreeObserver().dispatchOnGlobalLayout();
                // A native hook can query the new geometry before the actual draw.
                assertTrue(f.adapter.target(f.wifi).visible());
                f.root.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(List.of(false), f.icons.animationPasses);
                assertTrue(f.icons.mIsEnableAnimation);
            } finally {
                update.invoke(bounds, f.root, f.root, null, false);
            }
        }
    }
    @Test public void dynamicNativeSlotsAreDiscoveredAndRemovedWithoutRestoringUnchangedSources()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,new IconOrder(List.of("mute","clock"),List.of("wifi","mobile","battery")).encode()));
            f.adapter.refresh();float original=f.clock.getTranslationX();
            var volume=new NativeIcon(f.activity.get(),"volume");f.icons.addView(volume,0);volume.layout(0,0,24,40);
            f.root.getViewTreeObserver().dispatchOnGlobalLayout();f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(140-600,f.adapter.target(volume).x(),0);assertEquals(original,f.clock.getTranslationX(),0);
            assertSame(f.icons,f.wifi.getParent());assertTrue(f.failures.isEmpty());
            f.icons.removeView(volume);f.root.getViewTreeObserver().dispatchOnGlobalLayout();f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(f.adapter.target(volume));assertEquals(original,f.clock.getTranslationX(),0);
        }
    }
    @Test public void layoutReusesTheHierarchyButDetectsAReplacementOfTheSameWidth() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,
                    new IconOrder(List.of("wifi"),List.of("mobile")).encode()));
            f.adapter.refresh();
            int updates = f.icons.updates;
            for (int i = 0; i < 5; i++) {
                f.root.getViewTreeObserver().dispatchOnGlobalLayout();
                f.root.getViewTreeObserver().dispatchOnPreDraw();
            }
            assertEquals(updates, f.icons.updates);
            f.icons.removeView(f.wifi);
            var replacement = new NativeIcon(f.activity.get(), "wifi");
            f.icons.addView(replacement, 0);
            replacement.layout(0, 0, 30, 40);
            f.root.getViewTreeObserver().dispatchOnGlobalLayout();
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(f.adapter.target(f.wifi));
            assertTrue(f.adapter.target(replacement).visible());
            assertTrue(f.adapter.onLeft(replacement));
        }
    }
    @Test public void nativeAnimationCannotMoveTheOrderedPresentationAwayFromItsTarget()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,new IconOrder(List.of("wifi","clock"),List.of("mobile","battery")).encode()));
            f.adapter.refresh();
            for(float nativeX:new float[]{0,-80,-200,-580}){
                f.wifi.setX(nativeX);
                assertEquals(140,600+f.wifi.getX()+f.adapter.offset(f.wifi,0),.001f);
                f.root.getViewTreeObserver().dispatchOnPreDraw();
            }
        }
    }
    @Test public void iconsMovedLeftFollowTheLeftCapsuleAnimationUnderTheRightNativeCanvas() throws Exception {
        try (var f = new Fixture()) {
            f.adapter.notificationDrawing(true);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            f.leftRow.coord = -8;
            f.rightRow.coord = 10;
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(132, 600 + f.wifi.getX() + 10 + f.adapter.offset(f.wifi, 0), .01f);
            assertEquals(132, 600 + f.wifi.getX() + f.adapter.shadeDepartureOffset(f.wifi, 0), .01f);
            f.leftRow.coord = f.rightRow.coord = 0;
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(140, 600 + f.wifi.getX() + f.adapter.offset(f.wifi, 0), .01f);
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void movedIconRendersInTheStatusBarRootAndIsAbsentFromTheRightMirrorSource() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS), List.of("mobile")).encode()));
            var visibility = new IconVisibility(() -> StatusIconConfig.from(f.prefs));
            visibility.ordering(f.adapter);
            visibility.seamless(true);
            f.adapter.rootDrawing(true);
            f.wifi.setBackgroundColor(android.graphics.Color.WHITE);
            f.adapter.refresh();

            assertEquals(0, visibility.transform(f.icons, f.wifi).alpha(), 0);
            assertEquals(0, visibility.mirrored(f.wifi).alpha(), 0);
            var pixels = android.graphics.Bitmap.createBitmap(1000, 80, android.graphics.Bitmap.Config.ARGB_8888);
            visibility.drawOrderedLeft(f.root, new android.graphics.Canvas(pixels));
            assertEquals(android.graphics.Color.WHITE, pixels.getPixel(95, 10));
            assertEquals(android.graphics.Color.TRANSPARENT, pixels.getPixel(605, 10));
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void relocatedIconsRerecordWhenOnlyNativeOpacityOrShadeProgressChanges() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi", IconOrder.NOTIFICATIONS), List.of("mobile")).encode()));
            var visibility = new IconVisibility(() -> StatusIconConfig.from(f.prefs));
            visibility.ordering(f.adapter);
            visibility.seamless(true);
            f.adapter.rootDrawing(true);
            f.wifi.setBackgroundColor(android.graphics.Color.WHITE);
            f.adapter.refresh();

            var pixels = android.graphics.Bitmap.createBitmap(1000, 80, android.graphics.Bitmap.Config.ARGB_8888);
            var canvas = new android.graphics.Canvas(pixels);
            java.util.function.IntConsumer assertFrame = alpha -> {
                int before = f.root.invalidations;
                f.root.getViewTreeObserver().dispatchOnPreDraw();
                assertTrue(f.root.invalidations > before);
                pixels.eraseColor(android.graphics.Color.TRANSPARENT);
                visibility.drawOrderedLeft(f.root, canvas);
                assertEquals(alpha, android.graphics.Color.alpha(pixels.getPixel(95, 10)));
                assertEquals(140 - 50 - 600, f.adapter.target(f.wifi).x(), .01f);
            };
            f.rightRow.setAlpha(.5f); // HOME side hides during app/overview transitions.
            assertFrame.accept(128);
            f.icons.setTransitionAlpha(.5f); // Native panel/scene transition property.
            assertFrame.accept(64);
            f.right.setVisibility(View.INVISIBLE);
            assertFrame.accept(0);
            f.right.setVisibility(View.VISIBLE);
            assertFrame.accept(64);
            f.icons.setTransitionAlpha(1);
            f.rightRow.setAlpha(1);
            assertFrame.accept(255);

            int before = f.root.invalidations;
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(before, f.root.invalidations);
            visibility.fraction(.4f);
            assertTrue(f.root.invalidations > before);
        }
    }

    @Test public void clearAllReservesRoomForIconsStillFadingInTheNotificationRow() throws Exception {
        try (var f = new Fixture()) {
            f.adapter.notificationDrawing(true);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            int nativePasses = f.icons.updates;
            var transientIcon = new View(f.activity.get());
            transientIcon.layout(76, 0, 102, 30);
            IconReflection.method(FrameLayout.class, "addTransientView", View.class, int.class)
                    .invoke(f.notifications, transientIcon, 0);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(192 - 600, f.adapter.target(f.wifi).x(), 0);
            IconReflection.method(FrameLayout.class, "removeTransientView", View.class)
                    .invoke(f.notifications, transientIcon);
            f.root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(140 - 600, f.adapter.target(f.wifi).x(), 0);
            assertEquals(nativePasses, f.icons.updates);
        }
    }
    @Test public void orderingSwitchHandsBackNativeGeometryWithoutADeferredAnimation()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,"shade_only.mobile",true,IconOrder.KEY,new IconOrder(List.of("wifi","clock"),List.of("mobile","battery")).encode()));
            f.adapter.refresh();assertFalse(f.icons.animationPasses.getLast());assertTrue(f.icons.mIsEnableAnimation);
            assertEquals(140-600,f.wifi.getX(),0);
            f.prefs.put("order_enabled",false);f.adapter.refresh();
            assertEquals(0,f.wifi.getX(),0);assertEquals(30,f.mobile.getX(),0);
            assertFalse(f.icons.animationPasses.getLast());assertTrue(f.icons.mIsEnableAnimation);
            assertNull(f.adapter.offset(f.wifi,0));
        }
    }
    @Test public void hiddenBatteryWrapperCannotCompactAnAlreadyOrderedIconContainerAgain()throws Exception{
        try(var f=new Fixture()){
            var visibility=new IconVisibility(()->StatusIconConfig.from(f.prefs));visibility.ordering(f.adapter);
            visibility.special(f.battery,"battery");visibility.seamless(true);
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,"shade_only.battery",true,
                    IconOrder.KEY,new IconOrder(List.of("clock"),List.of("wifi","mobile","battery")).encode()));
            f.adapter.refresh();var frame=visibility.begin(f.rightRow);
            try{assertEquals(0,visibility.transform(f.rightRow,f.icons).dx(),0);assertEquals(0,visibility.transform(f.rightRow,f.battery).alpha(),0);}
            finally{visibility.end(frame);}
        }
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void shadeAndNativeMirrorMeetAtEveryFractionAndKeepTheCarrierClear()throws Exception{
        try(var f=new Fixture()){
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,
                    IconOrder.KEY,new IconOrder(List.of("wifi"),List.of("mobile")).encode()));
            f.adapter.refresh();

            FrameLayout panel=new FrameLayout(f.activity.get());
            FrameLayout right=new FrameLayout(f.activity.get());
            NativeGroup icons=new NativeGroup(f.activity.get());
            NativeIcon wifi=new NativeIcon(f.activity.get(),"wifi"),mobile=new NativeIcon(f.activity.get(),"mobile");
            TextView carrier=new TextView(f.activity.get());
            Mirror mirror=new Mirror(f.activity.get(),f.icons);
            panel.addView(carrier);panel.addView(right);panel.addView(mirror);
            right.addView(icons);icons.addView(wifi);icons.addView(mobile);f.root.addView(panel);
            panel.layout(0,0,1000,80);
            carrier.setText("Carrier");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(260,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));
            carrier.layout(20,0,280,40);
            right.layout(600,0,980,40);icons.layout(0,0,380,40);
            wifi.layout(310,0,340,40);mobile.layout(340,0,380,40);
            mirror.layout(500,0,920,40);

            ShadeIconOrder shade=new ShadeIconOrder(()->StatusIconConfig.from(f.prefs),f.adapter,view->1f,f.failures::add);
            shade.group(icons,new NativeIconPolicy(List.of(),true));
            for(var icon:List.of(wifi,mobile))shade.icon(icon,icon.slot,
                    NativeIcon.class.getMethod("isIconVisible"),NativeIcon.class.getMethod("isIconBlocked"));
            shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),false,() -> false);
            int[] coordinates=new int[2];
            f.wifi.getLocationOnScreen(coordinates);
            float homeX=coordinates[0]+f.adapter.offset(f.wifi,0);
            wifi.getLocationOnScreen(coordinates);
            float nativeX=coordinates[0];
            carrier.getLocationOnScreen(coordinates);
            float afterCarrier=coordinates[0]+carrier.getLayout().getLineRight(0)
                    +4*carrier.getResources().getDisplayMetrics().density;

            var outward = new java.util.HashMap<Float,Float>();
            for(float fraction:new float[]{.12f,.58f,1,.58f,.12f}){
                shade.notificationFraction(fraction);
                panel.getViewTreeObserver().dispatchOnPreDraw();
                float realX=nativeX+shade.offset(wifi);
                assertTrue(realX >= afterCarrier - .01f && realX <= homeX + .01f);
                assertEquals(ShadeIconOrder.interpolate(homeX,afterCarrier,ShadeMotion.horizontal(fraction)),realX,.01f);
                Float earlier = outward.put(fraction, realX);
                if (earlier != null) assertEquals(earlier, realX, .01f);

                var prior=shade.enterMirror(mirror);
                try {
                    mirror.getLocationOnScreen(coordinates);
                    float mirrorX=coordinates[0]+mirror.getWidth()-f.icons.getWidth()+f.wifi.getX();
                    assertEquals(realX,mirrorX+shade.offset(f.wifi),.01f);
                }finally{shade.exitMirror(prior);}
                assertSame(icons,wifi.getParent());
            }
            shade.notificationFraction(1);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            for(float translation:new float[]{-64,76,0}){
                carrier.setTranslationX(translation);
                right.setTranslationX(-translation);
                panel.getViewTreeObserver().dispatchOnPreDraw();
                wifi.getLocationOnScreen(coordinates);
                assertEquals(afterCarrier+translation,coordinates[0]+shade.offset(wifi),.01f);
            }
            assertTrue(shade.suppressed(wifi));
            assertTrue(right.getClipChildren());

            // A width-hidden icon uses the carrier's animation in both panels.
            f.notifications.layout(70, 0, 470, 40);
            wifi.setBackgroundColor(android.graphics.Color.WHITE);
            var overflowFrame = android.graphics.Bitmap.createBitmap(1000, 80, android.graphics.Bitmap.Config.ARGB_8888);
            var overflowCanvas = new android.graphics.Canvas(overflowFrame);
            for (boolean controls : new boolean[]{false, true}) {
                shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),controls,() -> false);
                for (float fraction : new float[]{.12f, .68f, .3f}) {
                    float translationX = 25 * fraction;
                    carrier.setTranslationX(translationX);
                    carrier.setTranslationY(25);
                    carrier.setTransitionAlpha(fraction);
                    right.setAlpha(.8f);
                    right.setTranslationY(-8);
                    if (controls) shade.controlsFraction(mirror, fraction);
                    else shade.notificationFraction(fraction);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    assertFalse(f.adapter.target(f.wifi).visible());
                    assertEquals(afterCarrier + translationX, nativeX + shade.offset(wifi), .01f);
                    var mirrorScope = shade.enterMirror(mirror);
                    try {
                        assertTrue(shade.suppressed(f.wifi));
                        assertNull(shade.offset(f.wifi));
                    } finally { shade.exitMirror(mirrorScope); }
                    overflowFrame.eraseColor(android.graphics.Color.TRANSPARENT);
                    panel.draw(overflowCanvas);
                    int iconX = Math.round(afterCarrier + translationX) + 5;
                    assertEquals(Math.round(255 * fraction),
                            android.graphics.Color.alpha(overflowFrame.getPixel(iconX, 60)));
                    assertEquals(0, android.graphics.Color.alpha(overflowFrame.getPixel(iconX, 6)));
                }
            }
            // On lockscreen, the left icon fades with the carrier even if its HOME
            // counterpart can be drawn. The unlocked control center still uses that source.
            f.notifications.layout(70, 0, 70, 40);
            var keyguard = new java.util.concurrent.atomic.AtomicBoolean(true);
            shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),true,keyguard::get);
            for (float fraction : new float[]{.04f, .68f, 1f, .3f, .04f}) {
                carrier.setTranslationX(30 * fraction);
                carrier.setTransitionAlpha(fraction);
                shade.controlsFraction(mirror, fraction);
                panel.getViewTreeObserver().dispatchOnPreDraw();
                assertTrue(f.adapter.target(f.wifi).visible());
                float expectedX = afterCarrier + carrier.getTranslationX();
                assertEquals(expectedX, nativeX + shade.offset(wifi), .01f);
                var mirrorScope = shade.enterMirror(mirror);
                try {
                    assertTrue(shade.suppressed(f.wifi));
                    assertNull(shade.offset(f.wifi));
                    assertNotNull(shade.offset(f.mobile));
                } finally { shade.exitMirror(mirrorScope); }
                overflowFrame.eraseColor(android.graphics.Color.TRANSPARENT);
                panel.draw(overflowCanvas);
                assertEquals(Math.round(255 * fraction),
                        android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(expectedX) + 5, 60)));
                assertEquals(0, android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(homeX) + 5, 6)));
            }
            shade.controlsFraction(mirror, 0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertNotNull(shade.offset(wifi));
            carrier.setTransitionAlpha(0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(shade.offset(wifi));
            assertFalse(shade.suppressed(wifi));
            carrier.setTransitionAlpha(1);
            shade.controlsFraction(mirror, 1);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            keyguard.set(false);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            var unlockedMirror = shade.enterMirror(mirror);
            try { assertNotNull(shade.offset(f.wifi)); }
            finally { shade.exitMirror(unlockedMirror); }

            panel.scrollTo(0, 200);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            var scrolledMirror = shade.enterMirror(mirror);
            try {
                assertTrue(shade.suppressed(f.wifi));
                assertNull(shade.offset(f.wifi));
            } finally { shade.exitMirror(scrolledMirror); }
            overflowFrame.eraseColor(android.graphics.Color.TRANSPARENT);
            panel.draw(overflowCanvas);
            assertEquals(0, android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(afterCarrier) + 5, 60)));

            // Closing can reset the scroll position before the next frame.
            // Keep the left slot with the carrier and skip the HOME mirror.
            f.wifi.setBackgroundColor(android.graphics.Color.WHITE);
            panel.scrollTo(0, 0);
            carrier.setTranslationX(0);
            carrier.setTransitionAlpha(.25f);
            shade.controlsFraction(mirror, .6f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            float closingX = afterCarrier + carrier.getTranslationX();
            assertEquals(closingX, nativeX + shade.offset(wifi), .01f);
            var closingMirror = shade.enterMirror(mirror);
            try {
                assertTrue(shade.suppressed(f.wifi));
                assertNull(shade.offset(f.wifi));
                assertNotNull(shade.offset(f.mobile));
            } finally { shade.exitMirror(closingMirror); }
            overflowFrame.eraseColor(android.graphics.Color.TRANSPARENT);
            panel.draw(overflowCanvas);
            assertEquals(64, android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(closingX) + 5, 60)));
            assertEquals(0, android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(homeX) + 5, 6)));

            carrier.setTransitionAlpha(0);
            right.setVisibility(View.INVISIBLE);
            shade.controlsFraction(mirror, 0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            overflowFrame.eraseColor(android.graphics.Color.TRANSPARENT);
            panel.draw(overflowCanvas);
            assertEquals(0, android.graphics.Color.alpha(overflowFrame.getPixel(Math.round(homeX) + 5, 6)));
            assertFalse(shade.suppressed(f.wifi));

            carrier.setTransitionAlpha(1);
            right.setVisibility(View.VISIBLE);
            shade.controlsFraction(mirror, .6f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            var returnedMirror = shade.enterMirror(mirror);
            try { assertNotNull(shade.offset(f.wifi)); }
            finally { shade.exitMirror(returnedMirror); }

            // Scrolling back into view before dismissing restores the normal handoff.
            shade.controlsFraction(mirror, 1);
            panel.scrollTo(0, 200);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            panel.scrollTo(0, 0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            shade.controlsFraction(mirror, .6f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            var visibleCarrierMirror = shade.enterMirror(mirror);
            try { assertNotNull(shade.offset(f.wifi)); }
            finally { shade.exitMirror(visibleCarrierMirror); }

            carrier.setTranslationX(0);
            carrier.setTranslationY(0);
            carrier.setTransitionAlpha(1);
            right.setTranslationY(0);
            right.setAlpha(1);
            shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),false,() -> false);

            // Clearing the notifications can shrink the row and hide the shade
            // mirror before the separate status bar has rendered its next frame.
            f.wifi.setBackgroundColor(android.graphics.Color.WHITE);
            f.notifications.layout(70, 0, 70, 40);
            shade.notificationFraction(.58f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(shade.suppressed(f.wifi));
            f.right.setAlpha(0);
            shade.notificationFraction(.06f);
            assertFalse(shade.suppressed(f.wifi)); // The callback unblocks HOME before either window draws.
            panel.getViewTreeObserver().dispatchOnPreDraw();
            int restingX = 600 + Math.round(f.wifi.getX() + f.adapter.offset(f.wifi, 0));
            var capture = android.graphics.Bitmap.createBitmap(1000, 80, android.graphics.Bitmap.Config.ARGB_8888);
            var canvas = new android.graphics.Canvas(capture);
            var replay = shade.enterMirror(mirror);
            try { assertTrue(shade.suppressed(f.wifi)); }
            finally { shade.exitMirror(replay); }
            mirror.setAlpha(0);
            right.setVisibility(View.INVISIBLE);
            shade.notificationFraction(0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(shade.suppressed(f.wifi));
            capture.eraseColor(android.graphics.Color.TRANSPARENT);
            panel.draw(canvas);
            assertEquals(255, android.graphics.Color.alpha(capture.getPixel(restingX + 4, 10)));
            var tail = shade.enterMirror(mirror);
            try { assertTrue(shade.suppressed(f.wifi)); }
            finally { shade.exitMirror(tail); }
            f.right.setAlpha(.2f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            capture.eraseColor(android.graphics.Color.TRANSPARENT);
            panel.draw(canvas);
            assertEquals(0, android.graphics.Color.alpha(capture.getPixel(restingX + 4, 10)));
            f.right.setAlpha(0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            panel.draw(canvas);
            assertEquals(0, android.graphics.Color.alpha(capture.getPixel(restingX + 4, 10)));
            f.right.setAlpha(1f);
            right.setVisibility(View.VISIBLE);
            mirror.setAlpha(1f);
            // An icon without a panel counterpart remains absent in the open shade.
            wifi.blocked = true;
            shade.nativeChanged(wifi);
            shade.notificationFraction(.4f);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(shade.offset(wifi));
            assertTrue(shade.suppressed(f.wifi));
            shade.notificationFraction(1);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(shade.suppressed(f.wifi));
            var open = shade.enterMirror(mirror);
            try { assertTrue(shade.suppressed(f.wifi)); }
            finally { shade.exitMirror(open); }
            shade.notificationFraction(0);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(shade.suppressed(f.wifi));
            var prior = shade.enterMirror(mirror);
            try {
                assertTrue(shade.suppressed(f.wifi));
                assertFalse(shade.suppressed(f.mobile));
            } finally { shade.exitMirror(prior); }
            f.prefs.put("order_enabled",false);
            shade.refresh();
            assertNull(shade.offset(wifi));
            assertFalse(shade.suppressed(wifi));
            assertTrue(right.getClipChildren());
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void statusBarOnlyIconFadesInTheSystemRowBeforeTheCarrierTakesOver() throws Exception {
        try (var f = new Fixture()) {
            var context = f.activity.get();
            var location = new NativeIcon(context, "location");
            f.icons.addView(location);
            location.layout(70, 10, 100, 22);
            location.setBackgroundColor(android.graphics.Color.WHITE);
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi", "location"), List.of("mobile")).encode()));
            f.adapter.refresh();

            var panel = new FrameLayout(context);
            var right = new NativeGroup(context);
            var wifi = new NativeIcon(context, "wifi");
            var blockedLocation = new NativeIcon(context, "location");
            var carrier = new TextView(context);
            var mirror = new Mirror(context, f.icons);
            var notifications = new Mirror(context, f.notifications);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            panel.addView(notifications);
            right.addView(wifi);
            right.addView(blockedLocation);
            f.root.addView(panel);
            panel.layout(0, 0, 1000, 100);
            carrier.setText("Carrier");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY));
            carrier.layout(320, 40, 580, 80);
            right.layout(600, 40, 980, 80);
            wifi.layout(310, 0, 340, 40);
            blockedLocation.layout(340, 0, 370, 40);
            mirror.layout(500, 0, 920, 40);

            var shade = new ShadeIconOrder(() -> StatusIconConfig.from(f.prefs), f.adapter, view -> 1f, f.failures::add);
            shade.group(right, new NativeIconPolicy(List.of(Set.of("location")), true));
            for (var icon : List.of(wifi, blockedLocation)) shade.icon(icon, icon.slot,
                    NativeIcon.class.getMethod("isIconVisible"), NativeIcon.class.getMethod("isIconBlocked"));
            int[] coordinates = new int[2];
            int[] panelOrigin = new int[2];
            panel.getLocationOnScreen(panelOrigin);
            f.notifications.getLocationOnScreen(coordinates);
            int inset = 30;
            int mirrorLeft = coordinates[0] - panelOrigin[0] - inset;
            int mirrorTop = coordinates[1] - panelOrigin[1];
            notifications.layout(mirrorLeft, mirrorTop, mirrorLeft + 240, mirrorTop + 40);
            notifications.setTransitionAlpha(.4f);
            var notificationMotion = new ShadeIconOrder.NotificationMirror(notifications, inset);
            location.getLocationOnScreen(coordinates);
            int homeX = Math.round(coordinates[0] + f.adapter.shadeDepartureOffset(location, 0)) - panelOrigin[0] + 10;
            int homeY = coordinates[1] - panelOrigin[1] + 4;
            var bitmap = android.graphics.Bitmap.createBitmap(1000, 100, android.graphics.Bitmap.Config.ARGB_8888);
            var canvas = new android.graphics.Canvas(bitmap);
            try {
                for (boolean controls : new boolean[]{false, true}) {
                    shade.register(right, carrier, mirror, notificationMotion,
                            Mirror.class.getMethod("getMView"), controls, () -> false);
                    for (float fraction : new float[]{.16f, .67f, .31f, 1f, .36f, .12f, .06f, 0f}) {
                        float nativeOpacity = fraction == 0 || fraction == 1 ? 0 : .8f - fraction;
                        int rightDrop = Math.round(84 * fraction);
                        int leftDrop = Math.round((controls ? 34 : 24) * fraction);
                        int leftSlide = Math.round(64 * fraction);
                        mirror.setTransitionAlpha(nativeOpacity);
                        mirror.setTranslationY(rightDrop);
                        right.setTranslationY(rightDrop - right.getTop());
                        mirror.setTranslationX(-90 * fraction);
                        notifications.setTranslationX(leftSlide);
                        notifications.setTranslationY(leftDrop);
                        carrier.setTranslationX(80 * fraction);
                        carrier.setTranslationY(20 * fraction);
                        if (controls) shade.controlsFraction(mirror, fraction);
                        else shade.notificationFraction(fraction);
                        panel.getViewTreeObserver().dispatchOnPreDraw();

                        bitmap.eraseColor(android.graphics.Color.TRANSPARENT);
                        panel.draw(canvas);
                        float rowProgress = fraction == 1 ? 1 : rightDrop / 84f;
                        int expected = Math.round(nativeOpacity * (1 - ShadeMotion.exit(rowProgress)) * 255);
                        assertEquals(expected, android.graphics.Color.alpha(bitmap.getPixel(homeX + leftSlide, homeY + rightDrop)), 1);
                        assertEquals(fraction > 0 && fraction < 1 ? ShadeMotion.notifications(rowProgress) : 1,
                                shade.notificationOpacity(notifications), .001);
                        assertEquals(1, shade.notificationOpacity(mirror), .001);
                        if (fraction >= .30f) {
                            assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(homeX + leftSlide, homeY + leftDrop)));
                            assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(homeX, homeY + rightDrop)));
                            assertEquals(0, shade.homeOpacity(location), .001);
                        }
                        assertNull(shade.offset(blockedLocation));
                    }
                }
            } finally {
                bitmap.recycle();
            }
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void outgoingCountClearsBeforeTheIconCrossesItsSlot() {
        float previous = 0;
        for (int i = 0; i <= 100; i++) {
            float p = i / 100f;
            float movement = ShadeMotion.horizontal(p);
            assertTrue(movement >= previous);
            if (movement > 0) {
                assertEquals(0, ShadeMotion.notifications(p), .001);
                assertEquals(1, ShadeMotion.exit(p), .001);
            }
            if (p >= .68f) assertEquals(1, movement, .001);
            previous = movement;
        }
    }

    @Test public void fastPullDistributesTravelAndIgnoresEarlyProgressReset() {
        // Consecutive battery centres from a fast QS pull, sampled at 2/3 resolution.
        float[] rows = {55,65,81,97,133,162,188,213,237,249,257};
        float previous = 0;
        for (float y : rows) {
            float progress = ShadeMotion.travel((y-55)/196f,(y-55)*3/7,84);
            float x = ShadeMotion.horizontal(progress);
            assertTrue(x >= previous && x - previous < .45f);
            assertEquals(x, ShadeMotion.horizontal(ShadeMotion.travel(0,(y-55)*3/7,84)), .0001);
            previous = x;
        }
        assertEquals(1,previous,.001);
        assertEquals(.75f, ShadeMotion.travel(.75f,0,0),.001);
        assertEquals(1, ShadeMotion.travel(1,20,84),.001);
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void sharedLeftIconUsesSystemRowThroughoutBothGestures() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,
                    IconOrder.KEY,new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            var context = f.activity.get();
            var panel = new FrameLayout(context);
            var right = new NativeGroup(context);
            var carrier = new TextView(context);
            var mirror = new Mirror(context, f.icons);
            var notifications = new Mirror(context, f.notifications);
            var moved = new NativeIcon(context,"wifi");
            f.wifi.setBackgroundColor(android.graphics.Color.RED);
            moved.setBackgroundColor(android.graphics.Color.RED);
            f.root.addView(panel);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            panel.addView(notifications);
            right.addView(moved);
            panel.layout(0,0,1000,300);
            right.layout(600,0,980,40);
            moved.layout(350,0,380,40);
            mirror.layout(500,0,920,40);
            notifications.layout(90,0,330,40);
            carrier.setText("Two carrier names");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));
            carrier.layout(230,0,550,40);
            var shade = new ShadeIconOrder(()->StatusIconConfig.from(f.prefs), f.adapter, v -> 1f, f.failures::add);
            shade.group(right,new NativeIconPolicy(List.of(),true));
            shade.icon(moved,moved.slot,NativeIcon.class.getMethod("isIconVisible"),NativeIcon.class.getMethod("isIconBlocked"));
            var image = android.graphics.Bitmap.createBitmap(1000,300,android.graphics.Bitmap.Config.ARGB_8888);
            var canvas = new android.graphics.Canvas(image);
            try {
                for (boolean controls : new boolean[]{false,true}) {
                    shade.register(right,carrier,mirror,new ShadeIconOrder.NotificationMirror(notifications,0),
                            Mirror.class.getMethod("getMView"),controls,()->false);
                    var coordinates = new java.util.HashMap<Float,Integer>();
                    for (float p : new float[]{.12f,.25f,.32f,.42f,.5f,.6f,.8f,.6f,.5f,.42f,.32f,.25f,.12f}) {
                        int drop = Math.round(235*p);
                        mirror.setTranslationY(drop);
                        right.setTranslationY(drop);
                        notifications.setTranslationY(controls ? drop : drop*.6f);
                        notifications.setTranslationX(30*p);
                        notifications.setTransitionAlpha(p < .5f ? 1 : 0);
                        mirror.setTransitionAlpha(1-p);
                        right.setTransitionAlpha(p);
                        carrier.setTranslationY(controls ? drop : drop+35);
                        carrier.setTransitionAlpha(p >= .5f ? 1 : 0);
                        if (controls) shade.controlsFraction(mirror,p); else shade.notificationFraction(p);
                        panel.getViewTreeObserver().dispatchOnPreDraw();
                        int x = Math.round(right.getX()+moved.getX()+shade.offset(moved))+12;
                        Integer earlier = coordinates.put(p,x);
                        if (earlier != null) assertEquals(earlier.intValue(), x);
                        image.eraseColor(android.graphics.Color.TRANSPARENT);
                        panel.draw(canvas);
                        assertEquals(android.graphics.Color.RED,image.getPixel(x,drop+2));
                        assertEquals(android.graphics.Color.RED,image.getPixel(x,drop+37));
                        assertEquals(0,android.graphics.Color.alpha(image.getPixel(x,drop+42)));
                        if (p >= .5f) assertTrue(x > carrier.getX()+carrier.getLayout().getLineRight(0));
                    }
                    // The native mirror is partway through a return animation
                    // even though the progress listener has reported zero.
                    mirror.setTransitionAlpha(1);
                    right.setTransitionAlpha(0);
                    carrier.setTransitionAlpha(.18f);
                    notifications.setTransitionAlpha(1);
                    notifications.setTranslationX(0);
                    mirror.setTranslationY(32);
                    if (controls) shade.controlsFraction(mirror,0); else shade.notificationFraction(0);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    float returning = right.getX()+moved.getX()+shade.offset(moved);
                    assertTrue(returning > 140 && returning < carrier.getX());
                    assertEquals(0,shade.notificationOpacity(notifications),.001);
                    var visibility = new IconVisibility(()->StatusIconConfig.from(f.prefs));
                    visibility.shadeOrdering(shade);
                    visibility.seamless(true);
                    visibility.panelCarrier(carrier);
                    assertTrue(visibility.tracks(panel));
                    assertFalse(visibility.reveal(carrier));
                    assertEquals(0,visibility.transform(panel,carrier).alpha(),.001);
                    mirror.setTranslationY(0);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    assertEquals(1,shade.notificationOpacity(notifications),.001);
                    assertEquals(1,visibility.transform(panel,carrier).alpha(),.001);
                }
            } finally { image.recycle(); }
            assertTrue(f.failures.toString(),f.failures.isEmpty());
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void visibleScrolledControlRowKeepsItsHorizontalPathAndReturnsWithTheRightRow() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,
                    IconOrder.KEY,new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            var context = f.activity.get();
            var viewport = new FrameLayout(context);
            var panel = new FrameLayout(context);
            var right = new NativeGroup(context);
            var carrier = new TextView(context);
            var mirror = new Mirror(context, f.icons);
            var moved = new NativeIcon(context,"wifi");
            f.wifi.setBackgroundColor(android.graphics.Color.RED);
            moved.setBackgroundColor(android.graphics.Color.RED);
            f.root.addView(viewport);
            viewport.addView(panel);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            right.addView(moved);
            f.root.setBottom(400);
            viewport.layout(0,0,1000,400);
            panel.layout(0,0,1000,600);
            right.layout(600,100,980,140);
            moved.layout(350,0,380,40);
            mirror.layout(500,0,920,40);
            carrier.setText("Carrier");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY));
            carrier.layout(230,100,550,140);
            var shade = new ShadeIconOrder(()->StatusIconConfig.from(f.prefs), f.adapter, v -> 1f, f.failures::add);
            shade.group(right,new NativeIconPolicy(List.of(),true));
            shade.icon(moved,moved.slot,NativeIcon.class.getMethod("isIconVisible"),NativeIcon.class.getMethod("isIconBlocked"));
            shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),true,()->false);
            var image = android.graphics.Bitmap.createBitmap(1000,200,android.graphics.Bitmap.Config.ARGB_8888);
            var canvas = new android.graphics.Canvas(image);
            var reference = new HashMap<Integer,Integer>();
            // Include coincidence with HOME, partial clipping above it, and a return to no scroll.
            for (int scroll : new int[]{0, 30, 80, 100, 110, 0}) {
                viewport.scrollTo(0,scroll);
                for (int drop : new int[]{100,95,75,60,45,30,15,45,75,100,60,30}) {
                    float p = drop / 100f;
                    right.setTranslationY(drop-100);
                    carrier.setTranslationY(drop-100);
                    mirror.setTranslationY(drop);
                    right.setTransitionAlpha(p);
                    mirror.setTransitionAlpha(1-p);
                    shade.controlsFraction(mirror,p);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    int x = Math.round(right.getX()+moved.getX()+shade.offset(moved))+12;
                    String label = "scroll=" + scroll + " drop=" + drop;
                    Integer expected = reference.putIfAbsent(drop,x);
                    if (expected != null) assertEquals(label, expected.intValue(), x, 1);
                    image.eraseColor(android.graphics.Color.TRANSPARENT);
                    canvas.save();
                    canvas.translate(0,-scroll);
                    panel.draw(canvas);
                    canvas.restore();
                    int top = Math.round(drop - scroll*p);
                    assertEquals(label, android.graphics.Color.RED, image.getPixel(x,Math.max(0,top+2)));
                    assertEquals(label, android.graphics.Color.RED, image.getPixel(x,top+37));
                    assertEquals(label, 0, android.graphics.Color.alpha(image.getPixel(x,top+42)));
                }
            }
            image.recycle();
            assertTrue(f.failures.toString(),f.failures.isEmpty());
        }
    }

    @Test public void bothPanelsClearMovingCarrierAndTrackLateSpeedTranslationWithoutLayout() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("network_speed", "mobile")).encode()));
            f.adapter.refresh();
            var context = f.activity.get();
            var panel = new FrameLayout(context);
            var right = new NativeGroup(context);
            var carrier = new TextView(context);
            var mirror = new Mirror(context, f.icons);
            var speed = new NativeIcon(context, "network_speed");
            var bars = new NativeIcon(context, "mobile");
            var moved = new NativeIcon(context, "wifi");
            f.root.addView(panel);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            right.addView(speed);
            right.addView(bars);
            right.addView(moved);
            panel.layout(0,0,1000,80);
            right.layout(600,0,980,40);
            speed.layout(210,0,270,40);
            bars.layout(270,0,350,40);
            moved.layout(350,0,380,40);
            mirror.layout(500,0,920,40);
            carrier.setText("Two carrier names");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(330,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));
            carrier.layout(232,0,562,40);
            var shade = new ShadeIconOrder(()->StatusIconConfig.from(f.prefs), f.adapter, v -> 1f, f.failures::add);
            shade.group(right,new NativeIconPolicy(List.of(),true));
            for (var icon : List.of(moved,speed,bars)) shade.icon(icon,icon.slot,
                    NativeIcon.class.getMethod("isIconVisible"), NativeIcon.class.getMethod("isIconBlocked"));
            for (boolean controls : new boolean[]{false,true}) {
                shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),controls,()->false);
                for (float p : new float[]{.18f,.35f,.64f,1,.64f,.35f,.18f,1}) {
                    carrier.setTranslationX(50*p);
                    if (controls) shade.controlsFraction(mirror,p); else shade.notificationFraction(p);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    float edge = carrier.getX()+carrier.getLayout().getLineRight(0);
                    float gap = 4*context.getResources().getDisplayMetrics().density;
                    float actual = right.getX()+moved.getX()+shade.offset(moved);
                    if (p == 1) {
                        assertEquals(edge+gap,actual,.1);
                        assertEquals(1,shade.carrierTransform(carrier).alpha(),.001);
                    } else {
                        if (actual < edge) assertEquals(0,shade.carrierTransform(carrier).alpha(),.001);
                        if (shade.carrierTransform(carrier).alpha() > 0) assertTrue(actual >= edge);
                        if (p < .4f) assertTrue(actual < edge);
                    }
                }
                for (int width : new int[]{71, 57, 80}) {
                    bars.layout(350-width,0,350,40);
                    shade.nativeChanged(bars);
                    for (float shift : new float[]{0,8,3,0}) {
                        speed.setTranslationX(shift);
                        panel.getViewTreeObserver().dispatchOnPreDraw();
                        assertEquals(bars.getX()+shade.offset(bars),
                                speed.getX()+speed.getWidth()+shade.offset(speed), .1);
                    }
                }
            }
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }

    @Test public void narrowHeaderUsesAvailableGapAndFallsBackWhenTheIconsCannotFit(){
        var order=new IconOrder(List.of("volume","wifi"),List.of("mobile","battery"));
        var cells=List.of(new IconOrderPlan.Cell(0,"volume",30,false),
                new IconOrderPlan.Cell(1,"wifi",45,false),new IconOrderPlan.Cell(2,"mobile",40,false),
                new IconOrderPlan.Cell(3,"battery",45,false));
        var positions=ShadeIconOrder.positions(order,cells,200,364,8);
        assertEquals(4,positions.size());
        assertEquals(200,positions.get(0).left(),0);
        assertEquals(230,positions.get(1).left(),0);
        assertEquals(279,positions.get(2).left(),0);
        assertEquals(319,positions.get(3).left(),0);
        assertTrue(ShadeIconOrder.positions(order,cells,200,359,8).isEmpty());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void panelSwitchUsesTheCarrierBeforeTheIncomingIconRowIsReady() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();

            var context = f.activity.get();
            var panel = new FrameLayout(context);
            var right = new NativeGroup(context);
            var wifi = new NativeIcon(context, "wifi");
            var mobile = new NativeIcon(context, "mobile");
            var carrier = new TextView(context);
            var mirror = new Mirror(context, f.icons);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            right.addView(wifi);
            right.addView(mobile);
            f.root.addView(panel);
            panel.layout(0, 0, 1000, 100);
            carrier.setText("Carrier");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY));
            carrier.layout(20, 20, 280, 60);
            carrier.setPivotX(0);
            carrier.setScaleX(.8f);
            carrier.setTranslationX(14);
            carrier.setTranslationY(10);
            right.layout(125, 0, 130, 40);
            right.setTranslationX(500);
            wifi.layout(0, 0, 30, 40);
            mobile.layout(35, 0, 75, 40);
            mirror.layout(500, 0, 920, 40);
            wifi.setBackgroundColor(android.graphics.Color.WHITE);

            var shade = new ShadeIconOrder(() -> StatusIconConfig.from(f.prefs), f.adapter, view -> 1f, f.failures::add);
            shade.group(right, new NativeIconPolicy(List.of(), true));
            for (var icon : List.of(wifi, mobile)) shade.icon(icon, icon.slot,
                    NativeIcon.class.getMethod("isIconVisible"), NativeIcon.class.getMethod("isIconBlocked"));
            shade.register(right, carrier, mirror, null, Mirror.class.getMethod("getMView"), true, () -> false);
            shade.controlsFraction(mirror, 0);
            var switching = new java.util.concurrent.atomic.AtomicBoolean(true);
            shade.nativeSwitch(switching::get);
            assertTrue(shade.suppressed(wifi));
            assertFalse(shade.suppressed(mobile));

            panel.getViewTreeObserver().dispatchOnPreDraw();
            int[] location = new int[2];
            carrier.getLocationOnScreen(location);
            float gap = 4 * carrier.getResources().getDisplayMetrics().density;
            float end = location[0] + .8f * (carrier.getLayout().getLineRight(0) + gap);
            wifi.getLocationOnScreen(location);
            assertEquals(end, location[0] + shade.offset(wifi), .01f);
            assertPanelPixel(panel, Math.round(end) + 4, 50, true);

            carrier.setVisibility(View.INVISIBLE);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(shade.offset(wifi));
            assertTrue(shade.suppressed(wifi));
            assertPanelPixel(panel, Math.round(end) + 4, 50, false);
            switching.set(false);
            panel.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(shade.suppressed(wifi));
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test @Config(qualifiers="land-mdpi")
    public void sidewaysSpeedNeverLeavesTheNativeRowWhenAMirrorRetiresEarly() throws Exception {
        try (var f = new Fixture()) {
            String slot = "network_speed";
            var ctx = f.activity.get();
            var outgoing = new NativeIcon(ctx,slot);
            f.icons.addView(outgoing);
            outgoing.layout(0,0,60,40);
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,
                    new IconOrder(List.of(),List.of("mobile","wifi",slot)).encode()));
            f.adapter.refresh();
            var panel = new FrameLayout(ctx);
            var group = new NativeGroup(ctx);
            var incoming = new NativeIcon(ctx,slot);
            var label = new TextView(ctx);
            var mirror = new Mirror(ctx,f.icons);
            f.root.addView(panel);
            panel.addView(label);panel.addView(group);panel.addView(mirror);
            group.addView(incoming);
            panel.layout(0,0,1000,80);
            label.layout(0,0,240,40);
            group.layout(500,0,800,40);
            incoming.layout(240,0,300,40);
            mirror.layout(500,0,800,40);
            var shade = new ShadeIconOrder(()->StatusIconConfig.from(f.prefs),f.adapter,v->1f,f.failures::add);
            shade.group(group,new NativeIconPolicy(List.of(),true));
            shade.icon(incoming,slot,NativeIcon.class.getMethod("isIconVisible"),NativeIcon.class.getMethod("isIconBlocked"));
            group.setAlpha(0);
            for (boolean controls : new boolean[]{false,true}) {
                shade.register(group,label,mirror,null,Mirror.class.getMethod("getMView"),controls,()->false);
                for (float p : new float[]{.15f,.8f,.16f,.04f,.01f,0}) {
                    mirror.setAlpha(p < .03f ? 0 : 1-p);
                    if (controls) shade.controlsFraction(mirror,p); else shade.notificationFraction(p);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    assertFalse(shade.suppressed(incoming));
                    assertFalse(shade.suppressed(outgoing));
                    assertEquals(1,shade.homeOpacity(outgoing),0);
                    var scope=shade.enterMirror(mirror);
                    try {
                        assertFalse(shade.suppressed(outgoing));
                        assertNull(shade.offset(outgoing));
                    } finally { shade.exitMirror(scope); }
                    if (p > .05f) assertNotNull(shade.offset(incoming));
                }
                incoming.blocked=true;
                shade.nativeChanged(incoming);
                if (controls) shade.controlsFraction(mirror,.6f); else shade.notificationFraction(.6f);
                panel.getViewTreeObserver().dispatchOnPreDraw();
                assertNull(shade.offset(incoming));
                incoming.blocked=false;
            }
            assertTrue(f.failures.toString(),f.failures.isEmpty());
        }
    }

    @Test public void wideMotionTracksBothMirroredDirectionsAndFallsBackForStationaryHeaders() {
        for (float span : new float[]{-314, -131, 131, 314}) {
            for (int i = 0; i <= 100; i++) {
                float p = i / 100f;
                assertEquals(p, ShadeMotion.wideTravel(0, span*p, span*(p-1)), .0001);
                assertEquals(0, ShadeMotion.wideHorizontal(p) * ShadeMotion.wideNotifications(p), .0001);
            }
        }
        assertEquals(.3f, ShadeMotion.wideTravel(.3f, 0, 0), 0);
        assertEquals(.3f, ShadeMotion.wideTravel(.3f, 20, 10), 0);
        assertEquals(.3f, ShadeMotion.wideTravel(.3f, Float.NaN, 10), 0);
        assertEquals(0, ShadeMotion.wideHorizontal(0), 0);
        assertEquals(1, ShadeMotion.wideHorizontal(1), 0);
        assertEquals(1, ShadeMotion.wideNotifications(0), 0);
    }

    @Test @Config(qualifiers="land-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void closingWideHeadersIgnoreTitleAlphaAndEarlyZeroWhileTheWrapperStillSlides() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, IconOrder.KEY,
                    new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();
            var ctx = f.activity.get();
            var panel = new FrameLayout(ctx);
            var right = new NativeGroup(ctx);
            var moved = new NativeIcon(ctx, "wifi");
            var carrier = new TextView(ctx);
            var wrapper = new FrameLayout(ctx);
            var mirror = new Mirror(ctx, f.icons);
            var apps = new Mirror(ctx, f.notifications);
            f.root.addView(panel);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(wrapper);
            wrapper.addView(mirror);
            panel.addView(apps);
            right.addView(moved);
            panel.layout(0,0,1000,100);
            right.layout(600,0,900,40);
            moved.layout(270,0,300,40);
            wrapper.layout(500,0,920,40);
            mirror.layout(0,0,420,40);
            apps.layout(90,0,330,40);
            carrier.setText("Two carrier names");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));
            carrier.layout(200,0,500,40);
            var shade = new ShadeIconOrder(()->StatusIconConfig.from(f.prefs), f.adapter, v->1f, f.failures::add);
            var visibility = new IconVisibility(()->StatusIconConfig.from(f.prefs));
            visibility.shadeOrdering(shade);
            visibility.seamless(true);
            visibility.panelCarrier(carrier);
            shade.group(right, new NativeIconPolicy(List.of(), true));
            shade.icon(moved, moved.slot, NativeIcon.class.getMethod("isIconVisible"),
                    NativeIcon.class.getMethod("isIconBlocked"));
            for (boolean controls : new boolean[]{false,true}) {
                shade.register(right,carrier,mirror,new ShadeIconOrder.NotificationMirror(apps,0),
                        Mirror.class.getMethod("getMView"),controls,()->false);
                float span = controls ? 131 : 314;
                float[] closing = new float[101];
                for (int frame = 100; frame >= -100; frame--) {
                    int step = Math.abs(frame);
                    float p = step / 100f;
                    wrapper.setTranslationX(-span * p);
                    right.setTranslationX(span * (1-p));
                    wrapper.setTranslationY(step%2 == 0 ? -4 : 0);
                    carrier.setTranslationX(40*p);
                    apps.setTranslationX(40*p);
                    carrier.setTransitionAlpha(frame > 10 ? 1 : 0);
                    mirror.setAlpha(1-p);
                    right.setAlpha(p);
                    float reported = frame > 0 && step < 18 ? 0 : p;
                    if (controls) shade.controlsFraction(mirror,reported); else shade.notificationFraction(reported);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    var title = visibility.transform(panel,carrier);
                    assertEquals(1,title.alpha(),0);
                    if (step == 0) {
                        assertEquals(0,title.dx(),0);
                        assertEquals(1,shade.notificationOpacity(apps),0);
                        continue;
                    }
                    assertNotNull("controls=" + controls + " frame=" + frame + " errors=" + f.failures, shade.offset(moved));
                    float x = right.getX()+moved.getX()+shade.offset(moved);
                    assertTrue(x >= carrier.getX()+title.dx()+carrier.getLayout().getLineRight(0));
                    if (frame > 0) {
                        closing[step] = x;
                        if (step < 100) {
                            float delta = closing[step+1] - x;
                            assertTrue("Unexpected step " + step + " dx=" + delta, delta >= -.1f && delta < 24);
                        }
                    } else assertEquals(closing[step], x, .1f);
                    if (step == 3) assertTrue(shade.notificationOpacity(apps) > 0 && shade.notificationOpacity(apps) < 1);
                    if (step == 18) assertTrue(title.dx() < 0);
                }
            }
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }

    @Test @Config(qualifiers="land-mdpi")
    public void sidewaysHeadersUseOneRightTrajectoryAndNeverDimTheCarrier() throws Exception {
        try (var f=new Fixture()) {
            f.prefs.putAll(Map.of("enabled",true,"order_enabled",true,IconOrder.KEY,
                    new IconOrder(List.of("wifi"),List.of("mobile")).encode()));
            f.adapter.refresh();
            var ctx=f.activity.get();
            var panel=new FrameLayout(ctx);
            var right=new FrameLayout(ctx);
            var group=new NativeGroup(ctx);
            var mobile=new NativeIcon(ctx,"mobile");
            var wifi=new NativeIcon(ctx,"wifi");
            var carrier=new TextView(ctx);
            var mirror=new Mirror(ctx,f.icons);
            f.root.addView(panel);panel.addView(carrier);panel.addView(right);panel.addView(mirror);
            right.addView(group);group.addView(wifi);group.addView(mobile);
            panel.layout(0,0,1000,100);right.layout(540,0,780,40);group.layout(0,0,240,40);
            wifi.layout(0,0,30,40);mobile.layout(200,0,240,40);mirror.layout(530,0,900,40);
            carrier.setText("Carrier");
            carrier.measure(View.MeasureSpec.makeMeasureSpec(230,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));
            carrier.layout(270,0,500,40);
            var shade=new ShadeIconOrder(()->StatusIconConfig.from(f.prefs),f.adapter,v->1f,f.failures::add);
            shade.group(group,new NativeIconPolicy(List.of(),true));
            for (var icon:List.of(wifi,mobile)) shade.icon(icon,icon.slot,
                    NativeIcon.class.getMethod("isIconVisible"),NativeIcon.class.getMethod("isIconBlocked"));
            int[] xy=new int[2];
            mobile.getLocationOnScreen(xy);
            float end=xy[0];
            for (boolean controls:new boolean[]{false,true}) {
                shade.register(right,carrier,mirror,null,Mirror.class.getMethod("getMView"),controls,()->false);
                float previous = 0, previousP = 0;
                for (float p:new float[]{.12f,.35f,.5f,.7f,1,.5f,.12f}) {
                    // The battery is a sibling of the ordered group. The notification
                    // spring can arrive before the raw gesture fraction reaches 1.
                    float travel = controls ? p : 1 - (1-p)*(1-p);
                    right.setTranslationX(120*(1-travel));mirror.setTranslationX(-120*travel);
                    right.setTranslationY(p>.4f ? 1 : -6);
                    mirror.setTranslationY(right.getTranslationY());
                    carrier.setTranslationX(30*p);carrier.setTransitionAlpha(p);
                    mirror.setAlpha(1-p);right.setAlpha(p);
                    if (controls) shade.controlsFraction(mirror,p); else shade.notificationFraction(p);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    mobile.getLocationOnScreen(xy);
                    float target = end + right.getTranslationX();
                    assertEquals(target,xy[0]+shade.offset(mobile),.1);
                    assertEquals(right.getX()+right.getWidth(),
                            xy[0]+shade.offset(mobile)+mobile.getWidth(),.1);
                    var title = shade.carrierTransform(carrier);
                    assertEquals(1,title.alpha(),0);
                    assertEquals(p,carrier.getTransitionAlpha(),0);
                    float left = right.getX()+wifi.getX()+shade.offset(wifi);
                    assertTrue(left >= carrier.getX()+title.dx()+carrier.getLayout().getLineRight(0));
                    if (controls) assertTrue("Icon reversed between "+previousP+" and "+p,
                            p>previousP ? left >= previous-.1f : left <= previous+.1f);
                    previous = left;
                    previousP = p;
                    assertFalse(shade.suppressed(mobile));
                    assertFalse(shade.suppressed(f.mobile));
                }
            }
            assertTrue(f.failures.toString(), f.failures.isEmpty());
        }
    }

    @Test public void longCarrierPacksLeftGroupBeforeRightGroupWithoutChangingOrder() {
        var order=new IconOrder(List.of("volume","bluetooth"),List.of("wifi","mobile"));
        var cells=List.of(new IconOrderPlan.Cell(0,"mobile",39,false),new IconOrderPlan.Cell(1,"wifi",30,false),
                new IconOrderPlan.Cell(2,"volume",23,false),new IconOrderPlan.Cell(3,"bluetooth",21,false));
        var fit=ShadeIconOrder.landscapePositions(order,cells,140,300,4,150);
        assertEquals(187,fit.get(2).left(),0);assertEquals(210,fit.get(3).left(),0);
        assertEquals(231,fit.get(1).left(),0);assertEquals(261,fit.get(0).left(),0);
        var tight=ShadeIconOrder.landscapePositions(order,cells,203,300,4,150);
        assertFalse(tight.containsKey(2));assertEquals(210,tight.get(3).left(),0);
        assertEquals(231,tight.get(1).left(),0);
    }

    @Test public void controlCenterRightIconsShareOnePathAndKeepTheirPanelAnchorWhenSwitching() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("wifi"), List.of("mobile")).encode()));
            f.adapter.refresh();

            FrameLayout panel = new FrameLayout(f.activity.get());
            FrameLayout right = new FrameLayout(f.activity.get());
            NativeGroup icons = new NativeGroup(f.activity.get());
            NativeIcon mobile = new NativeIcon(f.activity.get(), "mobile");
            TextView carrier = new TextView(f.activity.get());
            Mirror mirror = new Mirror(f.activity.get(), f.icons);
            panel.addView(carrier);
            panel.addView(right);
            panel.addView(mirror);
            right.addView(icons);
            icons.addView(mobile);
            f.root.addView(panel);
            panel.layout(0, 0, 1000, 80);
            carrier.layout(20, 0, 280, 40);
            right.layout(550, 0, 880, 40);
            icons.layout(0, 0, 330, 40);
            mobile.layout(290, 0, 330, 40);
            mirror.layout(480, 0, 900, 40);

            var shade = new ShadeIconOrder(() -> StatusIconConfig.from(f.prefs), f.adapter, view -> 1f, f.failures::add);
            shade.group(icons, new NativeIconPolicy(List.of(), true));
            shade.icon(mobile, mobile.slot,
                    NativeIcon.class.getMethod("isIconVisible"), NativeIcon.class.getMethod("isIconBlocked"));
            shade.register(right, carrier, mirror, null, Mirror.class.getMethod("getMView"), true, () -> false);
            var switching = new java.util.concurrent.atomic.AtomicBoolean();
            shade.nativeSwitch(switching::get);
            int[] xy = new int[2];
            f.mobile.getLocationOnScreen(xy);
            float homeX = xy[0] + f.adapter.offset(f.mobile, 0);
            mobile.getLocationOnScreen(xy);
            float panelX = xy[0];
            for (boolean betweenPanels : new boolean[]{false, true}) {
                switching.set(betweenPanels);
                for (float fraction : new float[]{.25f, .5f, 1, .5f, .25f}) {
                    // OEM moves the two copies toward each other as the panel opens.
                    right.setTranslationX(96 * (1 - fraction));
                    mirror.setTranslationX(-96 * fraction);
                    shade.controlsFraction(mirror, fraction);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    float expected = betweenPanels ? panelX : ShadeIconOrder.interpolate(homeX, panelX, fraction);
                    mobile.getLocationOnScreen(xy);
                    assertEquals(expected, xy[0] + shade.offset(mobile), .01f);
                    var scope = shade.enterMirror(mirror);
                    try {
                        mirror.getLocationOnScreen(xy);
                        float mirrorX = xy[0] + mirror.getWidth() - f.icons.getWidth() + f.mobile.getX();
                        assertEquals(expected, mirrorX + shade.offset(f.mobile), .01f);
                    } finally { shade.exitMirror(scope); }
                }
            }
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void lockscreenRightIconsStayOnTheNativeRowWhenTheHomeMirrorIsStillBound() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true, "shade_only.mobile", true,
                    IconOrder.KEY, new IconOrder(List.of(), List.of("wifi", "mobile")).encode()));
            f.adapter.refresh();
            var panel = new FrameLayout(f.activity.get());
            var carrier = new TextView(f.activity.get());
            var icons = new NativeGroup(f.activity.get());
            var wifi = new NativeIcon(f.activity.get(), "wifi");
            var mobile = new NativeIcon(f.activity.get(), "mobile");
            var mirror = new Mirror(f.activity.get(), f.icons);
            f.root.addView(panel);
            panel.addView(carrier);
            panel.addView(icons);
            panel.addView(mirror);
            icons.addView(mobile);
            icons.addView(wifi);
            panel.layout(0, 0, 1000, 80);
            carrier.layout(20, 0, 280, 40);
            icons.layout(550, 0, 880, 40);
            wifi.layout(300, 0, 330, 40);
            mobile.layout(260, 0, 300, 40);
            mirror.layout(480, 0, 900, 40);
            mirror.setAlpha(0);
            var shade = new ShadeIconOrder(() -> StatusIconConfig.from(f.prefs), f.adapter, view -> 1f, f.failures::add);
            shade.group(icons, new NativeIconPolicy(List.of(), true));
            for (var icon : List.of(wifi, mobile))
                shade.icon(icon, icon.slot, NativeIcon.class.getMethod("isIconVisible"),
                        NativeIcon.class.getMethod("isIconBlocked"));
            shade.register(icons, carrier, mirror, null, Mirror.class.getMethod("getMView"), true, () -> true);
            for (boolean follow : new boolean[]{true, false}) {
                f.prefs.put("keyguard_follow", follow);
                for (float fraction : new float[]{.19f, .21f, .49f, .51f, 1, .51f, .49f, .21f, .19f}) {
                    icons.setTranslationX(45 * (1 - fraction));
                    // HOME is hidden on the lock screen and its old geometry can change independently.
                    f.icons.setTranslationX(fraction < .5f ? 0 : -57);
                    shade.controlsFraction(mirror, fraction);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    assertEquals(290, mobile.getX() + shade.offset(mobile), .01f);
                    assertEquals(260 + (follow ? 40 * (1 - fraction) : 0),
                            wifi.getX() + shade.offset(wifi), .01f);
                }
            }
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void aHomeOnlyRightIconDoesNotSplitWifiIntoTwoCopiesDuringEitherShadeHandoff() throws Exception {
        try (var f = new Fixture()) {
            f.prefs.putAll(Map.of("enabled", true, "order_enabled", true,
                    IconOrder.KEY, new IconOrder(List.of("location", "mute"),
                            List.of("mobile", "wifi", "voice_effect")).encode()));
            NativeIcon voice = new NativeIcon(f.activity.get(), "voice_effect");
            f.icons.addView(voice);
            voice.layout(0, 0, 35, 40);
            f.mobile.available = false;
            f.adapter.refresh();

            for (boolean controls : new boolean[]{false, true}) {
                FrameLayout panel = new FrameLayout(f.activity.get());
                FrameLayout right = new FrameLayout(f.activity.get());
                NativeGroup group = new NativeGroup(f.activity.get());
                NativeIcon wifi = new NativeIcon(f.activity.get(), "wifi");
                NativeIcon mobile = new NativeIcon(f.activity.get(), "mobile");
                NativeIcon blockedVoice = new NativeIcon(f.activity.get(), "voice_effect");
                TextView label = new TextView(f.activity.get());
                Mirror mirror = new Mirror(f.activity.get(), f.icons);
                panel.addView(label);
                panel.addView(right);
                panel.addView(mirror);
                right.addView(group);
                group.addView(mobile);
                group.addView(wifi);
                group.addView(blockedVoice);
                f.root.addView(panel);
                panel.layout(0, 0, 1000, 80);
                label.layout(20, 0, 280, 40);
                right.layout(500, 0, 900, 40);
                group.layout(0, 0, 400, 40);
                mobile.layout(240, 0, 280, 40);
                wifi.layout(280, 0, 310, 40);
                blockedVoice.layout(310, 0, 345, 40);
                mirror.layout(500, 0, 900, 40);

                var shade = new ShadeIconOrder(() -> StatusIconConfig.from(f.prefs), f.adapter, unused -> 1f,
                        f.failures::add);
                shade.group(group, new NativeIconPolicy(List.of(List.of(voice.slot)), true));
                for (NativeIcon icon : List.of(wifi, mobile, blockedVoice))
                    shade.icon(icon, icon.slot, NativeIcon.class.getMethod("isIconVisible"),
                            NativeIcon.class.getMethod("isIconBlocked"));
                shade.register(right, label, mirror, null, Mirror.class.getMethod("getMView"), controls, () -> false);
                assertEquals(1f, f.adapter.alpha(voice), .01f);
                int[] xy = new int[2];
                f.wifi.getLocationOnScreen(xy);
                float fromX = xy[0] + f.adapter.offset(f.wifi, 0);
                wifi.getLocationOnScreen(xy);
                float nativeX = xy[0];
                right.getLocationOnScreen(xy);
                float expectedPanelX = xy[0] + right.getWidth() - wifi.getWidth();

                for (float fraction : new float[]{.15f, .3f, .8f, 1f, .6f}) {
                    mirror.setAlpha(fraction == 1f ? 0f : 1f - fraction);
                    right.setAlpha(fraction < .2f ? 0f : fraction);
                    if (controls) shade.controlsFraction(mirror, fraction);
                    else shade.notificationFraction(fraction);
                    panel.getViewTreeObserver().dispatchOnPreDraw();
                    boolean overlap = fraction < 1f;
                    assertEquals(overlap, shade.suppressed(wifi));
                    assertFalse(shade.suppressed(mobile));
                    assertEquals(ShadeIconOrder.interpolate(fromX, expectedPanelX, fraction),
                            nativeX + shade.offset(wifi), .01f);
                    assertNull(shade.offset(blockedVoice));
                    var scope = shade.enterMirror(mirror);
                    try {
                        assertEquals(overlap, shade.suppressed(f.wifi));
                        assertFalse(shade.suppressed(voice));
                    } finally { shade.exitMirror(scope); }
                }
                assertTrue(shade.suppressed(f.wifi));
                if (controls) shade.controlsFraction(mirror, 0f);
                else shade.notificationFraction(0f);
                assertFalse(shade.suppressed(f.wifi));
                f.root.removeView(panel);
            }
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void subpixelRoundingAtTheIconGroupEdgeKeepsDrawingInTheNativeRow() {
        assertFalse(ShadeIconOrder.outsideIconGroup(943.6f, 56f, 764.8f, 234f));
        assertFalse(ShadeIconOrder.outsideIconGroup(764.35f, 56f, 764.8f, 234f));
        assertTrue(ShadeIconOrder.outsideIconGroup(946f, 56f, 764.8f, 234f));
        assertTrue(ShadeIconOrder.outsideIconGroup(762f, 56f, 764.8f, 234f));
    }

    private static void assertPanelPixel(View view, int x, int y, boolean visible) {
        var bitmap = android.graphics.Bitmap.createBitmap(1000, 100, android.graphics.Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        assertEquals(visible ? 255 : 0, android.graphics.Color.alpha(bitmap.getPixel(x, y)));
        bitmap.recycle();
    }

    public static final class Mirror extends View {
        private final View source;
        Mirror(android.content.Context context,View source){super(context);this.source=source;}
        public View getMView(){return source;}
    }

    private static final class Fixture implements AutoCloseable {
        final org.robolectric.android.controller.ActivityController<Activity> activity=Robolectric.buildActivity(Activity.class).setup().visible();
        final InvalidatingFrame root=new InvalidatingFrame(activity.get());
        final FrameLayout contents=new FrameLayout(activity.get()),left=new FrameLayout(activity.get()),right=new FrameLayout(activity.get());
        final StartSideExceptHeadsUpLayout leftRow=new StartSideExceptHeadsUpLayout(activity.get());
        final EndSideContentLayout rightRow=new EndSideContentLayout(activity.get());
        final NotificationIconContainer notifications=new NotificationIconContainer(activity.get());
        final TextView clock=new TextView(activity.get()),battery=new TextView(activity.get());
        final NativeGroup icons=new NativeGroup(activity.get());
        final NativeIcon wifi=new NativeIcon(activity.get(),"wifi"),mobile=new NativeIcon(activity.get(),"mobile");
        final Map<String,Object> prefs=new HashMap<>();final List<Throwable> failures=new ArrayList<>();final HomeIconOrder adapter;
        Fixture()throws Exception{
            left.setTag("status_bar_start_side_container");right.setTag("status_bar_end_side_container");clock.setTag("clock");battery.setTag("battery");
            contents.setTag("status_bar_contents");root.addView(contents);contents.addView(left);contents.addView(right);left.addView(leftRow);leftRow.addView(clock);right.addView(rightRow);rightRow.addView(icons);rightRow.addView(battery);
            notifications.setTag("notification_icon_area");leftRow.addView(notifications);
            icons.addView(wifi);icons.addView(mobile);activity.get().setContentView(root);
            root.layout(0,0,1000,80);contents.layout(0,0,1000,80);left.layout(20,0,450,80);right.layout(550,0,980,80);
            leftRow.layout(0,0,430,80);rightRow.layout(50,0,430,80);clock.layout(0,0,70,40);icons.layout(0,0,300,80);battery.layout(300,0,350,40);
            notifications.layout(70,0,120,40);
            wifi.layout(0,0,30,40);mobile.layout(0,0,40,40);
            adapter=new HomeIconOrder(()->StatusIconConfig.from(prefs),NativeGroup.class.getMethod("updateStates"),failures::add,(view,name)->view.findViewWithTag(name));
            icons.order=adapter;
            adapter.root(root);adapter.group(icons,new NativeIconPolicy(List.of(),true));
        }
        public void close(){prefs.clear();adapter.refresh();activity.pause().stop().destroy();}
    }
    private static final class InvalidatingFrame extends FrameLayout {
        int invalidations;
        InvalidatingFrame(android.content.Context context) { super(context); }
        @Override public void invalidate() {
            super.invalidate();
            invalidations++;
        }
    }
    public static final class StartSideExceptHeadsUpLayout extends LinearLayout {
        float coord;
        StartSideExceptHeadsUpLayout(android.content.Context context) { super(context); }
        public float getTransXForCoord() { return coord; }
    }
    public static final class EndSideContentLayout extends LinearLayout {
        float coord;
        EndSideContentLayout(android.content.Context context) { super(context); }
        public float getTransXForCoord() { return coord; }
    }
    public static final class NotificationIconContainer extends FrameLayout {
        int updates;
        NotificationIconContainer(android.content.Context context) { super(context); }
        public void updateState() { updates++; }
    }
    private static final class NotificationBadgeView extends View {
        NotificationBadgeView(android.content.Context context) { super(context); }
    }
    private static final class CapsuleView extends View {
        CapsuleView(android.content.Context context) { super(context); }
    }
    public static final class NativeGroup extends LinearLayout {
        int updates;public boolean mIsEnableAnimation=true;HomeIconOrder order;final List<Boolean> animationPasses=new ArrayList<>();
        NativeGroup(android.content.Context context){super(context);}
        public void updateStates(){
            updates++;animationPasses.add(mIsEnableAnimation);float cursor=0;
            for(int i=0;i<getChildCount();i++){
                View child=getChildAt(i);var target=order==null?null:order.target(child);
                child.setX(target!=null&&target.visible()&&!target.drawOnly()?target.x():cursor);
                cursor+=child.getWidth()+child.getPaddingStart()+child.getPaddingEnd();
            }
        }
    }
    public static final class NativeIcon extends View {
        final String slot;boolean available=true,blocked;
        NativeIcon(android.content.Context context,String slot){super(context);this.slot=slot;}
        public String getSlot(){return slot;}public boolean isIconVisible(){return available;}public boolean isIconBlocked(){return blocked;}
    }
}
