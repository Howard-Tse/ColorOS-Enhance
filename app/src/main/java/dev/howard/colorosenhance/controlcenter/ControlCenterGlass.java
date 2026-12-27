package dev.howard.colorosenhance.controlcenter;

import android.app.KeyguardManager;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;
import static dev.howard.colorosenhance.controlcenter.GlassOptics.Circle;

/** Opt-in material for a live free-edit grid. Only registered native drawables are decorated. */
final class ControlCenterGlass {
    static final DiagnosticPoint POINT=DiagnosticPoint.CONTROL_CENTER_GLASS;
    private static volatile ControlCenterGlass instance;
    private final ControlCenterModule module;
    private final ClassLoader loader;
    private final FreeTileSliderApi sliders;
    private GlassMaterials materials;
    private boolean attempted,opened,blocked;
    private volatile boolean degraded;

    // The OEM can record blur layers off the main thread. Publish immutable snapshots.
    private record Mapping(Grid grid,Circle output,IdentityHashMap<Drawable,GlassSurface> layers,PanelState plate) {}
    private volatile Mapping current;
    private volatile IdentityHashMap<Drawable,GlassSurface> expanded=new IdentityHashMap<>();
    private FreeTileGrid bound;
    private ArrayList<Tile> tiles=new ArrayList<>();
    private int attempts;
    private boolean pending;
    private long lastTry;

    ControlCenterGlass(ControlCenterModule module,ClassLoader loader,FreeTileSliderApi sliders) {
        this.module=module;
        this.loader=loader;
        this.sliders=sliders;
    }

    void configure(boolean requested) {
        if (!requested) {
            if (instance==this) {
                instance=null;
                opened=false;
                reset();
                DiagnosticReporter.report(POINT,DiagnosticPoint.State.NATIVE);
            }
            return;
        }
        if (instance==this) return;
        if (!attempted) {
            attempted=true;
            if (Build.VERSION.SDK_INT==37) try {
                var adapter=new GlassMaterials(loader);
                module.deoptimize(adapter.content);
                module.ensureBlurDraw(adapter.draw,true);
                materials=adapter;
                try { observeDetails(); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError e) { degraded=true; }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                DiagnosticReporter.failure(POINT,e);
            }
        }
        if (materials==null) {
            DiagnosticReporter.report(POINT,DiagnosticPoint.State.UNSUPPORTED);
            return;
        }
        instance=this;
        DiagnosticReporter.report(POINT,degraded?DiagnosticPoint.State.PARTIAL:DiagnosticPoint.State.INSTALLED);
    }

    static void partial() {
        var p=instance;
        if (p==null || p.degraded) return;
        p.degraded=true;
        DiagnosticReporter.report(POINT,DiagnosticPoint.State.PARTIAL);
    }

    static boolean active() { return output()!=null; }

    static Circle output() {
        var p=instance;
        var map=p==null?null:p.current;
        return map==null?null:map.output;
    }

    static void panel(float fraction,boolean tracking) {
        var p=instance;
        if (p==null || Looper.myLooper()!=Looper.getMainLooper()) return;
        if (!p.opened && fraction>.001f && (tracking || fraction>.06f)) {
            p.opened=true;
            p.blocked=false;
        } else if (p.opened && fraction<=.0001f && !tracking) {
            p.opened=false;
            p.reset();
        }
    }

    static void attach(FreeTileGrid grid) {
        var p=instance;
        if (p==null || !p.opened || p.blocked) return;
        try {
            if (grid==null || grid.items.isEmpty()) {
                if (p.current!=null) p.reset();
            } else p.bind(grid);
        } catch (RuntimeException | LinkageError e) {
            p.blocked=true;
            p.reset();
            partial();
        }
    }

    private synchronized void reset() {
        current=null;
        expanded=new IdentityHashMap<>();
        bound=null;
        attempts=0;
        for (var tile:tiles) tile.refresh(materials);
        tiles.clear();
    }

    private static final class Tile {
        final View view;
        final Drawable background,source;
        final GlassSurface surface;
        boolean showing;

        Tile(View view,Drawable source,GlassSurface surface) {
            this.view=view;
            this.source=source;
            this.surface=surface;
            background=view.getBackground();
            showing=view.getVisibility()==View.VISIBLE;
        }

        void refresh(GlassMaterials materials) {
            materials.flush(source);
            view.invalidate();
        }
    }

    private boolean changed() {
        for (int i=0;i<tiles.size();i++) {
            var tile=tiles.get(i);
            if (tile.view.getBackground()!=tile.background) return true;
            if (tile.surface==ROUND) continue;
            boolean visible=tile.view.isAttachedToWindow() && tile.view.getVisibility()==View.VISIBLE;
            if (visible!=tile.showing) {
                tile.showing=visible;
                if (visible) {
                    tile.refresh(materials);
                    return true;
                }
            }
        }
        return pending && attempts<6 && SystemClock.uptimeMillis()-lastTry>=200;
    }

    private void bind(FreeTileGrid g) {
        var root=g.items.get(0).owner();
        // Resources may have rotated before pre-draw replaces the grid.
        if (!Grid.accepts(g,root.getResources().getConfiguration().orientation)) {
            if (current!=null) reset();
            return;
        }
        if (bound==g && !changed()) {
            current.plate.sync(materials);
            return;
        }
        Grid size=Grid.from(g.innerSide,g.cell);
        if (size==null) {
            if (current!=null) reset();
            return;
        }
        if (bound!=g) {
            if (bound!=null && !Grid.sharesPanel(bound,g)) reset();
            KeyguardManager k=root.getContext().getSystemService(KeyguardManager.class);
            if (k==null || k.isKeyguardLocked() || k.isDeviceLocked()) {
                blocked=true;
                reset();
                return;
            }
        }
        pending=false;
        var old=current;
        var next=new Bindings(old==null ? null : old.plate);
        next.collect(g,root);
        // A shared transition may keep drawing the previous layer after a grid rebind.
        // Keep it until collapse, with a bounded cache for repeated detail visits.
        var layers=next.layers;
        if (old!=null && old.layers.size()<256) old.layers.forEach(layers::putIfAbsent);
        if (old!=null && next.states.inherit(old.plate,layers)) next.output=old.output;
        // A blur worker can start recording as soon as the mapping is visible.
        // Publish with the initial active states and member circles already bound.
        next.states.sync(materials);
        current=new Mapping(size,next.output,layers,next.states);
        for (var t:tiles) if (!next.sources.containsKey(t.source)) materials.flush(t.source);
        for (var t:next.list) if (old==null || old.layers.get(t.source)!=t.surface
                || (t.surface==MEDIA && !old.output.equals(next.output))) t.refresh(materials);
        tiles=next.list;
        bound=g;
        lastTry=SystemClock.uptimeMillis();
        attempts++;
    }

    private final class Bindings {
        private final IdentityHashMap<Drawable,GlassSurface> layers=new IdentityHashMap<>();
        private final IdentityHashMap<Drawable,Tile> sources=new IdentityHashMap<>();
        private final ArrayList<Tile> list=new ArrayList<>();
        private Circle output=Circle.EMPTY;
        private final PanelState states=new PanelState();
        private final PanelState prior;

        Bindings(PanelState prior) { this.prior=prior; }

        void add(View view,Drawable raw,GlassSurface surface) {
            if (view==null || !view.isAttachedToWindow()) return;
            try {
                Drawable layer=materials.inner(raw,0);
                Drawable src=materials.source(layer);
                if (src==null) { pending=true;return; }
                if (sources.containsKey(src)) return;
                var tile=new Tile(view,src,surface);
                list.add(tile);
                sources.put(src,tile);
                layers.put(src,surface);
                layers.put(layer,surface);
                states.add(view,raw,layer,src,surface,prior);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { partial(); }
        }

        void child(View frame,String id,GlassSurface surface) {
            if (frame==null) return;
            View v=FreeTileRow.find(frame,id);
            if (v!=null) add(v,v.getBackground(),surface);
        }

        void bar(View pair,String id) {
            if (pair==null || sliders==null) return;
            View host=FreeTileRow.find(pair,id);
            View seek=host==null?null:FreeTileRow.find(host,"vertical_seekbar");
            if (seek==null) return;
            add(seek,sliders.material(seek,false),SLIDER);
            add(seek,sliders.material(seek,true),SLIDER);
        }

        void collect(FreeTileGrid g,View root) {
            for (int i=0;i<26 && !named(root,"OplusQSRootView") && root.getParent() instanceof View p;i++) root=p;
            if (named(root,"OplusQSRootView")) {
                child(root,"qs_edit_button",ROUND);
                child(root,"quicksettings_settings_button_icon",ROUND);
            }
            bar(g.pair,"brightness_slider");
            bar(g.pair,"qs_volume_slider_layout");
            for (var h:g.hosts.items) {
                if (h==g.hosts.sliders || h.tile.id().equals(g.sliderId)) continue;
                if (h.group()) {
                    states.begin();
                    View bg=null;
                    for (int s=0;s<h.size();s++) if (h.index(s)>=0) {
                        var frame=g.memberFrame(h.index(s));
                        states.row(s,frame);
                        if (bg==null) bg=FreeTileRow.surface(frame);
                        child(frame,"oplus_qs_tile_icon_bg",ROUND);
                    }
                    if (bg==null) pending=true;
                    else add(bg,bg.getBackground(),GROUP);
                    states.end();
                    continue;
                }
                int index=h.index(0);
                if (index<0) continue;
                View frame=g.items.get(index).view();
                int dim=h.tile.width()*10+h.tile.height();
                if ((g.card==null || index!=g.card.index()) && (dim==11 || dim==21 || dim==22)) {
                    View bg=background(frame);
                    if (bg!=null) add(bg,bg.getBackground(),dim==11?ROUND:dim==21?TILE:CARD);
                    else if (dim!=22) pending=true;
                }
                if (h.tile.width()<2) continue;
                View media=FreeTileRow.find(frame,"oplus_qs_media_panel");
                if (media!=null) {
                    output=disk(media);
                    child(media,"bg",MEDIA);
                    continue;
                }
                child(frame,"indicator_view",ROUND);
                child(frame,"oplus_qs_tile_icon_bg",ROUND);
                child(frame,"rectangleCoLayout",DEVICE);
                child(frame,"square_device_constraintlayout",ROUND);
                child(frame,"square_entrance_constraintLayout",ROUND);
            }
        }
    }

    private static Circle disk(View media) {
        View v=FreeTileRow.find(media,"oplus_media_output_switch_btn");
        if (v==null || v.getVisibility()!=View.VISIBLE || !(v.getForeground() instanceof MediaSymbols.Symbol))
            return Circle.EMPTY;
        float r=Math.min(v.getWidth(),v.getHeight())*.48f;
        return r<4?Circle.EMPTY:new Circle(v.getX()+v.getWidth()*.5f,v.getY()+v.getHeight()*.5f,r);
    }

    private static View background(View v) {
        if (v==null || v.getVisibility()==View.GONE) return null;
        if (named(v.getBackground(),"TileTransitionDrawable")) return v;
        if (v instanceof ViewGroup p) for (int i=0;i<p.getChildCount();i++) {
            View hit=background(p.getChildAt(i));
            if (hit!=null) return hit;
        }
        return null;
    }

    private static boolean named(Object obj,String name) {
        return obj!=null && name.equals(obj.getClass().getSimpleName());
    }

    private static String id(View v) {
        if (v.getId()!=View.NO_ID) try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (android.content.res.Resources.NotFoundException ignored) { }
        return "";
    }

    Object draw(XposedInterface.Chain chain) throws Throwable {
        Mapping map=current;
        if (instance!=this || map==null) return chain.proceed();
        Drawable d=(Drawable)chain.getThisObject();
        // A layout rebind can race resolution on the recording thread.
        for (int pass=0;pass<2 && map!=null && instance==this;pass++) {
            GlassSurface surface=map.layers.get(d);
            if (surface==null) try { surface=resolve(map,d); }
            catch (RuntimeException | LinkageError e) { partial(); }
            if (map==current) {
                if (surface==null) break;
                return materials.draw(chain,d,surface,map.grid,map.output,map.plate);
            }
            map=current;
        }
        return chain.proceed();
    }

    // Details can create fresh proxies after the grid has been hidden.
    private synchronized GlassSurface publish(Drawable d,GlassSurface surface) {
        var old=expanded;
        if (current==null || d==null || old.get(d)==surface) return surface;
        var next=old.size()>=128?new IdentityHashMap<Drawable,GlassSurface>():new IdentityHashMap<>(old);
        next.put(d,surface);
        expanded=next;
        return surface;
    }

    private GlassSurface resolve(Mapping map,Drawable current) {
        var registry=expanded;
        var surface=registry.get(current);
        if (surface!=null) return surface;
        Object link=current.getCallback();
        boolean wrapper=false,media=false,transition=false;
        for (int i=0;i<8 && link instanceof Drawable layer;i++) {
            surface=map.layers.get(layer);
            if (surface!=null) return surface;
            surface=registry.get(layer);
            if (surface!=null) return publish(current,surface);
            String type=layer.getClass().getSimpleName();
            wrapper|=type.equals("TileDrawableWrapper");
            media|=type.equals("LightStyleStrokeDrawable");
            transition|=type.equals("TileTransitionDrawable");
            link=layer.getCallback();
        }
        if (!(link instanceof View v) || transition || !(wrapper || media)) return null;
        String name=id(v);
        if (wrapper && name.equals("detail_container") && named(v,"MaxHeightAndWidthLinearLayout"))
            return publish(current,DETAIL);
        if (wrapper && name.equals("iv_tile_bg") && named(v,"ImageView"))
            return publish(current,ROUND);
        if (media && name.equals("root_layout") && named(v,"RelativeLayout"))
            return publish(current,SHEET);
        return null;
    }

    private void observeDetails() throws ReflectiveOperationException {
        Class<?> factory=loader.loadClass("com.oplus.systemui.qs.detail.utils.QsDetailBackgroundUtils");
        boolean found=false;
        for (var method:factory.getDeclaredMethods()) if (method.getName().equals("provideBlurBackground")
                && method.getParameterCount()>0 && method.getParameterTypes()[0]==View.class
                && Drawable.class.isAssignableFrom(method.getReturnType())) {
            module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if (current!=null && chain.getArg(0) instanceof View view && result instanceof Drawable d) try {
                    var surface="flashlight_card".equals(id(view))?DETAIL:SHEET;
                    publish(d,surface);
                    Drawable layer=materials.inner(d,0);
                    publish(layer,surface);
                    publish(materials.source(layer),surface);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { partial(); }
                return result;
            });
            found=true;
        }
        if (!found) degraded=true;
    }

    static void track(View seek) {
        var p=instance;
        if (p==null || p.current==null || p.sliders==null) return;
        try {
            p.trackLayer(p.sliders.material(seek,false));
            p.trackLayer(p.sliders.material(seek,true));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { partial(); }
    }

    private void trackLayer(Drawable layer) throws ReflectiveOperationException {
        if (layer==null || expanded.containsKey(layer)) return;
        publish(layer,DETAIL_SLIDER);
        Drawable source=materials.source(layer);
        if (source!=null) {
            publish(source,DETAIL_SLIDER);
            materials.flush(source);
        }
    }
}
