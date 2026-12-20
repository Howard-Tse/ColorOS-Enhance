package dev.lsposed.fluidcloud;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import org.json.JSONObject;

/** Only exact OEM voice-print assets inside a capsule; never app icons or card controls. */
final class NativeMediaWave implements AutoCloseable {
    private final MediaWaveFeature feature;
    private final HookEntry module;
    private final Method json, image, completed, draw, pause;
    private final Class<?> lottieViewType;
    private final Field lottie;
    private final Set<View> roots=Collections.newSetFromMap(new WeakHashMap<>());
    private final MediaWaveTail tail;
    private final MediaWaveVisibilityWake visibilityWake;
    private final Method composition,cacheGet;
    private final Object cache;
    private final ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
    private XposedInterface.HookHandle drawHook;
    private final WeakHashMap<ImageView,String> models=new WeakHashMap<>();
    private final WeakHashMap<ImageView,MediaWaveViewWidth> widths = new WeakHashMap<>();
    private final WeakHashMap<ImageView,NativeMediaWaveIdentity.Presentation> presentations = new WeakHashMap<>();
    private final WeakHashMap<View,WeakReference<ImageView>> covers = new WeakHashMap<>();
    private final WeakHashMap<Resources,Map<String,MediaWaveStyle>> assets=new WeakHashMap<>();
    private final IdentityHashMap<Drawable,Binding> active=new IdentityHashMap<>();
    private final WeakHashMap<Drawable,Boolean> traced=new WeakHashMap<>();
    private final Set<Drawable> probedDrawables = Collections.newSetFromMap(new WeakHashMap<>());
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean enabled,bootstrapDirty=true;
    NativeMediaWave(HookEntry module,View root,ClassLoader loader,MediaWaveFeature feature)throws ReflectiveOperationException{
        this.module=module;this.feature=feature;
        roots.add(root);
        tail=new MediaWaveTail(root,this::restoreView);
        visibilityWake=new MediaWaveVisibilityWake(this::observedViews,feature::awaitingVisibility,this::canWake,feature::changed);
        Class<?> view=Reflect.type(loader,"com.oplus.systemui.plugins.shared.template.component.view.CustomLottieView");
        if(!ImageView.class.isAssignableFrom(view))throw new NoSuchMethodException("Unknown voice-print view");
        lottieViewType = view;
        Class<?> base=view.getSuperclass();Method found=jsonLoader(base);Field field=null;
        for(Field candidate:base.getDeclaredFields())if(Drawable.class.isAssignableFrom(candidate.getType()) && Animatable.class.isAssignableFrom(candidate.getType())){
            if(field!=null)throw new NoSuchFieldException("Ambiguous Lottie drawable");field=candidate;
        }
        if(field==null)throw new NoSuchMethodException("Unsupported Lottie contract");
        json=found;json.setAccessible(true);lottie=field;lottie.setAccessible(true);
        image=Reflect.method(view,"setImageDrawable",void.class,Drawable.class);
        draw=Reflect.method(lottie.getType(),"draw",void.class,Canvas.class);
        pause=Reflect.method(lottie.getType(),lottie.getType().getName().equals("com.airbnb.lottie.b")?"j":"pauseAnimation",void.class);
        if(draw.getDeclaringClass().getName().startsWith("android."))throw new NoSuchMethodException("Framework draw hooks are forbidden");
        composition=base.getMethod("getComposition");
        Method loaded;
        try{loaded=Reflect.method(base,"setComposition",void.class,composition.getReturnType());}
        catch(NoSuchMethodException missing){loaded=null;}
        completed=loaded;
        Object foundCache=null;Method foundGet=null;
        try{
            Class<?> type;
            if(base.getName().equals("com.airbnb.lottie.a")){
                type=PluginClasses.of(view).unique("com.oplus.systemui.plugins.r8.",candidate->{
                    if(!PluginClasses.has(candidate,composition.getReturnType(),String.class))return false;
                    try{
                        Reflect.uniqueField(candidate,f->java.lang.reflect.Modifier.isStatic(f.getModifiers())&&f.getType()==candidate);
                        return true;
                    }catch(NoSuchFieldException missing){return false;}
                });
            }else type=Reflect.type(loader,"com.airbnb.lottie.model.LottieCompositionCache");
            if(base.getName().equals("com.airbnb.lottie.a"))foundCache=Reflect.get(Reflect.uniqueField(type,
                    f->java.lang.reflect.Modifier.isStatic(f.getModifiers())&&f.getType()==type),null);
            else foundCache=Reflect.call(Reflect.method(type,"getInstance",type),null);
            foundGet=Reflect.signature(type,composition.getReturnType(),String.class);
        }catch(ReflectiveOperationException missing){/* Future model loads remain observable without the cache. */}
        cache=foundCache;cacheGet=foundGet;
    }
    static Method jsonLoader(Class<?> base) throws NoSuchMethodException {
        // Named SystemUI Lottie also has setAnimationFromUrl(String, String).
        // On the obfuscated plugin builds only one instance method has this descriptor.
        boolean obfuscated = base.getName().equals("com.airbnb.lottie.a");
        return Reflect.uniqueMethod(base, method -> !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                && (obfuscated || method.getName().equals("setAnimationFromJson"))
                && method.getReturnType() == void.class
                && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class, String.class}));
    }
    void install(){
        try{
            hooks.add(module.hook(json).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                if (!(chain.getThisObject() instanceof ImageView view) || !lottieViewType.isInstance(view)) return chain.proceed();
                boolean previous = models.containsKey(view);
                String value = (String) chain.getArg(0);
                boolean wave = value != null && value.length() <= 262144 && assetStyle(view, value) != null;
                if (wave) {
                    models.put(view, value);
                    rememberRoot(view);
                    // The native size animator can measure before asynchronous Lottie loading finishes.
                    prepareWidth(view);
                } else if (previous) {
                    forgetModel(view);
                }
                Object result = chain.proceed();
                if (enabled && (previous || wave)) feature.changed();
                return result;
            }));
            hooks.add(module.hook(image).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if (chain.getThisObject() instanceof ImageView view && lottieViewType.isInstance(view)) {
                    Drawable current = view.getDrawable();
                    // The native binder temporarily clears the image while loading the next wave.
                    if (current != null && current != Reflect.get(lottie, view)) {
                        if (models.containsKey(view)) {
                            forgetModel(view);
                            if (enabled) feature.changed();
                        }
                    } else loaded(view);
                }
                return result;
            }));
            if(completed!=null)hooks.add(module.hook(completed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if(chain.getThisObject() instanceof ImageView view && lottieViewType.isInstance(view))loaded(view);
                return result;
            }));
            installWidthRebind();
            installWidthMeasurement();
        }catch(RuntimeException|LinkageError failure){close();throw failure;}
    }

    private void installWidthRebind() {
        ClassLoader loader = lottieViewType.getClassLoader();
        String template = "com.oplus.systemui.plugins.shared.template.component.";
        try {
            Class<?> capsule = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
            boolean flat = CapsulePluginContract.flattened(capsule);
            String r8 = CapsulePluginContract.FLATTENED;
            Class<?> binder = Reflect.type(loader, flat ? r8 + "m11" : template + "module.p");
            boolean original = ColorOs16Plugin.originalCapsule(capsule);
            Class<?> model = Reflect.type(loader, original ? "y6.c0" : flat ? r8 + "f11" : template + "model.L");
            Field target = Reflect.uniqueField(binder, field -> field.getType() == lottieViewType
                    && !java.lang.reflect.Modifier.isStatic(field.getModifiers()));
            Method rebind = Reflect.method(binder, original ? "m" : "p", void.class, model);
            NativeMediaWaveIdentity identity = installIdentity(loader, model);
            // This binder rewrites the image's stock width before the template measures
            // the capsule again. Reapply the owned width in the same binding pass.
            hooks.add(module.hook(rebind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (Reflect.get(target, chain.getThisObject()) instanceof ImageView view) {
                    var presentation = identity == null ? null : identity.presentation(chain.getArg(0));
                    if (presentation != null) {
                        var before = presentations.put(view, presentation);
                        rememberCover(view, presentation);
                        if (before == null || !presentation.player().equals(before.player())) {
                            restoreView(view);
                        }
                        if (enabled && (before == null || before.cover() != presentation.cover()
                                || !before.player().equals(presentation.player()))) invalidate();
                    } else if (identity != null && presentations.remove(view) != null) {
                        restoreView(view);
                        if (enabled) invalidate();
                    }
                    if (enabled && (presentation != null || models.containsKey(view))) {
                        prepareWidth(view);
                        feature.changed();
                    }
                }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Exact JSON loading and capsule measurement also cover alternate binders.
        }
    }
    private NativeMediaWaveIdentity installIdentity(ClassLoader loader, Class<?> model) {
        try {
            var identity = new NativeMediaWaveIdentity(loader, model);
            hooks.add(module.hook(identity.parse).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (chain.getArg(1) instanceof Map<?, ?> data) identity.parsed(result, data);
                        return result;
                    }));
            return identity;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Unmapped views can use the sampler only when SystemUI reports one player.
            return null;
        }
    }
    private void installWidthMeasurement() {
        try {
            Class<?> capsule = Reflect.type(lottieViewType.getClassLoader(),
                    "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleView");
            Method measure = Reflect.method(capsule, "onMeasure", void.class, int.class, int.class);
            if (measure.getDeclaringClass() != capsule) return;
            hooks.add(module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (chain.getThisObject() instanceof View view) prepareMeasuredWidth(view);
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Exact-model loading and rebind remain available.
        }
    }

    void prepareMeasuredWidth(View root) {
        if (!enabled) return;
        // Both the native capsule and direct template probes can pick the
        // destination width before the waveform's first draw.
        for (ImageView model : new ArrayList<>(models.keySet()))
            for (View view = model; view != null; view = view.getParent() instanceof View parent ? parent : null) {
                if (view != root) continue;
                prepareWidth(model);
                break;
            }
    }

    private void prepareWidth(ImageView view) {
        if (!enabled || !models.containsKey(view) || containingCapsule(view) == null) return;
        var look = feature.appearance();
        float density = view.getResources().getDisplayMetrics().density;
        float bars = look.count() * look.widthTenths() * (look.spring() ? 1.145f : 1f);
        float gaps = (look.count() - 1) * look.gapTenths();
        int desired = Math.max(1, Math.round(density * Math.min(96, 4 + (bars + gaps) / 10)));
        var width = widths.computeIfAbsent(view, MediaWaveViewWidth::new);
        if (width.needsUpdate(desired)) {
            width.apply(desired);
            if (android.util.Log.isLoggable("COSMediaWave", android.util.Log.DEBUG))
                android.util.Log.d("COSMediaWave", "Reserved waveform width=" + desired
                        + " drawableReady=" + (view.getDrawable() != null && view.getDrawable() == Reflect.get(lottie, view)));
        }
    }

    private void forgetModel(ImageView view) {
        models.remove(view);
        restoreView(view);
        var width = widths.remove(view);
        if (width != null) width.restore();
    }

    void enabled(boolean value){
        if(enabled==value)return;enabled=value;
        if(value){
            bootstrapDirty=true;
            drawHook=module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Drawable drawable=(Drawable)chain.getThisObject();
                Binding held=active.get(drawable);
                ImageView target=drawable.getCallback() instanceof ImageView view?view:null;
                ImageView owner = held == null ? target : held.view;
                if(owner!=null && (canDraw(owner) || tail.frame(owner)!=null))try{
                    Binding binding=held;
                    if(binding!=null && !matches(binding.view,drawable)){
                        restoreView(binding.view,false);binding=null;
                    }
                    // Native rebinds can draw before the posted state refresh. Bind in this
                    // very draw to prevent one frame of the original decorative animation.
                    if (binding == null && canDraw(target) && capsule(target)) {
                        // Composition completion can race the first draw of a replacement
                        // view. Reuse the native cache's identity check once for this drawable.
                        if (!models.containsKey(target) && probedDrawables.add(drawable)) identify(target);
                        binding = bind(target, drawable);
                    }
                    if(binding!=null && capsule(binding.view)){
                        // Native media refreshes may restart the decorative clock.
                        // Stop only this specific waveform, never a capsule geometry animator.
                        if(drawable instanceof Animatable animation && animation.isRunning()){
                            binding.wasRunning = true;
                            Reflect.call(pause,drawable);
                        }
                        binding.draw((Canvas)chain.getArg(0),drawable);
                        // A paused custom renderer must be able to resume too. Previously
                        // only OEM drawing could signal that its alpha had become visible.
                        if(feature.awaitingVisibility() && eligible(binding.view))feature.changed();
                        return null;
                    }
                }catch(RuntimeException|LinkageError error){feature.renderFailure();}
                if(feature.rendering() && android.util.Log.isLoggable("COSMediaWave",android.util.Log.DEBUG)
                        && drawable.getCallback() instanceof ImageView view && assetStyle(view,models.get(view))!=null
                        && !traced.containsKey(drawable)){
                    traced.put(drawable,true);StringBuilder path=new StringBuilder();
                    for(View node=view;node!=null && path.length()<500;node=node.getParent() instanceof View parent?parent:null)
                        path.append(node.getClass().getSimpleName()).append('/');
                    module.info("Media waveform native draw during continuity: "+path);
                }
                Object result=chain.proceed();
                if(feature.awaitingVisibleWave() && drawable.getCallback() instanceof ImageView view && assetStyle(view,models.get(view))!=null)feature.changed();
                return result;
            });
        }else{
            visibilityWake.clear();
            try {
                restore();
                for (var width : widths.values()) width.restore();
                widths.clear();
            } finally {if(drawHook!=null){drawHook.unhook();drawHook=null;}}
        }
    }
    ArrayList<ImageView> visible(){
        return visible(false);
    }
    ArrayList<ImageView> captureVisible(){
        return visible(true);
    }
    private ArrayList<ImageView> visible(boolean capture){
        ArrayList<ImageView> result=new ArrayList<>();
        if(!enabled)return result;
        if(bootstrapDirty){bootstrapDirty=false;for(View value:new ArrayList<>(roots))bootstrap(value);}
        for(var entry:new ArrayList<>(models.entrySet())){
            ImageView view=entry.getKey();
            if(view!=null && (!capture || owns(view)) && MediaWaveViewVisibility.eligible(view,capture,feature::visible)
                    && assetStyle(view,entry.getValue())!=null)result.add(view);
        }
        return result;
    }
    void layoutChanged(){bootstrapDirty=true;tail.prune();feature.changed();}
    void root(View view){if(view!=null){roots.add(view);bootstrapDirty=true;if(enabled)feature.changed();}}
    void awaitVisibility(boolean waiting){visibilityWake.update(enabled && waiting && !models.isEmpty());}
    private ArrayList<View> observedViews(){
        var result=new ArrayList<View>(roots);result.addAll(models.keySet());return result;
    }
    private boolean canWake(){
        try{
            for(var entry:new ArrayList<>(models.entrySet()))
                if(owns(entry.getKey()) && eligible(entry.getKey()) && assetStyle(entry.getKey(),entry.getValue())!=null)return true;
        }catch(RuntimeException|LinkageError error){feature.renderFailure();}
        return false;
    }
    private void rememberRoot(View view){
        for(View node=view;node!=null;node=node.getParent() instanceof View parent?parent:null)
            if(node.getClass().getSimpleName().equals("CapsuleContainerRoot")){roots.add(node);break;}
    }
    private void loaded(ImageView view){
        bootstrapDirty=true;
        if(!models.containsKey(view))identify(view);
        if(models.containsKey(view)){
            rememberRoot(view);
            if(enabled){
                prepareWidth(view);
                feature.changed();
            }
        }
    }
    private void bootstrap(View node){
        if(node instanceof ImageView view)identify(view);
        if(node instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)bootstrap(group.getChildAt(i));
    }
    private void identify(ImageView view){
        if(!models.containsKey(view) && lottie.getDeclaringClass().isInstance(view) && cache!=null && cacheGet!=null){
            // A capsule can already exist before onPluginAdded returns. Match its exact
            // parsed composition by identity in the native cache, not by size or appearance.
            assetStyle(view,null);
            Object current=Reflect.call(composition,view);
            if(current!=null)for(String json:assets.get(view.getResources()).keySet())
                if(Reflect.call(cacheGet,cache,"lottie_"+json.hashCode())==current){models.put(view,json);break;}
        }
    }
    private boolean eligible(ImageView view){
        return MediaWaveViewVisibility.eligible(view,false,feature::visible);
    }
    static boolean capsule(ImageView view){
        return view != null && view.isAttachedToWindow() && containingCapsule(view) != null;
    }
    // The wallpaper and status-bar roots can both be moving. Map the waveform
    // into its own pill, retaining the ImageView scale, padding and native tint.
    LockSlot lockSlot(View pill, String player, boolean singleMediaPlayer) {
        if (pill == null || player == null) return null;
        for (var entry : models.entrySet()) {
            ImageView wave = entry.getKey();
            if (wave == null || containingCapsule(wave) != pill || wave.getDrawable() == null
                    || !LockCapsuleContent.drawable(wave)) continue;
            var style = assetStyle(wave, entry.getValue());
            if (style == null || wave.getDrawable().getBounds().isEmpty()) continue;
            var slot = new LockSlot(wave,style,pill,player,singleMediaPlayer);
            if (slot.valid() && !slot.area.isEmpty()
                    && new RectF(0,0,pill.getWidth(),pill.getHeight()).contains(slot.area)) return slot;
        }
        return null;
    }

    final class LockSlot {
        final RectF area;
        final String player;
        private final View pill;
        private final boolean singleMediaPlayer;
        private final Matrix matrix = new Matrix();
        private final Binding binding;
        private MediaWaveLevels levels;
        private AmbientVoicePrint stock;
        private long start;

        LockSlot(ImageView wave, MediaWaveStyle style, View pill, String player, boolean singleMediaPlayer) {
            this.pill = pill;
            this.player = player;
            this.singleMediaPlayer = singleMediaPlayer;
            binding = new Binding(wave,wave.getDrawable(),false,style);
            wave.transformMatrixToGlobal(matrix);
            pill.transformMatrixToLocal(matrix);
            matrix.preTranslate(wave.getPaddingLeft(),wave.getPaddingTop());
            matrix.preConcat(wave.getImageMatrix());
            area = new RectF(binding.original.getBounds());
            matrix.mapRect(area);
        }

        boolean valid() {
            if (binding.view.getDrawable() != binding.original || containingCapsule(binding.view) != pill) return false;
            var reference = covers.get(pill);
            ImageView cover = reference == null ? null : reference.get();
            var left = cover == null || containingCapsule(cover) != pill ? null : presentations.get(cover);
            var right = presentations.get(binding.view);
            return NativeMediaWaveIdentity.owns(right,left,id -> id == null ? singleMediaPlayer : player.equals(id));
        }

        void prepare(boolean ambient) {
            if (!ambient) return;
            if (!module.config.realtimeMediaWave()) {
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) start = feature.startStockSettling();
                stock = new AmbientVoicePrint(binding.style,binding.original,start != 0);
                levels = binding.rest;
                return;
            }
            levels = feature.stillFor(player,feature.appearance().count());
            if (levels == null) levels = binding.rest;
            if (!levels.isSilent() && android.animation.ValueAnimator.areAnimatorsEnabled()) start = feature.startSettling();
        }
        boolean live() { return levels == null && feature.ownsPlayer(player); }
        boolean needsFrame(MediaWaveEnvelope envelope, boolean settled) { return binding.redraw.needed(envelope,settled); }
        boolean draw(Canvas canvas) {
            float gain = levels == null ? 1 : start == 0 ? 0
                    : MediaWaveBars.settleGain(android.os.SystemClock.elapsedRealtime()-start);
            int save = canvas.save();
            try {
                canvas.clipRect(area);
                canvas.concat(matrix);
                if (stock != null) stock.draw(canvas,binding.original,gain);
                else binding.draw(canvas,binding.original,player,levels,gain);
            } finally { canvas.restoreToCount(save); }
            return start != 0 && gain > 0;
        }
    }

    LockMediaTemplate lockTemplate(View pill) {
        if (pill == null) return null;
        for (var entry : models.entrySet()) {
            ImageView wave = entry.getKey();
            if (wave == null || containingCapsule(wave) != pill || wave.getDrawable() == null) continue;
            var style = assetStyle(wave,entry.getValue());
            if (style == null) continue;
            Rect bounds = wave.getDrawable().getBounds();
            float highest = 0;
            for (var bar : style.bars()) highest = Math.max(highest,bar.max());
            float density = wave.getResources().getDisplayMetrics().density;
            var look = feature.appearance();
            float fit = Math.min(1, Math.max(1,bounds.width()-2*density)
                    / MediaWaveBars.width(look,look.count(),density));
            return LockMediaTemplate.measure(pill,wave,bounds,highest*bounds.height()/style.height(),fit);
        }
        return null;
    }
    private void rememberCover(ImageView view, NativeMediaWaveIdentity.Presentation presentation) {
        if (presentation == null || !presentation.coverSection()) return;
        View capsule = containingCapsule(view);
        if (capsule != null) covers.put(capsule, new WeakReference<>(view));
    }
    private NativeMediaWaveIdentity.Presentation boundCover(ImageView view) {
        if (covers.isEmpty()) return null;
        View capsule = containingCapsule(view);
        var reference = covers.get(capsule);
        ImageView cover = reference == null ? null : reference.get();
        if (cover == null || !cover.isShown() || capsule != containingCapsule(cover)) return null;
        return presentations.get(cover);
    }
    private boolean owns(ImageView view) {
        return NativeMediaWaveIdentity.owns(presentations.get(view), boundCover(view), feature::ownsPlayer);
    }
    private boolean canDraw(ImageView view) {
        return view != null && feature.canPrepare()
                && (feature.retainsIdleWave() || presentations.containsKey(view) || boundCover(view) != null || owns(view));
    }
    private static View containingCapsule(View view) {
        for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null)
            if (node.getClass().getSimpleName().equals("CapsuleView")) return node;
        return null;
    }
    boolean present(){
        visible(); // Bootstrap models before preparing even temporarily hidden native nodes.
        for(Binding binding:new ArrayList<>(active.values()))if(!capsule(binding.view)
                || !matches(binding.view,binding.original))restoreView(binding.view);
        for(ImageView view:new ArrayList<>(models.keySet())){
            if(!capsule(view))continue;
            prepareWidth(view);
            if(!canDraw(view) || assetStyle(view,models.get(view))==null)continue;
            Drawable original=view.getDrawable();
            // A composition must have finished loading; never replace an image or fallback drawable.
            if(original==null || original!=Reflect.get(lottie,view) || !(original instanceof Animatable animation))continue;
            Binding existing = active.get(original);
            if (existing != null && existing.view == view) {
                boolean current = owns(view);
                if (current) tail.forget(view);
                // An incoming or previously hidden view may miss the final tick.
                if (tail.frame(view) == null && (existing.paintedLive != current
                        || current && feature.missedLastFrame(existing.redraw)) && eligible(view)) {
                    view.invalidate();
                    feature.pixels(view);
                }
            }
            else {
                Binding binding = bind(view, original);
                if (binding == null) continue;
                view.invalidate();
                feature.pixels(view);
            }
        }
        return active.values().stream().anyMatch(binding -> owns(binding.view));
    }
    private boolean matches(ImageView view,Drawable drawable){
        return view.getDrawable()==drawable && drawable==Reflect.get(lottie,view) && assetStyle(view,models.get(view))!=null;
    }
    private Binding bind(ImageView view,Drawable drawable){
        if(!lottie.getDeclaringClass().isInstance(view) || !matches(view,drawable) || !(drawable instanceof Animatable animation))return null;
        restoreView(view, false);
        MediaWaveStyle style=assetStyle(view,models.get(view));
        Binding binding=new Binding(view,drawable,animation.isRunning(),style);active.put(drawable,binding);
        Reflect.call(pause,drawable);return binding;
    }
    void reconfigure() {
        for (ImageView view : new ArrayList<>(models.keySet())) prepareWidth(view);
        invalidate();
    }
    void invalidate(){
        for(Binding binding:active.values()){
            binding.view.invalidate();feature.pixels(binding.view);
        }
    }
    private boolean live(Binding binding) {
        return tail.frame(binding.view) == null && owns(binding.view) && eligible(binding.view);
    }
    boolean activeVisible() {
        for (Binding binding : active.values()) if (live(binding)) return true;
        return false;
    }
    boolean prepareFrame() {
        boolean any = false;
        for (Binding binding : active.values()) {
            binding.animate = live(binding);
            any |= binding.animate;
        }
        return any;
    }
    void invalidateFrame(MediaWaveEnvelope envelope, boolean settled, long vsync) {
        for (Binding binding : active.values()) {
            if (!binding.animate || !binding.redraw.needed(envelope, settled)) continue;
            binding.view.invalidate();
            feature.pixels(binding.view, vsync);
        }
    }
    void restore(){
        visibilityWake.clear();
        tail.clear();
        for(Binding binding:new ArrayList<>(active.values()))restoreView(binding.view);
    }
    void retire(MediaWaveLevels levels){
        for(Binding binding:new ArrayList<>(active.values())){
            if (tail.frame(binding.view) == null) binding.retiredPlayer = binding.displayedPlayer;
            tail.hold(binding.view,owns(binding.view) ? levels : binding.rest);
            if(tail.frame(binding.view)==null){restoreView(binding.view);continue;}
            binding.view.invalidate();feature.pixels(binding.view);
        }
    }
    private void restoreView(ImageView view){
        restoreView(view,true);
    }
    private void restoreView(ImageView view,boolean forgetTail){
        if(forgetTail)tail.forget(view);
        for(var entry:new ArrayList<>(active.entrySet()))if(entry.getValue().view==view){
            Binding binding=entry.getValue();active.remove(entry.getKey());
            if(view.isAttachedToWindow() && view.getDrawable()==binding.original){
                if(binding.wasRunning && feature.resumeOem() && binding.original instanceof Animatable animation)animation.start();
                view.invalidate();feature.pixels(view);
            }
        }
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private MediaWaveStyle assetStyle(ImageView view,String json){
        Map<String,MediaWaveStyle> known=assets.get(view.getResources());
        if(known==null){
            known=new LinkedHashMap<>();
            for(String name:new String[]{"voice_print_dark","voice_print_dark_15hz"}){
                int id=view.getResources().getIdentifier(name,"raw","com.oplus.systemui.plugins");
                if(id==0)continue;
                try(var input=view.getResources().openRawResource(id)){
                    byte[] bytes=input.readNBytes(262145);if(bytes.length>262144)continue;
                    String value=new String(bytes,StandardCharsets.UTF_8);MediaWaveStyle style=MediaWaveStyle.from(new JSONObject(value));
                    if(style!=null)known.put(value,style);
                }catch(Exception ignored){/* A firmware asset mismatch preserves the OEM waveform. */}
            }
            assets.put(view.getResources(),known);
        }
        return known.get(json);
    }
    private final class Binding {
        final ImageView view;final Drawable original;final MediaWaveStyle style;
        boolean wasRunning;
        boolean animate, paintedLive;
        final MediaWaveRedraw redraw = new MediaWaveRedraw();
        final float maximumHeight;
        private final MediaWaveLevels rest;
        private Bitmap artwork;
        private String displayedPlayer, retiredPlayer;
        private Bitmap nativeArtwork;
        private WeakReference<Bitmap> nativeArtworkSource = new WeakReference<>(null);
        private BitmapShader artworkShader;
        private final Rect artworkBounds = new Rect();
        private float artworkSide;
        private final Matrix artworkTransform = new Matrix();
        Binding(ImageView view,Drawable original,boolean running,MediaWaveStyle style){
            this.view=view;this.original=original;wasRunning=running;this.style=style;
            rest = MediaWaveLevels.silent(feature.appearance().count());
            float highest = 0;
            for (var bar : style.bars()) highest = Math.max(highest, bar.max());
            maximumHeight = highest;
        }

        void draw(Canvas canvas,Drawable drawable){
            draw(canvas,drawable,null,null,1f);
        }
        void draw(Canvas canvas, Drawable drawable, String lockPlayer, MediaWaveLevels snapshot, float gain) {
            boolean locked = lockPlayer != null;
            Rect bounds=drawable.getBounds();if(bounds.isEmpty())return;
            var look = feature.appearance();
            var bars = presentations.get(view);
            var coverModel = boundCover(view);
            var presented = coverModel == null ? bars : coverModel;
            String player = presented == null ? null : presented.player();
            boolean artworkChangedPlayer = !java.util.Objects.equals(displayedPlayer, player);
            displayedPlayer = player;
            MediaWaveLevels frozen=locked ? snapshot : tail.frame(view);
            if (!locked && frozen != null && !java.util.Objects.equals(retiredPlayer, player)) frozen = null;
            int count = frozen == null ? look.count() : frozen.size();
            var base = style.bars().get(0);
            boolean currentPlayer = locked ? feature.ownsPlayer(lockPlayer)
                    : NativeMediaWaveIdentity.owns(bars, coverModel, feature::ownsPlayer);
            float density = view.getResources().getDisplayMetrics().density;
            float breath = MediaWaveBars.breath(look);
            float barWidth = density * look.widthTenths() / 10;
            float gap = density * look.gapTenths() / 10;
            float fullWidth = MediaWaveBars.width(look, count, density);
            float fit = Math.min(1, Math.max(1, bounds.width() - 2 * density) / fullWidth);
            float tall = maximumHeight * bounds.height() / style.height();
            float artworkWidth = (count * barWidth + (count - 1) * gap) * fit;
            float side = MediaWaveArtwork.textureSide(artworkWidth, tall);
            BitmapShader cover = coverShader(bounds, side, presented, !locked && frozen != null, currentPlayer, artworkChangedPlayer);
            paint.setShader(cover);
            int color;
            if (cover == null) {
                paint.setColorFilter(drawable.getColorFilter() != null ? drawable.getColorFilter() : view.getColorFilter());
                color = view.getImageTintList() == null ? base.color() | 0xff000000
                        : view.getImageTintList().getColorForState(view.getDrawableState(), base.color() | 0xff000000);
            } else {
                paint.setColorFilter(null);
                color = Color.WHITE;
            }
            paint.setColor(color);
            paint.setAlpha(cover == null ? base.alpha(color, drawable.getAlpha()) : drawable.getAlpha());
            // A drawable can be scaled up by the ImageView. Bound the change in
            // view pixels for both bar height and the spring's width expansion.
            float scale = Math.max(1f, Math.max((float) view.getHeight() / bounds.height(),
                    (float) view.getWidth() / bounds.width()));
            MediaWaveBars.paint(canvas, paint, redraw, count, bounds.exactCenterX(), bounds.exactCenterY(),
                    tall, barWidth * fit, gap * fit, breath, scale, frozen, currentPlayer ? feature : null, gain);
            paintedLive = currentPlayer && frozen == null;
            if (cover != null) paint.setShader(null);
            if (!locked) feature.waveformDrawn(frozen!=null);
        }

        private BitmapShader coverShader(Rect bounds, float side, NativeMediaWaveIdentity.Presentation presentation,
                boolean frozen, boolean currentPlayer, boolean changedPlayer) {
            if (changedPlayer) {
                nativeArtworkSource.clear();
                nativeArtwork = null;
            }
            Bitmap current = changedPlayer ? null : artwork;
            if (!feature.appearance().albumTint()) current = null;
            else if (!frozen) {
                Bitmap source = presentation == null ? null : presentation.cover();
                if (source != null && source != nativeArtworkSource.get()) {
                    nativeArtworkSource = new WeakReference<>(source);
                    Bitmap prepared = MediaWaveArtwork.prepare(source);
                    if (prepared != null) nativeArtwork = prepared;
                }
                if (nativeArtwork != null) current = nativeArtwork;
                else if (currentPlayer && feature.artwork() != null) current = feature.artwork();
            }
            if (current != artwork) {
                artwork = current;
                artworkShader = current == null ? null
                        : new BitmapShader(current, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                if (artworkShader != null) artworkShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                artworkBounds.setEmpty();
            }
            if (artworkShader != null && (!artworkBounds.equals(bounds) || artworkSide != side)) {
                artworkBounds.set(bounds);
                artworkSide = side;
                artworkTransform.setScale(side / current.getWidth(), side / current.getHeight());
                artworkTransform.postTranslate(bounds.exactCenterX() - side / 2, bounds.exactCenterY() - side / 2);
                artworkShader.setLocalMatrix(artworkTransform);
            }
            return artworkShader;
        }
    }
    @Override public void close(){
        visibilityWake.clear();enabled(false);for(var hook:hooks)hook.unhook();hooks.clear();models.clear();assets.clear();roots.clear();
        probedDrawables.clear();presentations.clear();covers.clear();
    }
}
