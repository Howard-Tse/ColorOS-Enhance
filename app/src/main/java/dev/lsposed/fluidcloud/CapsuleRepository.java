package dev.lsposed.fluidcloud;

import android.os.Bundle;
import java.lang.reflect.Field;

/** The named ColorOS 17 layouts reuse repo.e for two different roles. */
final class CapsuleRepository {
    private static final String DATA = "com.oplus.systemui.plugins.seedling.capsule.data.";
    private static final String REPO = DATA + "repo.";

    private CapsuleRepository() { }

    record Controller(Class<?> type, Field model, String ownerName) {
        Field owner(NativeCapsuleAppearance.Lookup lookup) throws ReflectiveOperationException {
            return Reflect.field(type, "b", lookup.load(REPO + ownerName));
        }
    }

    static Controller controller(NativeCapsuleAppearance.Lookup lookup) throws ReflectiveOperationException {
        Class<?> type = lookup.load(REPO + "e");
        try {
            // Foreground filtering and the empty capsule only need the wrapped type.
            return new Controller(type, Reflect.field(type, "a", Object.class), "h");
        } catch (NoSuchFieldException missingModel) {
            Class<?> shifted = lookup.load(REPO + "f");
            if (!lookup.load(DATA + "model.d").isAssignableFrom(shifted)) throw missingModel;
            var controller = new Controller(shifted, Reflect.field(shifted, "a", Object.class), "i");
            Field owner = controller.owner(lookup);
            if (!Reflect.instance(controller.model()) || !Reflect.instance(owner)) throw missingModel;
            shifted.getDeclaredConstructor(controller.model().getType(), owner.getType());
            return controller;
        }
    }

    static Class<?> callback(NativeCapsuleAppearance.Lookup lookup) throws ReflectiveOperationException {
        Class<?> type = lookup.load(REPO + "d");
        try {
            Reflect.field(type, "c", Object.class);
            return type;
        } catch (NoSuchFieldException shifted) {
            type = lookup.load(REPO + "e");
            Reflect.field(type, "c", lookup.load(DATA + "model.e"));
            Reflect.method(type, "m", void.class, Bundle.class);
            Reflect.method(type, "x", void.class, Bundle.class);
            return type;
        }
    }
}
