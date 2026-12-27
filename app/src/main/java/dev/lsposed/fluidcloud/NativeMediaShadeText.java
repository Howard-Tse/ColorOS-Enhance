package dev.lsposed.fluidcloud;

import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.List;

/** Reuses the OEM text and lyric updates when a native media notification row is shown unlocked. */
final class NativeMediaShadeText {
    private static final String MEDIA = "com.oplus.systemui.plugins.shared.template.section.media.";
    private static final String COLLECT = MEDIA + "MediaPlayerSection$updatePageContent$1$";

    private record Firmware(String section, String model, String keyguard, String sectionState,
                            String textCollector, String lyricCollector, String textUpdate, String lyricUpdate,
                            String showingLyrics, String immersive, String lyricLines,
                            String view, String notification, String alternateFlow) { }
    private static final Firmware CURRENT = new Firmware("x1", "l", "P", "d", "8$2", "11$2", "Q", "L", "g0", "R", "p", "h", "o", "g");
    // Both x1 variants have p(). Only the one whose collectors call R/M uses it for notifications.
    private static final Firmware SHIFTED = new Firmware("x1", "l", "P", "d", "8$2", "11$2", "R", "M", "g0", "R", "p", "h", "p", "g");
    private static final Firmware EARLIER = new Firmware("s1", "k", "O", "c", "7$2", "10$2", "O", "J", "d0", "Q", "o", "h", "o", "g");
    private static final Firmware FLATTENED = new Firmware("g2", "l", "P", "d", "8$2", "11$2", "R", "L", "f0", "R", "p", "g", "p", "n");

    private final HookEntry module;
    private final Field model, keyguardFlow, sectionState;
    private final Method view, notification, keyguardValue, alternateFlow, alternateValue;
    private final Observer metadata, position;
    private final Set<Object> sections = Collections.newSetFromMap(new WeakHashMap<>());
    private final LyricMode lyricMode;
    private boolean observed;

    record LyricMode(Field showing, Field immersive, Field lines) {
        boolean needsMetadata(Object section, Object vm, Method value) {
            if (Boolean.TRUE.equals(Reflect.get(showing, section))) return false;
            if (Boolean.TRUE.equals(Reflect.call(value, Reflect.get(immersive, vm)))) return false;
            Object data = Reflect.call(value, Reflect.get(lines, vm));
            return data instanceof List<?> timed && !timed.isEmpty();
        }
    }

    static NativeMediaShadeText install(HookEntry module, ClassLoader loader, List<XposedInterface.HookHandle> handles)
            throws ReflectiveOperationException {
        ReflectiveOperationException failure = null;
        for (Firmware firmware : List.of(CURRENT, EARLIER, FLATTENED, SHIFTED)) {
            NativeMediaShadeText adapter;
            try { adapter = new NativeMediaShadeText(module, loader, firmware); }
            catch (ReflectiveOperationException unavailable) { failure = unavailable; continue; }
            adapter.install(handles);
            return adapter;
        }
        if (nativeCollectors(loader)) {
            // This player updates its title from the metadata flow and calls A()
            // on position changes directly, without the newer keyguard-only gate.
            module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.NATIVE);
            return null;
        }
        var unavailable = new NoSuchMethodException("Native media shade text");
        unavailable.initCause(failure);
        throw unavailable;
    }

    static boolean nativeCollectors(ClassLoader loader) {
        try {
            Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
            if (!ColorOs16Plugin.originalCapsule(container)) return false;
            Class<?> section = Reflect.type(loader, "f7.p5");
            Reflect.field(section, "i", Reflect.type(loader, "f7.d2"));
            Reflect.method(section, "l", boolean.class);
            Reflect.method(section, "A", void.class);
            Class<?> metadata = Reflect.type(loader, "f7.l5");
            Reflect.field(metadata, "m", section);
            Reflect.method(metadata, "invokeSuspend", Object.class, Object.class);
            Class<?> position = Reflect.type(loader, "f7.k4");
            Reflect.field(position, "n", section);
            Reflect.method(position, "c", Object.class, Long.class);
            return true;
        } catch (ReflectiveOperationException | LinkageError unavailable) { return false; }
    }

    private NativeMediaShadeText(HookEntry module, ClassLoader loader, Firmware firmware) throws ReflectiveOperationException {
        this.module = module;
        Class<?> section = Reflect.type(loader, MEDIA + firmware.section);
        model = Reflect.field(section, firmware.model, Object.class);
        keyguardFlow = Reflect.field(model.getType(), firmware.keyguard, Object.class);
        keyguardValue = Reflect.method(keyguardFlow.getType(), "getValue", Object.class);
        sectionState = Reflect.field(model.getType(), firmware.sectionState, Object.class);
        alternateFlow = sectionState.getType().getMethod(firmware.alternateFlow);
        alternateValue = alternateFlow.getReturnType().getMethod("getValue");
        view = Reflect.method(section, firmware.view, ViewGroup.class);
        notification = Reflect.method(section, firmware.notification, boolean.class);
        // Optional on other ROMs. Both the mode and timed lines use the same native state-flow type.
        LyricMode mode;
        try {
            mode = new LyricMode(Reflect.field(section, firmware.showingLyrics, boolean.class),
                    Reflect.field(model.getType(), firmware.immersive, keyguardFlow.getType()),
                    Reflect.field(model.getType(), firmware.lyricLines, keyguardFlow.getType()));
        } catch (NoSuchFieldException unavailable) { mode = null; }
        lyricMode = mode;
        metadata = new Observer(loader, section, firmware.textCollector, firmware.textUpdate, false);
        position = new Observer(loader, section, firmware.lyricCollector, firmware.lyricUpdate, true);
    }

    private void install(List<XposedInterface.HookHandle> handles) {
        List<XposedInterface.HookHandle> installed = new ArrayList<>();
        try {
            for (Observer observer : List.of(metadata, position)) {
                observer.deoptimizeCallers();
                installed.add(module.hook(observer.callback).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            observer.update(chain.getThisObject());
                            return result;
                        }));
            }
        } catch (RuntimeException | LinkageError failure) {
            for (var handle : installed) handle.unhook();
            throw failure;
        }
        handles.addAll(installed);
        module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.INSTALLED);
    }

    // Native metadata can arrive while the row still belongs to keyguard. Replay it once
    // when the shade takes ownership, including for paused tracks with no position ticks.
    void restoreRow(View row) {
        try {
            for (Object section : sections) {
                View content = (View) Reflect.call(view, section);
                if (module.mediaShadeRow(content) == row) Reflect.call(metadata.render, section, true);
            }
        } catch (RuntimeException | LinkageError failure) {
            module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.FAILED);
        }
    }

    private final class Observer {
        private final Class<?> type;
        private final Field owner;
        private final Method callback, render;
        private final boolean positionOnly;

        Observer(ClassLoader loader, Class<?> section, String suffix, String update, boolean positionOnly)
                throws ReflectiveOperationException {
            this.positionOnly = positionOnly;
            type = Reflect.type(loader, COLLECT + suffix);
            owner = Reflect.field(type, "this$0", section);
            callback = Reflect.method(type, "invokeSuspend", Object.class, Object.class);
            render = Reflect.method(section, update, void.class, boolean.class);
        }

        void deoptimizeCallers() {
            // The Kotlin bridge can inline the small collector on cached firmware builds.
            for (Method caller : type.getDeclaredMethods()) {
                if (caller.getName().equals("invoke") && caller.getParameterCount() == 2) module.deoptimize(caller);
            }
        }

        void update(Object collector) {
            if (!module.mediaShadeEnabled()) return;
            try {
                Object section = Reflect.get(owner, collector);
                if (!positionOnly && (boolean) Reflect.call(notification, section)) sections.add(section);
                if (!module.mediaShadeActive()) return;
                View row = module.mediaShadeRow((View) Reflect.call(view, section));
                if (row == null || !(boolean) Reflect.call(notification, section)) return;
                boolean shown = row.isShown() && row.hasWindowFocus();
                if (positionOnly && !shown) return;
                Object vm = Reflect.get(model, section);
                boolean keyguard = Boolean.TRUE.equals(Reflect.call(keyguardValue, Reflect.get(keyguardFlow, vm)));
                Object fallback = Reflect.call(alternateFlow, Reflect.get(sectionState, vm));
                boolean nativeUpdate = Boolean.TRUE.equals(Reflect.call(alternateValue, fallback));
                boolean restore = positionOnly && !keyguard && lyricMode != null && lyricMode.needsMetadata(section, vm, keyguardValue);
                if (!restore && !needsReplay(keyguard, nativeUpdate, positionOnly, shown)) return;
                // Only the metadata renderer can switch the native title back into lyric mode.
                // Once restored, ordinary position updates keep using the cheaper lyric renderer.
                Reflect.call(restore ? metadata.render : render, section, restore || !shown);
                if (!observed) {
                    observed = true;
                    module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.ACTIVE);
                }
            } catch (RuntimeException | LinkageError failure) {
                observed = false;
                module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.FAILED);
            }
        }
    }

    static boolean needsReplay(boolean keyguard, boolean nativeUpdate, boolean positionOnly, boolean shown) {
        return !keyguard && !nativeUpdate && (!positionOnly || shown);
    }
}
