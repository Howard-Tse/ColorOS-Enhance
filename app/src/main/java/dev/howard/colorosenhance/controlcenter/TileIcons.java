package dev.howard.colorosenhance.controlcenter;

import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;
import static dev.howard.colorosenhance.controlcenter.TilePanel.*;

/** Only the foreground input to the resizable QS icon is substituted. */
final class TileIcons {
    private static final DiagnosticPoint POINT = DiagnosticPoint.TILE_ICONS;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final dev.howard.colorosenhance.icons.TileSignalLevels levels =
            new dev.howard.colorosenhance.icons.TileSignalLevels(main,this::signalsChanged);
    private boolean visible;
    private final Executor worker = Executors.newSingleThreadExecutor();
    private final Class<?> tile, icon, root;
    private final Method setIcon, copy;
    private final Constructor<?> drawableIcon;
    private final TilePanel panel;
    private final String apk;
    private final WeakHashMap<View, Binding> bindings = new WeakHashMap<>();
    private final ArrayList<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private Map<String,TileArtwork> artwork = Map.of();
    private TileStyles styles = TileStyles.EMPTY;
    private String requested;
    private boolean enabled, degraded;
    private DiagnosticPoint.State reported;
    private int generation;

    private record Binding(String id, int span, TileArtwork.Frames frames, Object icon) {}

    static TileIcons install(ControlCenterModule module, ClassLoader loader) {
        try {
            var adapter = new TileIcons(module,loader);
            adapter.hook(module,loader);
            return adapter;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            DiagnosticReporter.report(POINT,DiagnosticPoint.State.UNSUPPORTED);
            return null;
        }
    }

    private TileIcons(ControlCenterModule module, ClassLoader loader) throws ReflectiveOperationException {
        apk = module.getModuleApplicationInfo().sourceDir;
        root = loader.loadClass(ROOT);
        tile = loader.loadClass(QS + "view.tile.OplusQSResizeableTileView");
        icon = loader.loadClass(QS + "view.tile.OplusQSIconView");
        var state = loader.loadClass("com.android.systemui.plugins.qs.QSTile$State");
        copy = method(state,"copy");
        setIcon = method(icon,"setIcon",state,boolean.class);
        drawableIcon = loader.loadClass("com.android.systemui.qs.tileimpl.QSTileImpl$DrawableIcon")
                .getDeclaredConstructor(Drawable.class);
        drawableIcon.setAccessible(true);
        if (setIcon.getReturnType()!=void.class || copy.getReturnType()!=state ||
                !View.class.isAssignableFrom(tile) || !View.class.isAssignableFrom(icon) ||
                !field(state,"icon").getType().isAssignableFrom(drawableIcon.getDeclaringClass()))
            throw new NoSuchMethodException("Tile icon");
        for (String key : new String[]{"state","spec","iconSupplier","disabledByPolicy","lottiePrefix","lottieSupport"})
            field(state,key);
        panel = new TilePanel(loader,worker,this);
    }

    private void hook(ControlCenterModule module, ClassLoader loader) throws ReflectiveOperationException {
        try {
            panel.observe(module,loader,hooks);
            hooks.add(module.hook(setIcon).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!enabled || styles.rules().isEmpty() || Looper.myLooper()!=Looper.getMainLooper()) return chain.proceed();
                var view = (View)chain.getThisObject();
                Object substitute = null;
                try { substitute = prepare(view,chain.getArg(0),(boolean)chain.getArg(1)); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { partial(); }
                if (substitute == null) {
                    bindings.remove(view);
                    return chain.proceed();
                }
                Object result = chain.proceed(new Object[]{substitute,chain.getArg(1)});
                active();
                return result;
            }));
            module.deoptimize(setIcon);
            report(DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            for (var h : hooks) h.unhook();
            throw failure;
        }
    }

    void configure(SharedPreferences preferences, boolean master) {
        String raw = null;
        try {
            if (master && preferences.getBoolean(TileStyles.ENABLED,false)) raw = preferences.getString(TileStyles.KEY,"1");
        } catch (RuntimeException invalid) { /* fall back to host */ }
        String next = raw;
        main.post(() -> update(next));
    }

    private void update(String raw) {
        if (java.util.Objects.equals(raw,requested) && (raw!=null || reported==DiagnosticPoint.State.NATIVE)) return;
        requested = raw;
        int revision = ++generation;
        degraded = false;
        enabled = raw != null;
        panel.enable(enabled);
        if (!enabled) {
            styles = TileStyles.EMPTY;
            artwork = Map.of();
            panel.refresh();
            bindings.clear();
            report(DiagnosticPoint.State.NATIVE);
            return;
        }
        report(DiagnosticPoint.State.WAITING);
        var previous = artwork;
        worker.execute(() -> {
            var images = new HashMap<String,TileArtwork>();
            TileStyles decoded;
            boolean incomplete = false;
            try {
                decoded = TileStyles.parse(raw);
                for (var style : decoded.rules().values()) {
                    for (var source : new String[]{style.idle(), style.active()}) {
                        if (source.isEmpty() || images.containsKey(source)) continue;
                        try {
                            TileArtwork art = previous.get(source);
                            images.put(source, art != null ? art : TileArtwork.load(apk,source));
                        } catch (IOException | RuntimeException | LinkageError badImage) { incomplete = true; }
                    }
                }
            } catch (RuntimeException | LinkageError invalid) {
                decoded = TileStyles.EMPTY;
                incomplete = true;
            }
            final var ready = decoded;
            final boolean partial = incomplete;
            main.post(() -> {
                if (revision != generation) return;
                styles = ready;
                artwork = images;
                if (partial) partial();
                panel.changed();
                panel.refresh();
            });
        });
    }

    void hide() {
        if (!visible) return;
        visible = false;
        for (var binding : bindings.values()) binding.frames.stop();
        try { levels.stop(); } catch (RuntimeException | LinkageError ignored) { partial(); }
    }

    void show(View view, Map<String,TileInventory.Entry> rows) {
        visible = enabled;
        try {
            if (visible && (usesLevel(rows.get("wifi"),TileGlyph.WiFi) ||
                    usesLevel(rows.get("cell"),TileGlyph.CellularData))) levels.start(view.getContext());
            else levels.stop();
        } catch (RuntimeException | LinkageError unavailable) { partial(); }
    }

    private boolean usesLevel(TileInventory.Entry entry, TileGlyph glyph) {
        if (entry == null) return false;
        var style = styles.resolve(entry.spec(),entry.span());
        return glyph.name().equals(style.source(true)) || glyph.name().equals(style.source(false));
    }

    private void signalsChanged() {
        if (!enabled || !visible) return;
        for (View host : new ArrayList<>(bindings.keySet())) {
            Binding binding = bindings.get(host);
            if (binding == null || !("wifi".equals(binding.id) || "cell".equals(binding.id))) continue;
            for (ViewParent p = host.getParent(); p instanceof View v; p = v.getParent()) {
                if (tile.isInstance(v)) { refresh(v); break; }
            }
        }
    }

    private Object prepare(View view, Object state, boolean animate) throws ReflectiveOperationException {
        if (state == null) return null;
        String id = (String)read(state,"spec");
        int status = (int)read(state,"state");
        if (!TileStyles.validSpec(id) || !panel.accepts(id) || (boolean)read(state,"disabledByPolicy")
                || (status!=Tile.STATE_UNAVAILABLE && status!=Tile.STATE_INACTIVE && status!=Tile.STATE_ACTIVE)) return null;
        View owner = null;
        ViewParent parent = view.getParent();
        while (parent instanceof View v && !root.isInstance(v)) {
            if (tile.isInstance(v)) owner = v;
            parent = v.getParent();
        }
        if (owner == null || !root.isInstance(parent) || ask(owner,"getIcon") != view) return null;
        int span = span(ask(owner,"getTileViewSize"));
        if (TileInventory.bit(span)==0) return null;
        TileStyles.Style style = styles.resolve(id,span);
        var art = artwork.get(style.source(status==Tile.STATE_ACTIVE));
        if (art == null) return null;
        Object duplicate = call(copy,state);
        if (duplicate==null || duplicate==state || !id.equals(read(duplicate,"spec"))
                || (int)read(duplicate,"state")!=status) { partial(); return null; }
        boolean motion = visible && style.motion() && ValueAnimator.areAnimatorsEnabled()
                && !(boolean)read(owner,"isEditMode");
        var face = art.tileFace(id,style,status,view.getResources().getConfiguration().isNightModeActive(),
                levels.level(id),motion);
        Binding last = bindings.get(view);
        boolean same = last != null && last.id.equals(id) && last.span==span;
        // Signal callbacks refresh with setIcon(...,false). Only switch animations follow that flag.
        boolean play = same && motion && view.isShown()
                && (animate || last.frames.face.status() == status);
        var frames = TileArtwork.Frames.update(face, same ? last.frames : null, play);
        if (!same || frames != last.frames) {
            Object value = drawableIcon.newInstance(frames.newDrawable());
            last = new Binding(id,span,frames,value);
        }
        Class<?> type = duplicate.getClass();
        put(field(type,"icon"),duplicate,last.icon);
        put(field(type,"iconSupplier"),duplicate,null);
        put(field(type,"lottiePrefix"),duplicate,null);
        put(field(type,"lottieSupport"),duplicate,0);
        bindings.put(view,last);
        return duplicate;
    }

    void refresh(View v) {
        if (!bindings.isEmpty() || !styles.rules().isEmpty()) refresh(v,null);
    }

    void refresh(View v, Map<String,TileInventory.Entry> inventory) {
        if (tile.isInstance(v)) {
            try {
                Object host = ask(v,"getIcon"), state = ask(v,"getTileState");
                if (state == null || !icon.isInstance(host)) return;
                String spec = (String)read(state,"spec");
                if (bindings.containsKey(host) || !styles.rules().isEmpty() && TileStyles.validSpec(spec)
                        && styles.configured(spec) && panel.accepts(spec)) {
                    call(setIcon,host,state,false);
                    if (!enabled || styles.rules().isEmpty()) bindings.remove(host);
                }
                // Free editing can resize a bound view without changing its grid model.
                if (inventory != null && v.getVisibility() == View.VISIBLE) {
                    var row = inventory.get(spec);
                    if (row != null) inventory.put(spec,row.withRenderedSpan(span(ask(v,"getTileViewSize"))));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { partial(); }
        } else if (v instanceof ViewGroup g) {
            for (int i=0; i<g.getChildCount(); i++) refresh(g.getChildAt(i),inventory);
        }
    }

    void partial() { degraded = true; report(DiagnosticPoint.State.PARTIAL); }
    void active() { if (!degraded && enabled) report(DiagnosticPoint.State.ACTIVE); }
    private void report(DiagnosticPoint.State value) {
        if (reported != value) { reported = value; DiagnosticReporter.report(POINT,value); }
    }
}
