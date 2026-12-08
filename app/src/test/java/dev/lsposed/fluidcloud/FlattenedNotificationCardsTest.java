package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class FlattenedNotificationCardsTest {
    public static final class Row {
        String a, b;
        View c;
        Action d, e;
        private Row(int unused) { throw new AssertionError("Inlined renderer does not call a row constructor"); }
    }

    public static final class State {
        List<Row> a;
        boolean b;
        private State(int unused) { throw new AssertionError("Inlined renderer does not call a state constructor"); }
    }

    interface Action { }
    record Creator(View view) {
        View b() { return view; }
    }
    static final class Model {
        final String a, x;
        final Creator i;
        final Action j = new Action() { };
        final Action l = new Action() { };
        boolean d;
        Model(String key, View view) {
            a = key;
            x = "service";
            i = new Creator(view);
        }
    }

    static final class Receiver {
        State value;
        void K(State next) { value = next; }
    }
    static final class Owner {
        List<Model> f = List.of();
        State g;
        Receiver m = new Receiver();
        boolean i = true;
        int refreshes, reapplies;
        void A(boolean blocked) { if (blocked) refreshes++; }
        int D(List<?> data) { return 0; }
        ArrayList<?> u(List<?> data) { return new ArrayList<>(data); }
        boolean y() { return g != null; }
        boolean z() { return true; }
    }
    public static final class Refresh {
        Object d;
        public Refresh(byte variant) { assertEquals(22, variant); }
        Object invoke() { ((Owner) d).reapplies++; return null; }
    }

    @Test public void extendedPresentationKeepsNativeRowsAndOnlyReappliesReminderWhenNeeded() throws Exception {
        var cards = new NativeNotificationCards(name -> switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "wp" -> Model.class;
            case "os1" -> Row.class;
            case "kw" -> State.class;
            case "wk1" -> Receiver.class;
            case "b1" -> Refresh.class;
            default -> throw new ClassNotFoundException(name);
        }, Owner.class, true);
        var owner = new Owner();
        var first = new Model("first", new View(RuntimeEnvironment.getApplication()));
        var empty = new Model("empty", null);
        var last = new Model("last", new View(RuntimeEnvironment.getApplication()));
        var models = List.of(first, empty, new Model("two", first.i.view()), new Model("three", first.i.view()),
                new Model("four", first.i.view()), new Model("five", first.i.view()), last);
        assertEquals(4, cards.present(owner, models));
        assertEquals(6, owner.g.a.size());
        assertEquals("last", owner.g.a.getLast().a);
        assertSame(last.i.view(), owner.g.a.getLast().c);
        assertSame(last.j, owner.g.a.getLast().d);
        assertSame(last.l, owner.g.a.getLast().e);
        assertSame(owner.g, owner.m.value);
        assertEquals(1, owner.refreshes);
        assertFalse(owner.f.contains(empty));
        assertEquals(3, cards.present(owner, models));

        // The real plugin replaces the input models when any metadata changes.
        var newLast = new Model("last", last.i.view());
        newLast.d = true;
        var updated = new ArrayList<>(models);
        updated.set(updated.size() - 1, newLast);
        assertEquals(5, cards.present(owner, updated));
        assertTrue(owner.m.value.b);
        assertEquals(1, owner.refreshes);
        assertEquals(1, owner.reapplies);
    }
}
