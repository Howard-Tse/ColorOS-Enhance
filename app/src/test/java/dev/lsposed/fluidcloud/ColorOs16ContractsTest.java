package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
public class ColorOs16ContractsTest {
    enum State {
        NORMAL, MIN, HIDE;
        static final State n = MIN;
        static final State o = HIDE;
        @Override public String toString() { return "display string"; }
    }
    @Test public void stateUsesEnumIdentityNotFieldNamesOrLabels() throws Exception {
        assertSame(State.o, ColorOs16Plugin.state(State.class, "HIDE"));
        assertThrows(NoSuchFieldException.class, () -> ColorOs16Plugin.state(State.class, "n"));
        assertThrows(NoSuchFieldException.class, () -> ColorOs16Plugin.state(Object.class, "HIDE"));
    }

    static class Lottie {
        public void setAnimationFromJson(String data, String key) { }
        public void setAnimationFromUrl(String url, String key) { }
        public void setAnimationFromJson(String data) { }
    }
    static class UrlOnly {
        public void setAnimationFromUrl(String url, String key) { }
    }
    @Test public void lottieNeverTreatsUrlAsAnimationJson() throws Exception {
        assertEquals(Lottie.class.getDeclaredMethod("setAnimationFromJson", String.class, String.class),
                NativeMediaWave.jsonLoader(Lottie.class));
        assertThrows(NoSuchMethodException.class, () -> NativeMediaWave.jsonLoader(UrlOnly.class));
    }

    static class ParentBar { public boolean dispatchTouchEvent(android.view.MotionEvent event) { return false; } }
    static class Bar extends ParentBar { }
    static class Extension { public void handleClick() { } }
    @Test public void inheritedTouchDoesNotQualifyAsStatusBarClickSupport() {
        assertFalse(CapsuleClickTopGuard.hasClickCallbacks(Bar.class, Object.class));
        assertTrue(CapsuleClickTopGuard.hasClickCallbacks(ParentBar.class, Object.class));
        assertTrue(CapsuleClickTopGuard.hasClickCallbacks(Bar.class, Extension.class));
    }

    enum Source { SOURCE_NOTIFICATION, SOURCE_COMMON }
    @Test public void retainAllEligibleCapsulesInStableNativeOrderBeyondFour() {
        var input = List.of("b1", "a1", "c1", "filtered", "a2", "b2", "a3");
        assertEquals(List.of("a1", "a2", "a3", "b1", "b2", "c1"),
                ColorOs16NotificationCapacity.select(input, s -> !s.equals("filtered"),
                        Comparator.comparing(s -> s.charAt(0))));
        assertEquals("b1", input.getFirst());
    }
    @Test public void buildOnlyMissingConvertedViewsBeyondNativeWindow() throws Exception {
        var input = new java.util.ArrayList<>(java.util.stream.IntStream.range(0, 25).boxed().toList());
        var scheduled = new java.util.ArrayList<Integer>();
        ColorOs16NotificationCapacity.extendQueue(input, java.util.Map.of(21, "queued"),
                item -> item != 22, item -> item == 23, (item, index) -> {
                    assertEquals(item.intValue(), index);
                    scheduled.add(item);
                    input.remove(item); // The native queue can update its list synchronously.
                });
        assertEquals(List.of(20, 24), scheduled);
    }
    enum Size { VIEW_SIZE_LG, VIEW_SIZE_SM, VIEW_SIZE_IMMERSIVE }
    enum Area { ENTRY_STATUS_BAR, ENTRY_NOTIFICATION }
    record Template(Size e, View getView) { }
    static class NotificationModel {
        StatusBarNotification a;
        List<Template> views = List.of();
        boolean complete = true;
        int prepared;
        public List<Template> j() { return views; }
        public boolean m() { return complete; }
        public void y() { }
    }
    static final class PhoneModel extends NotificationModel {
        PhoneModel(StatusBarNotification notification, Area area) { a = notification; }
        public void A() { prepared++; }
    }
    static final class PadModel extends NotificationModel {
        int assignments;
        StatusBarNotification lastPrepared;
        PadModel(StatusBarNotification notification, Area area) { a = notification; }
        public void A(StatusBarNotification notification) { assignments++; a = notification; }
        public void B() { prepared++; lastPrepared = a; }
    }
    private static StatusBarNotification notification() {
        return new StatusBarNotification("sample", "sample", 7, null, 10001, 1, 0, new Notification(),
                android.os.Process.myUserHandle(), 1L);
    }
    private static LegacyNotificationCloud.Models templates(ColorOs16Plugin.Templates layout, Class<?> model)
            throws ReflectiveOperationException {
        return LegacyNotificationCloud.Models.resolve(layout, model, Area.class, Template.class, Size.class);
    }
    @Test public void padReusesModelAndAssignsSourceBeforePreparingOnce() throws Exception {
        var contract = templates(ColorOs16Plugin.Templates.PAD, PadModel.class);
        var first = notification();
        var next = notification();
        var model = (PadModel) contract.update(null, first, Area.ENTRY_STATUS_BAR);
        assertEquals(0, model.assignments);
        assertSame(first, model.lastPrepared);
        assertSame(model, contract.update(model, next, Area.ENTRY_STATUS_BAR));
        assertSame(next, model.lastPrepared);
        assertEquals(1, model.assignments);
        assertEquals(2, model.prepared);
    }
    @Test public void existingTemplatesKeepNoArgumentPrepareAndRejectMixedSignatures() throws Exception {
        var contract = templates(ColorOs16Plugin.Templates.STANDARD, PhoneModel.class);
        var model = (PhoneModel) contract.update(null, notification(), Area.ENTRY_NOTIFICATION);
        var next = notification();
        assertSame(model, contract.update(model, next, Area.ENTRY_NOTIFICATION));
        assertSame(next, model.a);
        assertEquals(2, model.prepared);
        assertThrows(NoSuchMethodException.class, () -> templates(ColorOs16Plugin.Templates.PAD, PhoneModel.class));
        assertThrows(NoSuchMethodException.class, () -> templates(ColorOs16Plugin.Templates.STANDARD, PadModel.class));
    }
    @Test public void nativeReadyFlagAloneCannotHideAnOriginalNotification() throws Exception {
        var contract = templates(ColorOs16Plugin.Templates.PAD, PadModel.class);
        var model = new PadModel(notification(), Area.ENTRY_STATUS_BAR);
        assertFalse(contract.rendered(model, true));
        assertFalse(contract.rendered(model, false));
        var root = new FrameLayout(RuntimeEnvironment.getApplication());
        var large = new Template(Size.VIEW_SIZE_LG, root);
        var small = new Template(Size.VIEW_SIZE_SM, root);
        model.views = List.of(small, large);
        assertFalse(contract.rendered(model, true));
        root.addView(new View(root.getContext()));
        model.views = List.of(large);
        assertTrue(contract.rendered(model, false));
        assertFalse(contract.rendered(model, true));
        model.views = List.of(small, small);
        assertFalse(contract.rendered(model, true));
        model.views = List.of(large, small);
        assertTrue(contract.rendered(model, true));
        model.complete = false;
        assertFalse(contract.rendered(model, true));
    }

    record Model(Source getSourceType, boolean m) { }
    record Wrapper(Size l, View content) {
        public View n(boolean visible) { return visible ? content : null; }
    }
    @Test public void onlyCommonModelsUseThisLifecycle() throws Exception {
        var views = NativeNotificationCloud.CommonViews.resolve(Model.class, Wrapper.class, Source.class, Size.class);
        assertTrue(views.accepts(new Model(Source.SOURCE_COMMON, false)));
        assertFalse(views.accepts(new Model(Source.SOURCE_NOTIFICATION, true)));
    }
    @Test public void waitForBothNativeViewsAndTheNativeCompletionFlag() throws Exception {
        var views = NativeNotificationCloud.CommonViews.resolve(Model.class, Wrapper.class, Source.class, Size.class);
        var model = new Model(Source.SOURCE_COMMON, true);
        var content = new View(RuntimeEnvironment.getApplication());
        var small = new Wrapper(Size.VIEW_SIZE_SM, content);
        var large = new Wrapper(Size.VIEW_SIZE_LG, content);
        var extra = new Wrapper(Size.VIEW_SIZE_IMMERSIVE, content);
        assertFalse(views.ready(model, List.of(small, small)));
        assertFalse(views.ready(model, List.of(large, extra)));
        assertFalse(views.ready(model, List.of(small, new Wrapper(Size.VIEW_SIZE_LG, null))));
        assertFalse(views.ready(new Model(Source.SOURCE_COMMON, false), List.of(small, large)));
        assertTrue(views.ready(model, List.of(large, extra, small)));
    }
}
