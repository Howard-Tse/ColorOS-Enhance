package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.os.Bundle;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class CapsuleRepositoryTest {
    private static final String DATA = "com.oplus.systemui.plugins.seedling.capsule.data.";
    interface Control { }
    interface Capsule { }
    static class Wrapped { }
    static class Owner { }
    static class Action { Wrapped a; }
    static class Callback {
        Capsule c;
        void m(Bundle color) { }
        void x(Bundle width) { }
    }
    static class Controller implements Control {
        Wrapped a;
        Owner b;
        Controller(Wrapped model, Owner owner) { a = model; b = owner; }
    }
    static class Decoy {
        Wrapped a;
        Owner b;
        Decoy(Wrapped model, Owner owner) { }
    }

    private final Map<String, Class<?>> classes = new HashMap<>();
    private Class<?> load(String name) throws ClassNotFoundException {
        Class<?> type = classes.get(name);
        if (type == null) throw new ClassNotFoundException(name);
        return type;
    }

    @Test public void previousControllerDoesNotRequireTheOptionalCapacityOwner() throws Exception {
        classes.put(DATA + "repo.d", Callback.class);
        classes.put(DATA + "repo.e", Controller.class);
        var controller = CapsuleRepository.controller(this::load);
        assertSame(Wrapped.class, controller.model().getType());
        assertSame(Callback.class, CapsuleRepository.callback(this::load));
        classes.put(DATA + "repo.h", Owner.class);
        assertSame(Owner.class, controller.owner(this::load).getType());
    }

    private void shifted() {
        classes.put(DATA + "model.d", Control.class);
        classes.put(DATA + "model.e", Capsule.class);
        classes.put(DATA + "repo.d", Action.class);
        classes.put(DATA + "repo.e", Callback.class);
        classes.put(DATA + "repo.f", Controller.class);
        classes.put(DATA + "repo.i", Owner.class);
    }

    @Test public void callbackAndWrappedModelBelongToDifferentClasses() throws Exception {
        shifted();
        var controller = CapsuleRepository.controller(this::load);
        var item = new Controller(new Wrapped(), new Owner());
        assertSame(Controller.class, controller.type());
        assertSame(item.a, controller.model().get(item));
        assertSame(item.b, controller.owner(this::load).get(item));
        assertSame(Callback.class, CapsuleRepository.callback(this::load));
    }

    @Test public void rejectsUnrelatedControllerAndMixedOwnersWithoutDisablingAppearance() throws Exception {
        shifted();
        classes.put(DATA + "repo.f", Decoy.class);
        assertThrows(NoSuchFieldException.class, () -> CapsuleRepository.controller(this::load));
        classes.put(DATA + "repo.f", Controller.class);
        classes.put(DATA + "repo.h", Owner.class);
        classes.put(DATA + "repo.i", Wrapped.class);
        assertThrows(NoSuchFieldException.class, () -> CapsuleRepository.controller(this::load));
        assertSame(Callback.class, CapsuleRepository.callback(this::load));
    }
}
