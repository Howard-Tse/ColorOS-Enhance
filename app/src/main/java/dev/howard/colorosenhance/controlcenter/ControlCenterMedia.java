package dev.howard.colorosenhance.controlcenter;

import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsSeekBar;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Operate on the media holder only. ColorOS still computes free space, moves tiles and commits edits. */
final class ControlCenterMedia {
    private static final DiagnosticPoint POINT = DiagnosticPoint.CONTROL_CENTER_MEDIA;
    private static final String QS = "com.oplus.systemui.plugins.qs.customize.view.";
    private static final String MEDIA = "com.oplus.systemui.qs.media.";
    private static final String ANIMATOR = "com.android.systemui.animation.OplusMediaPanelAnimator";
    private final Supplier<ControlCenterConfig> settings;
    private final Map<ViewGroup, WeakReference<WideMediaCard>> panels = new WeakHashMap<>();
    private Editor editor;
    private MediaWaves waves;
    private ControlCenterModule module;
    private boolean sawHandle, sawWide;

    ControlCenterMedia(Supplier<ControlCenterConfig> settings) {
        this.settings = settings;
    }

    FreeMediaSize freeSize(Class<?> pager, ClassLoader loader) {
        if (editor == null) return null;
        try { return new FreeMediaSize(editor, pager, loader); }
        catch (ReflectiveOperationException | LinkageError unsupported) { return null; }
    }

    void install(ControlCenterModule module, ClassLoader loader) {
        this.module = module;
        var hooks = new ArrayList<HookHandle>();
        try {
            Class<?> holder = Class.forName(QS + "viewholder.EditableMediaViewHolder", false, loader);
            editor = new Editor(holder);
            var preview = new MediaResizePreview(loader, editor.current.getReturnType());
            Class<?> panel;
            try { panel = Class.forName(MEDIA + "SepQsLargeMediaPanelView", false, loader); }
            catch (ClassNotFoundException older) {
                panel = Class.forName(MEDIA + "OplusQsLargeMediaPanelView", false, loader);
            }
            if (!ViewGroup.class.isAssignableFrom(panel)) throw new NoSuchMethodException("media panel");
            Method init = panel.getDeclaredMethod("initView");
            installDetailTransition(loader, panel, hooks);
            installSeek(panel, hooks);
            var inflation = new MediaPanelInflation(panel, holder);
            var storage = new MediaSizeStorage(loader, editor.current.getReturnType());
            editor.inflation = inflation;
            hooks.add(module.hook(inflation.finish).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                // A panel can still be in flight when the setting is turned off.
                if (inflation.panel.isInstance(chain.getThisObject())) {
                    inflation.prepare((ViewGroup) chain.getThisObject());
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(storage.write).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                List<?> rows = (List<?>) chain.getArg(1);
                List<?> safe = storage.encode((int) chain.getArg(0), rows, inflation.repaired);
                if (safe == rows) return chain.proceed();
                return chain.proceed(new Object[]{chain.getArg(0), safe, chain.getArg(2)});
            }));
            hooks.add(module.hook(storage.load).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (settings.get().wideMedia()) storage.restore((int) chain.getArg(0), (List<?>) chain.getArg(1));
                return chain.proceed();
            }));
            hooks.add(module.hook(preview.preview).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Sizes sizes = editor.sizes;
                Object tile = chain.getArg(1);
                if (sizes == null || !settings.get().wideMedia() || !preview.isMedia(tile)) return chain.proceed();
                List<?> allowed = preview.allowed((List<?>) chain.getArg(0), tile, chain.getArg(2),
                        sizes, chain::proceed, error -> DiagnosticReporter.failure(POINT, error));
                module.log(Log.INFO, "ControlCenter", "Media preview: " + allowed.size() + " size(s)");
                return allowed;
            }));
            module.deoptimize(preview.caller);
            hooks.add(module.hook(init).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                updatePanel((ViewGroup) chain.getThisObject());
                return result;
            }));
            // Binding also runs when a holder is recycled while the editor is already open.
            for (Method target : List.of(editor.edit, editor.bind)) {
                hooks.add(module.hook(target).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    updateHolder(chain.getThisObject());
                    return result;
                }));
                module.deoptimize(target);
            }
            installAnimation(module, loader, holder);
            waves = MediaWaves.install(module,loader,panel,settings,hooks);
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(HookHandle::unhook);
            editor = null;
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, unavailable);
        }
    }

    private void installSeek(Class<?> panel, List<HookHandle> hooks) {
        try {
            Class<?> bar = method(panel, "getSeekBar").getReturnType();
            Method touch = method(bar, "onTouchEvent", MotionEvent.class);
            if (!AbsSeekBar.class.isAssignableFrom(bar) || touch.getReturnType()!=boolean.class
                    || !touch.getDeclaringClass().getName().startsWith("com.coui.appcompat.seekbar.")) return;
            hooks.add(module.hook(touch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (((MotionEvent) chain.getArg(0)).getActionMasked()==MotionEvent.ACTION_DOWN
                        && settings.get().wideMedia() && chain.getThisObject() instanceof AbsSeekBar seek) {
                    for (var parent = seek.getParent(); parent instanceof ViewGroup group; parent = group.getParent()) {
                        if (!panel.isInstance(group)) continue;
                        WideMediaCard card = cardFor(group);
                        if (card != null) {
                            try { card.seekDown(group, seek); }
                            catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                                DiagnosticReporter.failure(POINT, error);
                            }
                        }
                        break;
                    }
                }
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.INFO, "ControlCenter", "Using native media seek handling");
        }
    }

    private void installDetailTransition(ClassLoader loader, Class<?> panel, List<HookHandle> hooks)
            throws ReflectiveOperationException {
        Method launching;
        try {
            launching = method(panel, "setLaunchingAnimating", boolean.class);
        } catch (NoSuchMethodException older) {
            // The first ColorOS 16 panel has no launch callback. Its animator owns both ends.
            if (!panel.getName().equals(MEDIA + "OplusQsLargeMediaPanelView")) throw older;
            Class<?> animator = Class.forName(ANIMATOR, false, loader);
            Class<?> value = Class.forName(animator.getName() + "$MediaAnimValue", false, loader);
            Field source = field(animator, "mediaSimpleViewProvider");
            Method begin = method(animator, "prepareExpand", boolean.class, value);
            Method end = method(animator, "finishExpand");
            if (!source.getType().isAssignableFrom(panel) || begin.getReturnType() != void.class
                    || end.getReturnType() != void.class) throw older;
            for (Method target : List.of(begin, end)) {
                hooks.add(module.hook(target).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    WideMediaCard card = cardFor(get(source, chain.getThisObject()));
                    if (card != null && target == begin) card.transition(true);
                    try { return chain.proceed(); }
                    finally { if (card != null && target == end) card.transition(false); }
                }));
                module.deoptimize(target);
            }
            return;
        }
        if (launching.getReturnType() != void.class) throw new NoSuchMethodException("media transition");
        hooks.add(module.hook(launching).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            WideMediaCard card = cardFor(chain.getThisObject());
            boolean start = (boolean) chain.getArg(0);
            if (card != null && start) card.transition(true);
            try { return chain.proceed(); }
            finally { if (card != null && !start) card.transition(false); }
        }));
        installWideSources(loader, panel, hooks);
    }

    // The detail carousel has its own scale. Applying that correction to the simple card moves
    // its background down at frame zero. The native blur layer already interpolates both axes
    // directly from source to destination. Only select that path for our own full-card artwork.
    private void installWideSources(ClassLoader loader, Class<?> panel, List<HookHandle> hooks) {
        try {
            Class<?> animator = Class.forName(ANIMATOR, false, loader);
            Class<?> property = Class.forName(ANIMATOR + "$MediaViewAnimProperty", false, loader);
            Class<?> state = Class.forName("com.android.systemui.animation.TransitionAnimator$State", false, loader);
            Method frame = method(animator, "doViewAnimation", String.class, View.class, property, state, boolean.class);
            if (frame.getReturnType() != void.class || method(animator,"getCarouselScaleX").getReturnType() != float.class
                    || !"TYPE_BG_VIEW".equals(field(animator, "TYPE_BG_VIEW").get(null))
                    || !"TYPE_BLUR_OVERLAY".equals(field(animator, "TYPE_BLUR_OVERLAY").get(null))) return;
            hooks.add(module.hook(frame).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!(boolean) chain.getArg(4) && ("TYPE_BG_VIEW".equals(chain.getArg(0))
                        || "TYPE_COVER_IMG".equals(chain.getArg(0))) && chain.getArg(1) instanceof View view
                        && view.getForeground() instanceof MediaBackdrop) {
                    return chain.proceed(new Object[]{"TYPE_BLUR_OVERLAY",view,chain.getArg(2),chain.getArg(3),false});
                }
                return chain.proceed();
            }));
            Method seek = method(panel, "getSeekBarPlaceholder");
            if (seek.getReturnType() != View.class) return;
            hooks.add(module.hook(seek).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                View original = (View) chain.proceed();
                WideMediaCard card = cardFor(chain.getThisObject());
                return card == null ? original : card.animationSource(original);
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.INFO, "ControlCenter", "Using native media transition sources");
        }
    }

    private WideMediaCard cardFor(Object panel) {
        WeakReference<WideMediaCard> ref = panels.get(panel);
        return ref == null ? null : ref.get();
    }

    void settingsChanged() {
        if (editor == null) return;
        if (waves != null) waves.changed();
        for (Object holder : new ArrayList<>(editor.holders.keySet())) updateHolder(holder);
        for (ViewGroup panel : new ArrayList<>(panels.keySet())) updatePanel(panel);
    }

    private void updateHolder(Object holder) {
        try {
            if (editor.update(holder, settings.get().wideMedia()) && !sawHandle) {
                sawHandle = true;
                module.log(Log.INFO, "ControlCenter", "Media resize handle enabled, repaired=" + editor.inflation.repaired);
                POINT.observed("editor: media 2x2 / 4x2");
            }
        } catch (RuntimeException | LinkageError error) {
            module.log(Log.WARN, "ControlCenter", "Media handle unavailable: " + error.getClass().getSimpleName());
            DiagnosticReporter.failure(POINT, error);
        }
    }

    private void updatePanel(ViewGroup panel) {
        WideMediaCard card = cardFor(panel);
        try {
            var config = settings.get();
            if (config.wideMedia()) {
                if (card == null) card = WideMediaCard.attach(panel, this::wideVisible, this::styleUnavailable);
                card.setStyle(config.mediaStyle(), config.mediaSystemBackground());
                if (waves != null) card.registerTrack(waves,panel);
            } else if (card != null) {
                card.close();
                card = null;
            }
            panels.put(panel, new WeakReference<>(card));
        } catch (RuntimeException | LinkageError error) {
            styleUnavailable(error);
        }
    }

    private void wideVisible() {
        if (sawWide) return;
        sawWide = true;
        module.log(Log.INFO, "ControlCenter", "Media 4x2 layout applied");
        POINT.observed();
        DiagnosticReporter.detail(POINT, DiagnosticPoint.State.ACTIVE, "4x2: visible");
    }

    private void styleUnavailable(Throwable error) {
        DiagnosticReporter.detail(POINT, DiagnosticPoint.State.PARTIAL, "4x2: native appearance");
        DiagnosticReporter.failure(POINT, error);
    }

    record Sizes(Object small, Object large) {}

    static final class Editor {
        private final Map<Object, Boolean> holders = new WeakHashMap<>();
        final Method edit, bind, editing, canResize, resize, data, valid, cols, rows, current;
        final Field personal, resizable;
        MediaPanelInflation inflation;
        Sizes sizes;

        Editor(Class<?> holder) throws ReflectiveOperationException {
            edit = holder.getDeclaredMethod("setEditMode", boolean.class);
            editing = method(holder, "isEditMode");
            data = method(holder, "getGridData");
            bind = holder.getDeclaredMethod("bindData", data.getReturnType());
            valid = method(data.getReturnType(), "getAllValidSize");
            resize = method(holder, "setEnableResize", boolean.class);
            canResize = method(holder, "getEnableResize");
            personal = field(holder, "isPersonalArea");
            resizable = field(holder, "realResizable");
            current = method(holder, "getCurrRealSize");
            cols = method(current.getReturnType(), "getColSpan");
            rows = method(current.getReturnType(), "getRowSpan");
            if (edit.getReturnType() != void.class || bind.getReturnType() != void.class
                    || resize.getReturnType() != void.class || canResize.getReturnType() != boolean.class
                    || editing.getReturnType() != boolean.class || personal.getType() != boolean.class
                    || resizable.getType() != boolean.class || !List.class.isAssignableFrom(valid.getReturnType())
                    || cols.getReturnType() != int.class || rows.getReturnType() != int.class)
                throw new NoSuchMethodException("QS media resize");
        }

        boolean update(Object holder, boolean enabled) {
            boolean owned = Boolean.TRUE.equals(holders.get(holder));
            boolean inEdit = (boolean) call(editing, holder);
            Sizes available = enabled && inEdit ? sizes(holder) : null;
            if (available != null && inflation != null && !inflation.ready(holder)) available = null;
            if (available != null) {
                sizes = available;
                if (!(boolean) call(canResize, holder)) {
                    call(resize, holder, true);
                    owned = true;
                }
            } else if (owned) {
                call(resize, holder, false);
                owned = false;
            }
            if (inEdit) holders.put(holder, owned);
            else holders.remove(holder);
            return available != null && (boolean) get(resizable, holder);
        }

        Sizes sizes(Object holder) {
            if (!(boolean) get(personal, holder)) return null;
            Object grid = call(data, holder);
            if (grid == null || !(call(valid, grid) instanceof List<?> all) || all.size() != 2) return null;
            Object small = null, large = null;
            for (Object size : all) {
                if (!current.getReturnType().isInstance(size) || (int) call(rows, size) != 2) return null;
                int width = (int) call(cols, size);
                if (width == 2) small = size;
                if (width == 4) large = size;
            }
            return small != null && large != null && all.contains(call(current, holder))
                    ? new Sizes(small, large) : null;
        }
    }

    // The upper editor stores half-width columns, but the animation host maps use real spans.
    // Only translate the lookup inside the media animator. Never change holder constants or the grid.
    private void installAnimation(ControlCenterModule module, ClassLoader loader, Class<?> holder)
            throws ReflectiveOperationException {
        Class<?> animation = Class.forName(QS + "animation.deform.MediaDeformationAnimationController", false, loader);
        Class<?> companion = Class.forName(holder.getName() + "$Companion", false, loader);
        Method small = companion.getDeclaredMethod("getDEFAULT_SIZE");
        Method large = companion.getDeclaredMethod("getBIGGER_SIZE");
        if (small.getReturnType() != editor.current.getReturnType() || large.getReturnType() != small.getReturnType())
            throw new NoSuchMethodException("media animation span");
        var targets = List.of(animation.getDeclaredMethod("createShareTransitionProperties", ViewGroup.class, Map.class),
                animation.getDeclaredMethod("calculateAnimationStartAndEndView", int.class,int.class,int.class,int.class),
                animation.getDeclaredMethod("squeezeOrStretch", int.class,int.class,int.class));
        Method valid = method(animation, "getAllValidSize");
        var scope = new ThreadLocal<Sizes>();
        var installed = new ArrayList<HookHandle>();
        try {
            for (Method getter : List.of(small, large)) {
                installed.add(module.hook(getter).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Sizes sizes = scope.get();
                    if (sizes == null) return chain.proceed();
                    return getter == small ? sizes.small : sizes.large;
                }));
            }
            for (Method target : targets) {
                installed.add(module.hook(target).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Sizes sizes = editor.sizes;
                    if (sizes == null || !settings.get().wideMedia() || scope.get() != null) return chain.proceed();
                    Object keys = target == targets.get(0) ? chain.getArg(1) : call(valid, chain.getThisObject());
                    if (!(keys instanceof Map<?,?> map) || !map.containsKey(sizes.small)) return chain.proceed();
                    scope.set(sizes);
                    try { return chain.proceed(); } finally { scope.remove(); }
                }));
                module.deoptimize(target);
            }
        } catch (RuntimeException | LinkageError error) {
            installed.forEach(HookHandle::unhook);
            throw error;
        }
    }
}
