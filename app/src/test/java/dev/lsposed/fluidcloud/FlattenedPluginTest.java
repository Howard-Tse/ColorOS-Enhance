package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import org.junit.Test;

public class FlattenedPluginTest {
    static final class Cache { boolean c; }
    static final class State { static State j; Cache c; }
    static final class Listener { State a; }
    static final class OtherState { static OtherState j; Cache c; }
    static final class Root {}
    static final class Window {
        Root g;
        void a(boolean attach) { }
        void e() { }
    }
    static final class AttachListener { Root g; }
    private static NativeCameraCard.Lookup lookup(Class<?> first, Class<?> second) {
        return name -> switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "hk1", "ha1" -> first;
            case "ik1", "ia1" -> second;
            default -> throw new ClassNotFoundException(name);
        };
    }

    @Test public void aReusedClassNameDoesNotIdentifyTheStateOrWindow() throws Exception {
        assertSame(State.class, FlattenedPlugin.state(lookup(Listener.class, State.class)));
        assertSame(State.class, FlattenedPlugin.state(lookup(State.class, Cache.class)));
        assertSame(Window.class, FlattenedPlugin.window(lookup(AttachListener.class, Window.class), Root.class));
        assertSame(Window.class, FlattenedPlugin.window(lookup(Window.class, AttachListener.class), Root.class));
    }

    @Test public void noGuessWhenTwoOrZeroCandidatesMatch() {
        assertThrows(NoSuchFieldException.class, () -> FlattenedPlugin.state(lookup(State.class, OtherState.class)));
        assertThrows(NoSuchFieldException.class, () -> FlattenedPlugin.state(lookup(Listener.class, Cache.class)));
        assertThrows(NoSuchFieldException.class, () -> FlattenedPlugin.window(lookup(Root.class, AttachListener.class), Root.class));
    }
}
