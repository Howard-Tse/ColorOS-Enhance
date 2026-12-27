package dev.howard.colorosenhance.controlcenter;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.UserManager;
import android.view.View;
import dev.howard.colorosenhance.BuildConfig;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Collect the committed model, including pages whose holders have never been attached. */
final class TilePanel {
    static final String QS = "com.oplus.systemui.plugins.qs.customize.";
    private static final Uri URI = Uri.parse("content://" + BuildConfig.PUBLIC_APPLICATION_ID + ".free_tiles");
    private static final int USER = Process.myUid() / 100000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Class<?> model;
    private final Method currentUser;
    private final Executor io;
    private final TileIcons icons;
    private WeakReference<Object> root = new WeakReference<>(null);
    private final Runnable update = this::collect;
    private Map<String,Object> tiles = Map.of();
    private final TileVisibility visibility;
    private boolean enabled;
    private int retries;
    private String published;

    TilePanel(ClassLoader loader, Executor io, TileIcons icons) throws ReflectiveOperationException {
        model = loader.loadClass(QS + "view.viewholder.TileViewModel");
        currentUser = method(ActivityManager.class, "getCurrentUser");
        this.io = io;
        this.icons = icons;
        visibility = new TileVisibility(this::schedule,icons::hide);
    }

    void observe(ControlCenterModule module, ClassLoader loader, List<XposedInterface.HookHandle> hooks)
            throws ReflectiveOperationException {
        var component = loader.loadClass(COMPONENT);
        var mode = XposedInterface.ExceptionMode.PROTECTIVE;
        for (Method event : List.of(method(component, "onViewAttached"),
                method(component, "updatePanelExpanded", boolean.class))) {
            hooks.add(module.hook(event).setExceptionMode(mode).intercept(chain -> {
                Object result = chain.proceed();
                Object owner = chain.getThisObject();
                if (root.get() != owner || event.getParameterCount() == 0) {
                    visibility.clear();
                    root = new WeakReference<>(owner);
                    schedule();
                } else if (enabled) {
                    // updatePanelExpanded(false) also runs at full expansion on both OS versions.
                    // Its argument is a hint. Read the visibility set by the original method.
                    visibility.sync();
                }
                return result;
            }));
        }
        var holder = loader.loadClass(QS + "view.viewholder.EditableTileViewHolder");
        var grid = loader.loadClass("com.oplusos.systemui.common.viewholder.GridData");
        hooks.add(module.hook(method(holder,"bindData",grid)).setExceptionMode(mode).intercept(chain -> {
            Object result = chain.proceed();
            schedule();
            return result;
        }));
    }

    void enable(boolean on) {
        enabled = on;
        if (on) schedule();
        else {
            visibility.clear();
            icons.hide();
            main.removeCallbacks(update);
            tiles = Map.of();
            published = null;
        }
    }

    private void schedule() {
        if (!enabled) return;
        retries = 0;
        main.removeCallbacks(update);
        main.postDelayed(update,120);
    }

    static Object read(Object host, String name) throws ReflectiveOperationException {
        return get(field(host.getClass(),name), host);
    }

    static Object ask(Object host, String name) throws ReflectiveOperationException {
        return call(method(host.getClass(),name),host);
    }

    static int span(Object size) throws ReflectiveOperationException {
        return FreeTileSizes.code((int)ask(size,"getColSpan"),(int)ask(size,"getRowSpan"));
    }

    private boolean sameUser() { return (int)call(currentUser,null) == USER; }

    boolean accepts(String spec) throws ReflectiveOperationException {
        Object tile = tiles.get(spec);
        return tile != null && (int)read(tile,"mUserId") == USER;
    }

    private void retry() {
        if (++retries <= 4) main.postDelayed(update,350L*retries);
    }

    private void collect() {
        Object owner = root.get();
        if (!enabled || owner == null) return;
        try {
            View view = (View)read(owner,"mView");
            visibility.watch(view);
            if (!view.isAttachedToWindow()) { icons.hide(); return; }
            if (!sameUser()) {
                icons.hide();
                tiles = Map.of();
                icons.refresh(view);
                return;
            }
            if ((boolean)read(owner,"isEditMode")) { icons.hide(); return; }
            Object vm = read(read(owner,"qsOtherTilesComponent"),"editViewModel");
            Object state = ask(ask(vm,"getUiStateFlow"),"getValue");
            if (state == null || !(QS + "viewmodel.TileEditState$Normal").equals(state.getClass().getName())
                    || (boolean)read(state,"isEditMode")) { retry(); return; }
            var live = new LinkedHashMap<String,Object>();
            var rows = new LinkedHashMap<String,TileInventory.Entry>();
            for (boolean personal : new boolean[]{true,false}) {
                for (Object grid : (List<?>)ask(state,personal ? "getAllPersonalTiles" : "getOtherAddedTiles")) {
                    try {
                        Object data = ask(grid,"getData");
                        if (!model.isInstance(data)) continue;
                        Object tile = ask(data,"getQsTile");
                        if (tile == null || (int)read(tile,"mUserId") != USER) continue;
                        String id = (String)ask(tile,"getTileSpec");
                        if (!TileStyles.validSpec(id) || !id.equals(ask(data,"getSpec")) || live.containsKey(id)) continue;
                        Object shape = ask(grid,"getSize");
                        int size = TileInventory.gridSpan((int)ask(shape,"getColSpan"),(int)ask(shape,"getRowSpan"),personal);
                        int sizes = TileInventory.bit(size);
                        if (sizes == 0) continue;
                        for (Object option : (List<?>)ask(grid,"getAllValidSize"))
                            sizes |= TileInventory.bit(span(option));
                        rows.put(id,new TileInventory.Entry(id,size,sizes,personal));
                        live.put(id,tile);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                        icons.partial();
                    }
                }
            }
            if (rows.isEmpty()) { retry(); return; }
            tiles = live;
            if (visibility.sync()) icons.show(view,rows);
            else icons.hide();
            icons.refresh(view,rows);
            String raw = rows.values().stream().map(TileInventory.Entry::encode)
                    .collect(java.util.stream.Collectors.joining("\n"));
            Context app = view.getContext().getApplicationContext();
            if (app != null && !raw.equals(published)) io.execute(() -> publish(app,raw));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            icons.partial();
        }
    }

    private void publish(Context app, String raw) {
        try {
            if (!sameUser() || !app.getSystemService(UserManager.class).isUserUnlocked()) return;
            var reply = app.getContentResolver().call(URI,TileInventory.METHOD,raw,null);
            if (reply != null && reply.getBoolean("accepted")) {
                main.post(() -> {
                    if (enabled) { published = raw; icons.active(); }
                });
            } else main.post(icons::partial);
        } catch (RuntimeException | LinkageError failure) { main.post(icons::partial); }
    }

    void changed() { schedule(); }

    void refresh() {
        Object owner = root.get();
        if (owner == null) return;
        try { icons.refresh((View)read(owner,"mView")); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { icons.partial(); }
    }
}
