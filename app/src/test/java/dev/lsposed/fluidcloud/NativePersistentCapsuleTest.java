package dev.lsposed.fluidcloud;

import android.app.NotificationManager;
import android.service.notification.StatusBarNotification;
import android.view.View;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
public class NativePersistentCapsuleTest {
    enum Entry { ENTRY_STATUS_BAR }
    enum Source { SOURCE_COMMON, SOURCE_NOTIFICATION }
    enum Size { VIEW_SIZE_SM }
    enum Type { LIVE }
    interface Lifecycle { }
    interface Action { }
    interface Wrapper {
        Size l();
        View n(boolean visible);
    }
    interface Raw {
        Lifecycle l();
        default Action t() { return null; }
        Source getSourceType();
        default List<Wrapper> j() { return List.of(); }
        default String getKey() { return ""; }
        default boolean m() { return false; }
        default boolean r() { return false; }
    }
    static class Common implements Raw {
        final Callback lifecycle = new Callback(this);
        boolean visible;
        Common(StatusBarNotification sbn, Object data, Entry entry) {
            assertEquals(NativePersistentCapsule.KEY, sbn.getTag());
            assertNull(data);
            assertSame(Entry.ENTRY_STATUS_BAR, entry);
        }
        @Override public Source getSourceType() { return Source.SOURCE_COMMON; }
        @Override public Lifecycle l() { return lifecycle; }
    }
    record Callback(Raw owner) implements Lifecycle {
        void h() { ((Common) owner).visible = true; }
        void g() { ((Common) owner).visible = false; }
    }
    static class WrongCallback extends Common {
        WrongCallback(StatusBarNotification sbn, Object data, Entry entry) { super(sbn, data, entry); }
        @Override public Lifecycle l() { return new Lifecycle() { }; }
    }
    static class Older extends Common {
        final OlderCallback callback = new OlderCallback(this);
        Older(StatusBarNotification sbn, Entry entry) { super(sbn, null, entry); }
        @Override public Lifecycle l() { return callback; }
    }
    record OlderCallback(Raw owner) implements Lifecycle, Action {
        void c() { ((Older) owner).visible = false; }
        void d() { ((Older) owner).visible = true; }
    }
    static class Listener {
        Callback current;
        public void publish(List<Raw> items) {
            if (current != null) current.g();
            current = items.isEmpty() ? null : (Callback) items.getFirst().l();
            if (current != null) current.h();
        }
    }

    private static NativePersistentCapsule.CommonLifecycle resolve(Class<?> owner) throws Exception {
        return NativePersistentCapsule.CommonLifecycle.resolve(owner, Object.class, Callback.class,
                Raw.class, Lifecycle.class, Entry.class, Source.class);
    }

    private static Raw create(NativePersistentCapsule.CommonLifecycle lifecycle, View content) throws Exception {
        var contract = new NativePersistentCapsule.Contract(true, false, Raw.class, Wrapper.class, Lifecycle.class,
                lifecycle, lifecycle == null ? null : Action.class, Entry.ENTRY_STATUS_BAR,
                Source.SOURCE_COMMON, Type.LIVE, Size.VIEW_SIZE_SM,
                null, null, null);
        return (Raw) NativePersistentCapsule.createModel(contract, content, 0);
    }

    @Test public void publishHideAndRepublishUseTheConcreteCallbackAndItsOwnModel() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var content = new View(context);
        var listener = new Listener();
        var publish = Listener.class.getDeclaredMethod("publish", List.class);
        // Replay the same reflective call with the old interface proxy and the concrete cast.
        Raw old = create(null, content);
        var failure = assertThrows(IllegalStateException.class, () -> Reflect.call(publish, listener, List.of(old)));
        assertTrue(failure.getCause() instanceof ClassCastException);

        Raw model = create(resolve(Common.class), content);
        Reflect.call(publish, listener, List.of(model));
        Common owner = (Common) listener.current.owner();
        assertTrue(owner.visible);
        assertSame(owner.lifecycle, model.l());
        assertTrue(owner.j().isEmpty());
        assertEquals(NativePersistentCapsule.KEY, model.getKey());
        assertTrue(model.m() && model.r());
        assertEquals(1, model.j().size());
        assertSame(Size.VIEW_SIZE_SM, model.j().getFirst().l());
        assertSame(content, model.j().getFirst().n(true));
        Reflect.call(publish, listener, List.of());
        assertFalse(owner.visible);
        Reflect.call(publish, listener, List.of(model));
        assertTrue(owner.visible);
        assertEquals(0, context.getSystemService(NotificationManager.class).getActiveNotifications().length);
    }

    @Test public void olderLayoutUsesItsOwnConstructorAndConcreteActionMarker() throws Exception {
        var lifecycle = NativePersistentCapsule.CommonLifecycle.resolve(Older.class, null, OlderCallback.class,
                Raw.class, Lifecycle.class, Entry.class, Source.class);
        var model = create(lifecycle, new View(RuntimeEnvironment.getApplication()));
        var callback = (OlderCallback) model.l();
        assertSame(callback, model.t());
        callback.d();
        assertTrue(((Older) callback.owner()).visible);
        callback.c();
        assertFalse(((Older) callback.owner()).visible);
    }

    @Test public void rejectIncompatibleOwnersSourcesAndCallbacksBeforePublication() throws Exception {
        assertThrows(NoSuchMethodException.class, () -> resolve(Object.class));
        var lifecycle = resolve(Common.class);
        assertThrows(IllegalStateException.class, () -> lifecycle.create("test", Entry.ENTRY_STATUS_BAR,
                Source.SOURCE_NOTIFICATION));
        var content = new View(RuntimeEnvironment.getApplication());
        assertThrows(IllegalStateException.class, () -> create(resolve(WrongCallback.class), content));
    }
}
