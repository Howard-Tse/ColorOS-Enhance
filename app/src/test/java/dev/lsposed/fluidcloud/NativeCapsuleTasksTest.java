package dev.lsposed.fluidcloud;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="mdpi")
public class NativeCapsuleTasksTest {
    enum State { NORMAL, HIDE }
    record Item(String a, String v) {}
    static final class Model {
        List<Item> m = List.of(new Item("first","timer"),new Item("secret","hidden"),
                new Item("second","268452006"));
        String n = "first";
        Callback callback = new Callback(this);
    }
    static final class Callback {
        Model a;
        int calls, hides;
        Callback(Model model) { a = model; }
        void a(int from, int to, int direction, int gesture) {
            calls++;
            assertEquals(direction,gesture);
            assertEquals(a.n,a.m.get(from).a());
            assertNotEquals("secret",a.m.get(to).a());
            a.n = a.m.get(to).a();
        }
        void b(int from, int to, int direction, int gesture) { fail("show"); }
        void c(int from, int to, int direction, int gesture) {
            assertEquals(a.m.size(), to);
            assertEquals(a.n, a.m.get(from).a());
            hides++;
        }
    }
    static final class Container extends FrameLayout {
        Model n = new Model();
        State m = State.NORMAL;
        String l = "first";
        View pill;
        Container(Activity activity) {
            super(activity);
            addView(pill = new View(activity));
        }
        View find(String key) { return l.equals(key) ? pill : null; }
        void h(Item ui,boolean keep) { fail("manual rebind"); }
    }
    private ActivityController<Activity> activity;
    private Container container;
    private NativeCapsuleTasks tasks;
    private NativeCapsuleSelection selection;

    @Before public void setup() throws Exception {
        activity = Robolectric.buildActivity(Activity.class).setup().visible();
        container = new Container(activity.get());
        activity.get().setContentView(container);
        container.layout(0,0,360,40);
        container.pill.layout(115,5,245,35);
        selection = new NativeCapsuleSelection(container,Reflect.field(Container.class,"l",String.class),
                Reflect.method(Container.class,"find",View.class,String.class));
        NativeCapsuleAppearance.Lookup lookup = name -> switch (name) {
            case "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleContainer" -> Container.class;
            case "com.oplus.systemui.plugins.seedling.capsule.ui.viewmodel.u" -> Model.class;
            case "com.oplus.systemui.plugins.seedling.capsule.ui.viewmodel.l" -> Callback.class;
            case "com.oplus.systemui.plugins.seedling.capsule.ui.model.f",
                    "com.oplus.systemui.plugins.seedling.capsule.data.model.a" -> Item.class;
            default -> throw new ClassNotFoundException(name);
        };
        tasks = new NativeCapsuleTasks(lookup,new NativeCapsuleCycle(lookup,false),false);
    }
    @After public void close() { activity.close(); }

    @Test public void yieldingLeavesTheNotificationInTheSwipeListAndSkipsEarlierYields() {
        var original = container.n.m;
        assertTrue(tasks.yieldNotification(selection.selected(), "secret"::equals));
        assertSame(original, container.n.m);
        assertEquals("second", container.n.n);
        assertEquals(1, container.n.callback.calls);
        assertFalse(tasks.yieldNotification(selection.selected(), key -> true));
        assertEquals(0, container.n.callback.hides);
    }

    @Test public void yieldingUsesTheNativeBlankSlotOnlyWhenNoOtherTaskRemains() {
        var current = selection.selected();
        container.m = State.HIDE;
        assertFalse(tasks.yieldNotification(current, key -> true));
        container.m = State.NORMAL;
        assertTrue(tasks.yieldNotification(current, key -> true));
        assertEquals(1, container.n.callback.hides);
        assertEquals(0, container.n.callback.calls);
        assertEquals(3, container.n.m.size());
    }

    @Test public void yieldingPrefersMusicThenThePersistentSlotWithoutAServiceId() {
        container.n.m = List.of(new Item("first", ""), new Item(NativePersistentCapsule.KEY, ""), new Item("song", "music"));
        assertTrue(tasks.yieldNotification(selection.selected(), key -> false));
        assertEquals("song", container.n.n);
        container.n.n = "first";
        assertTrue(tasks.yieldNotification(selection.selected(), "song"::equals));
        assertEquals(NativePersistentCapsule.KEY, container.n.n);
        assertEquals(0, container.n.callback.hides);
    }
}
