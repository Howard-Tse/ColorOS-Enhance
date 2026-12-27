package dev.lsposed.fluidcloud;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.diagnostics.SeedlingSdkDiagnostics;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Independent capsule choices; no scene-unbind or camera-card gate is required. */
final class CloudExtras {
    private final HookEntry module;
    private final Method added,attached,removed;
    private final Field host,fakeHost;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<Session> sessions=new ArrayList<>();
    NativeCapsuleTasks tasks(View pill) {
        for (Session session : sessions)
            if (session.loader == pill.getClass().getClassLoader() && !session.closing) return session.tasks;
        return null;
    }
    final NativeCapsuleMarquee marquee;
    private final Runnable refreshCapsuleText = this::refreshCapsuleText;
    private WeakReference<Object> capsuleController = new WeakReference<>(null);
    private final Runnable refreshHost = this::refreshCapsuleHost;
    private void refreshCapsuleHost() {
        Object controller = capsuleController.get();
        if (controller == null) return;
        ViewGroup view = (ViewGroup) Reflect.get(host, controller);
        if (!view.isAttachedToWindow()) return;
        for (int i = 0; i < view.getChildCount(); i++) {
            View root = view.getChildAt(i);
            if (root.getClass().getName().equals(NativeCapsuleAppearance.VIEWS + "CapsuleContainerRoot")) {
                module.capsuleHostChanged(controller, overflowY(root));
                return;
            }
        }
    }
    CloudExtras(HookEntry module,ClassLoader loader)throws ReflectiveOperationException{
        this.module=module;
        marquee = new NativeCapsuleMarquee(module, main);
        Class<?> owner=Reflect.type(loader,"com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController");
        Class<?> plugin=Reflect.type(loader,"com.android.systemui.plugins.statusbar.SeedlingPlugin");
        added=Reflect.method(owner,"onPluginAdded",void.class,plugin,Context.class);
        attached=Reflect.method(owner,"onViewAttached",void.class);removed=Reflect.method(owner,"onPluginRemove",void.class,plugin);
        host=Reflect.field(owner,"capsulePluginContainer",ViewGroup.class);
        Field fake;
        try{fake=Reflect.field(owner,"capsuleFakeContainer",ViewGroup.class);}catch(NoSuchFieldException missing){fake=null;}
        fakeHost=fake;
    }
    void install(){
        ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
        try{
            for(Method event:new Method[]{added,attached})hooks.add(module.hook(event)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                        Object result=chain.proceed();capture(chain.getThisObject());return result;
                    }));
            hooks.add(module.hook(removed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                ViewGroup view=(ViewGroup)Reflect.get(host,chain.getThisObject());
                for(Session session:new ArrayList<>(sessions))if(session.belongsTo(view)){session.close();sessions.remove(session);}
                if(module.notificationCloud!=null && capsuleController.get()==chain.getThisObject())
                    module.notificationCloud.autoHide.detach();
                refreshMarquee();
                return chain.proceed();
            }));
        }catch(RuntimeException|LinkageError error){for(var hook:hooks)hook.unhook();throw error;}
    }
    private void capture(Object owner){
        if(Looper.myLooper()!=Looper.getMainLooper())return;
        ViewGroup view=(ViewGroup)Reflect.get(host,owner);
        if(module.mediaWaves!=null)module.mediaWaves.context(view.getContext());
        for(int i=0;i<view.getChildCount();i++){
            View root=view.getChildAt(i);
            if(!root.getClass().getName().equals(NativeCapsuleAppearance.VIEWS+"CapsuleContainerRoot"))continue;
            if (view.getDisplay() != null && view.getDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY) {
                capsuleController = new WeakReference<>(owner);
            }
            try {
                SeedlingSdkDiagnostics.attach(view.getContext(), root.getClass().getClassLoader(), PluginClasses::seedlingPaths);
            } catch (RuntimeException | LinkageError unavailable) {
                module.info("SystemUI Seedling SDK diagnostic endpoint unavailable");
            }
            if (module.notificationCloud != null) try { module.notificationCloud.context(root, view.getContext()); }
            catch (RuntimeException | LinkageError unavailable) { module.info("Notification source unavailable; capsule enhancements remain active"); }
            Session existing=null;
            for(Session session:sessions)if(session.loader==root.getClass().getClassLoader()){existing=session;break;}
            if(existing==null){existing=new Session(root);sessions.add(existing);}
            existing.roots.add(root);
            if(existing.persistent!=null)existing.persistent.bind(root, view.getContext());
            if(existing.wave!=null)existing.wave.root(root);
            View fake=fakeHost==null?null:(View)Reflect.get(fakeHost,owner);
            if(fake!=null){existing.roots.add(fake);if(existing.wave!=null)existing.wave.root(fake);}
            existing.refresh();
            refreshMarquee();
            if (overflowY(root) > 0 || module.needsLockExitAdapter()) scheduleHostRefresh();
        }
    }
    void configurationChanged() {
        main.post(() -> {
            refreshMarquee();
            for (Session session : sessions) session.refresh();
            if (module.needsLockExitAdapter()) scheduleHostRefresh();
        });
    }
    private void refreshMarquee() {
        var options = sessions.isEmpty() ? CapsuleMarqueeOptions.DEFAULTS : module.config.capsuleMarquee();
        if (marquee.configure(options) || options.enabled() && options.fullWidth() && options.avoidCutout())
            refreshCapsuleText();
    }
    int drawableLimit(View view, int limit) {
        for (Session session : sessions) {
            if (session.size != null && session.size.tracks(view)) return session.size.drawableLimit(view, limit);
        }
        return limit;
    }
    void capsuleTextChanged() {
        if (!main.hasCallbacks(refreshCapsuleText)) main.post(refreshCapsuleText);
    }

    private void refreshCapsuleText() {
        for (Session session : sessions) for (View root : session.roots) marquee.refresh(root);
    }

    private void scheduleHostRefresh() {
        if (!main.hasCallbacks(refreshHost)) main.post(refreshHost);
    }
    void restoreShadeContent(View row) {
        for (Session session : sessions) {
            if (session.shadeText != null) session.shadeText.restoreRow(row);
            if (session.shadePager != null) session.shadePager.restoreRow(row);
        }
    }
    int overflowY(View root) {
        for (Session session : sessions) {
            if (session.position != null && session.roots.contains(root)) return session.position.overflowY(root);
        }
        return 0;
    }
    private final class Session {
        final ClassLoader loader;
        final java.util.Set<View> roots=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        final ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
        NativeCapsuleAppearance appearance;
        NativeCapsuleSize size;
        NativePersistentCapsule persistent;
        NativeCapsulePosition position;
        NativeCapsuleForeground foreground;
        NativeCardOrder order;
        NativeCardDim dim;
        NativeCardDismissal dismissal;
        NativeMediaWave wave;
        NativeCapsuleTasks tasks;
        NativeMediaShadeText shadeText;
        NativeMediaShadePager shadePager;
        final View root;
        final android.view.ViewTreeObserver.OnGlobalLayoutListener waveLayout=()->{
            if(wave!=null)wave.layoutChanged();
        };
        boolean closing;
        Session(View root){
            this.root=root;loader=root.getClass().getClassLoader();NativeCapsuleAppearance.Lookup lookup=name->Reflect.type(loader,name);
            try { shadeText = NativeMediaShadeText.install(module, loader, hooks); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                module.report(DiagnosticPoint.MEDIA_SHADE_TEXT, DiagnosticPoint.State.UNSUPPORTED);
            }
            try { shadePager = NativeMediaShadePager.install(module, loader, hooks); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                module.info("Media shade pager unavailable; native paging retained");
            }
            if(module.mediaWaves!=null)try{
                wave=module.mediaWaves.addPlugin(loader,root);root.getViewTreeObserver().addOnGlobalLayoutListener(waveLayout);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){module.error("Native media waveform view unavailable; OEM animation retained",error);}
            try {
                foreground = new NativeCapsuleForeground(module, loader,
                        () -> !closing && module.config.enabled() && module.keepCapsuleInForeground(), hooks);
                module.info("Native capsule foreground control installed");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                module.error("Native capsule foreground control unavailable; system behavior retained", unavailable);
            }
            int start=hooks.size();
            try{
                appearance=new NativeCapsuleAppearance(lookup);
                if(!module.deoptimize(appearance.stateChanged))throw new IllegalStateException("Capsule state caller deoptimization failed");
                for(Method event:new Method[]{appearance.dark,appearance.inflated})hooks.add(module.hook(event)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                            Object result=chain.proceed();safe(()->{
                                boolean hideStroke=!closing&&module.config.hideCapsuleStroke();
                                if(event==appearance.inflated)appearance.corners((View)chain.getThisObject(),
                                        closing?CloudCorners.Style.OEM:module.config.corners().capsule(),hideStroke);
                                appearance.stroke(chain.getThisObject(),hideStroke);
                            });return result;
                        }));
                if(appearance.colorChanged!=null)hooks.add(module.hook(appearance.colorChanged).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();safe(()->appearance.stroke(appearance.colorOwner(chain.getThisObject()),!closing&&module.config.hideCapsuleStroke()));return result;
                }));
                hooks.add(module.hook(appearance.moons).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    boolean requested=(boolean)chain.getArg(0);
                    boolean actual=appearance.moonRequest((View)chain.getThisObject(),requested,!closing&&module.config.hideCapsuleArrows());
                    return actual==requested?chain.proceed():chain.proceed(new Object[]{actual});
                }));
                hooks.add(module.hook(appearance.stateChanged).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();safe(()->appearance.afterState((View)chain.getThisObject(),!closing&&module.config.hideCapsuleArrows()));return result;
                }));
                module.info("Native capsule border/indicator controls installed");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){rollback(start);appearance=null;module.error("Capsule appearance controls unavailable; native appearance retained",error);}
            start=hooks.size();
            try {
                persistent=new NativePersistentCapsule(module,main,root.getClass(),hooks);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                rollback(start);
                persistent=null;
                module.report(DiagnosticPoint.CAPSULE_PERSISTENT, DiagnosticPoint.State.UNSUPPORTED);
                DiagnosticReporter.failure(DiagnosticPoint.CAPSULE_PERSISTENT,error);
                module.error("Native empty capsule interface unavailable",error);
            }
            start=hooks.size();
            try{
                size=new NativeCapsuleSize(lookup, marquee::contentWidth, view ->
                        closing || module.notificationCloud == null ? 0 : module.notificationCloud.capsuleMinimum(view));
                hooks.add(module.hook(size.measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    View capsule = (View) chain.getThisObject();
                    if (persistent != null && persistent.owns(capsule)) return chain.proceed();
                    CapsuleSize configured = closing ? CapsuleSize.OEM : module.config.capsuleSize();
                    if (configured.original() && !size.tracks(capsule)
                            && (closing || module.notificationCloud == null || module.notificationCloud.capsuleMinimum(capsule) == 0)
                            && (closing || !marquee.canFit(capsule))) return chain.proceed();
                    View previous = size.beginNativeMeasure(capsule);
                    Object result;
                    try { result = chain.proceed(); }
                    finally { size.endNativeMeasure(previous); }
                    safe(() -> {
                        int limit = closing || configured.mode() == CapsuleSize.Mode.FIXED || module.notificationCloud == null
                                ? Integer.MAX_VALUE : module.notificationCloud.capsuleWidthLimit(capsule);
                        size.afterMeasure(capsule, (int) chain.getArg(0), (int) chain.getArg(1), configured, limit);
                        if (!configured.original() || limit != Integer.MAX_VALUE) DiagnosticPoint.CLOUD_EXTRAS.observed();
                        if (limit != Integer.MAX_VALUE) DiagnosticPoint.CAPSULE_BOUNDS.observed("maximum");
                    });
                    return result;
                }));
                module.info("Native capsule size controls installed");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){rollback(start);size=null;module.error("Capsule sizing unavailable; native bounds retained",error);}
            if (size != null && size.templateMeasure != null) {
                try {
                    hooks.add(module.hook(size.templateMeasure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                View template = (View) chain.getThisObject();
                                if (closing || !size.isTemplateWidthProbe(template, (int) chain.getArg(0), (int) chain.getArg(1)))
                                    return chain.proceed();
                                if (wave != null) wave.prepareMeasuredWidth(template);
                                Object result = chain.proceed();
                                int[] specs = size.templateProbeSpecs(template);
                                return specs == null ? result : chain.proceed(new Object[]{specs[0], specs[1]});
                            }));
                } catch (RuntimeException | LinkageError unavailable) {
                    module.error("Capsule template width animation adapter unavailable", unavailable);
                }
            }
            start=hooks.size();
            try {
                position = new NativeCapsulePosition(lookup);
                position.overflowChanged = CloudExtras.this::scheduleHostRefresh;
                hooks.add(module.hook(position.layout).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            if (!closing) safe(() -> position.afterLayout((ViewGroup) chain.getThisObject()));
                            return result;
                        }));
                if (position.hidden != null) {
                    hooks.add(module.hook(position.hidden).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                View capsule = (View) chain.getThisObject();
                                boolean visible = capsule.getVisibility() == View.VISIBLE;
                                Object result = chain.proceed();
                                if (!closing) safe(() -> {
                                    if (visible && capsule.getVisibility() != View.VISIBLE) marquee.hidden(capsule);
                                    position.afterVisibility(capsule);
                                });
                                return result;
                            }));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                rollback(start);
                position = null;
                module.error("Capsule position controls unavailable; native placement retained", unavailable);
            }
            start=hooks.size();
            try{
                boolean legacy=appearance!=null?appearance.legacy:legacy(lookup);
                NativeCapsuleCycle cycle=new NativeCapsuleCycle(lookup,legacy);
                cycle.trace=module::info;
                try { tasks = new NativeCapsuleTasks(lookup, cycle, legacy); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    module.info("Keyguard capsule switch contract unavailable");
                }
                for(Method event:new Method[]{cycle.slide,cycle.show})hooks.add(module.hook(event)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                            safe(()->cycle.trace(chain.getThisObject(),event==cycle.slide?"slide":"show",(int)chain.getArg(0),
                                    (int)chain.getArg(1),(int)chain.getArg(2),(int)chain.getArg(3),skipNativeEmptyCapsule()));
                            if (tasks != null && module.notificationCloud != null && module.notificationCloud.autoHide.tracking())
                                safe(() -> module.notificationCloud.autoHide.manual(tasks.swipeTarget(chain.getThisObject(), (int) chain.getArg(1))));
                            return chain.proceed();
                        }));
                hooks.add(module.hook(cycle.hide).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    boolean skip=skipNativeEmptyCapsule() && (module.notificationCloud == null || !module.notificationCloud.autoHide.yielding());
                    safe(()->cycle.trace(chain.getThisObject(),"hide",(int)chain.getArg(0),(int)chain.getArg(1),
                            (int)chain.getArg(2),(int)chain.getArg(3),skip));
                    if(skip){
                        boolean[] skipped={false};safe(()->skipped[0]=cycle.skip(chain.getThisObject(),(int)chain.getArg(0),
                                (int)chain.getArg(1),(int)chain.getArg(2),(int)chain.getArg(3),true));
                        if(skipped[0])return null;
                    }
                    return chain.proceed();
                }));
                module.info("Native capsule empty-target cycle control installed"
                        +(cycle.semanticTransitions?" (DEX state/list references)":" (validated legacy contract)"));
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){rollback(start);module.error("Capsule cycle control unavailable; native swipe retained",error);}
            try {
                var autoReturn = new NativeCapsuleAutoReturn(lookup.load(NativeCapsuleAppearance.VIEWS + "CapsuleContainer"));
                hooks.add(module.hook(autoReturn.select).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            // The native swipe uses both flags off. New or high-priority
                            // events use the native selection paths with a flag set.
                            boolean yielding = module.notificationCloud != null && module.notificationCloud.autoHide.yielding();
                            if (closing || !module.config.keepCapsuleSelection() && !yielding
                                    || Boolean.TRUE.equals(chain.getArg(2)) || Boolean.TRUE.equals(chain.getArg(3))
                                    || !(chain.getArg(0) instanceof String next) || next.isEmpty()
                                    || autoReturn.alreadySelected(chain.getThisObject(), next)) return chain.proceed();
                            Object result = chain.proceed();
                            if (autoReturn.keep(chain.getThisObject(), next) && !yielding)
                                module.report(DiagnosticPoint.CAPSULE_SELECTION, DiagnosticPoint.State.ACTIVE);
                            return result;
                        }));
                module.report(DiagnosticPoint.CAPSULE_SELECTION, DiagnosticPoint.State.READY);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                module.report(DiagnosticPoint.CAPSULE_SELECTION, DiagnosticPoint.State.UNSUPPORTED);
                module.error("Capsule idle return control unavailable; native selection retained", unavailable);
            }
            start=hooks.size();
            try{
                dim=new NativeCardDim(lookup);
                dim.failed=error->module.error("Card backdrop unavailable; native window retained",error);
                hooks.add(module.hook(dim.added).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(module.mediaWaves!=null)module.mediaWaves.card(chain.getThisObject(),true);
                    if(module.notificationCloud!=null)module.notificationCloud.autoHide.expanded(true);
                    if(order!=null)order.expanded(true);
                    Object result=chain.proceed();safe(()->dim.added(chain.getThisObject(),!closing&&module.config.dimCardBackground(),module.config.extras().dimPercent()));return result;
                }));
                hooks.add(module.hook(dim.removed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    if (!closing) safe(() -> {
                        if(module.notificationCloud!=null)module.notificationCloud.autoHide.expanded(false);
                        for (View view : roots) marquee.resumeAfterCard(view);
                    });
                    dim.removed(chain.getThisObject());
                    if(order!=null)order.expanded(false);
                    if(module.mediaWaves!=null)module.mediaWaves.card(chain.getThisObject(),false);return result;
                }));
                module.info("Native card animated backdrop installed");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                rollback(start);dim=null;
                if(module.mediaWaves!=null){module.mediaWaves.removePlugin(wave);wave=null;}
                module.error("Card window controls unavailable; OEM media waveform retained",error);
            }
            start=hooks.size();
            try{
                dismissal=new NativeCardDismissal(lookup.load(NativeCameraCard.VIEWS+"CardContainer"),main,
                        ()->!closing&&module.config.enabled());
                dismissal.failed=error->module.error("Native card exit cleanup failed",error);
                dismissal.trace=module::info;
                hooks.add(module.hook(dismissal.update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    boolean[] deferred={false};safe(()->deferred[0]=dismissal.defer((View)chain.getThisObject()));
                    return deferred[0]?null:chain.proceed();
                }));
                hooks.add(module.hook(dismissal.detach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();safe(()->dismissal.detached((View)chain.getThisObject()));return result;
                }));
                module.info("Native card exit holder retention installed");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                rollback(start);if(dismissal!=null)dismissal.close();dismissal=null;
                module.error("Native card exit retention unavailable; native lifecycle retained",error);
            }
            start=hooks.size();
            try{
                if(appearance==null || dim==null)throw new NoSuchMethodException("Native capsule selection/card lifecycle");
                order=new NativeCardOrder(lookup,appearance.legacy,main,()->!closing&&module.config.selectedCardFirst());
                order.failed=error->module.error("Card order unavailable; native ordering retained",error);
                order.trace=module::info;
                hooks.add(module.hook(order.update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(order.deferUpdate((View)chain.getThisObject()))return null;
                    AutoCloseable scope=null;
                    try{scope=order.beforeUpdate((View)chain.getThisObject());}
                    catch(ReflectiveOperationException|RuntimeException|LinkageError error){module.error("Card ordering skipped",error);}
                    try{return chain.proceed();}
                    finally{if(scope!=null)try{scope.close();}catch(Exception error){module.error("Card data restore",error);}}
                }));
                hooks.add(module.hook(appearance.stateChanged).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();safe(()->observeSelection((View)chain.getThisObject()));return result;
                }));
                hooks.add(module.hook(order.launch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    boolean pinned=false,accepted=false;
                    try{if(NativeCardLaunch.activityRequest(chain.getArgs().toArray()))pinned=order.beforeLaunch(chain.getThisObject());}
                    catch(RuntimeException|LinkageError error){module.error("Card launch order guard",error);}
                    try{Object result=chain.proceed();accepted=Boolean.TRUE.equals(result);return result;}
                    finally{if(pinned)order.afterLaunch(accepted);}
                }));
                order.selection(root);
                module.info("Native selected capsule card priority installed");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){rollback(start);if(order!=null)order.close();order=null;module.error("Card priority controls unavailable; native order retained",error);}
        }
        private boolean legacy(NativeCapsuleAppearance.Lookup lookup)throws ClassNotFoundException{
            Class<?> container = lookup.load(NativeCapsuleAppearance.VIEWS+"CapsuleContainer");
            if (CapsulePluginContract.flattened(container)) return false;
            if (ColorOs16Plugin.templates(container) != null) return true;
            try{lookup.load("com.oplus.systemui.plugins.seedling.capsule.ui.viewmodel.u");return false;}
            catch(ClassNotFoundException missing){lookup.load("a5.q");return true;}
        }
        void refresh(){
            if(persistent!=null)safe(persistent::refresh);
            if(foreground!=null)safe(foreground::refresh);
            if(dismissal!=null)safe(dismissal::refresh);
            if(size!=null)for(View root:new ArrayList<>(roots))safe(()->size.refresh(root,closing?CapsuleSize.OEM:module.config.capsuleSize()));
            if(position!=null)safe(()->{
                CloudConfig config=module.config;
                position.refresh(config.capsulePosition(false),config.capsulePosition(true));
            });
            if(order!=null){safe(()->order.selection(root));order.schedule();}
            if(appearance!=null)safe(()->appearance.restoreDisabled(!closing&&module.config.hideCapsuleStroke(),!closing&&module.config.hideCapsuleArrows()));
            if(appearance!=null)for(View root:new ArrayList<>(roots))safe(()->appearance.refresh(root,
                    !closing&&module.config.hideCapsuleStroke(),!closing&&module.config.hideCapsuleArrows(),
                    closing?CloudCorners.Style.OEM:module.config.corners().capsule()));
            if(dim!=null)safe(()->dim.refresh(!closing&&module.config.dimCardBackground(),module.config.extras().dimPercent()));
        }
        boolean belongsTo(ViewGroup view){for(View root:roots)if(root.getParent()==view)return true;return false;}
        private boolean skipNativeEmptyCapsule() {
            return !closing && (module.config.skipEmptyCapsule()
                    || persistent != null && persistent.replacesEmptySlot());
        }
        private void observeSelection(View view){
            for(View ancestor=view;ancestor!=null;ancestor=ancestor.getParent() instanceof View parent?parent:null)
                if(ancestor==root){order.selection(view);return;}
        }
        void close(){closing=true;
            SeedlingSdkDiagnostics.detach(loader);
            if(persistent!=null)safe(persistent::close);
            if(foreground!=null)safe(foreground::refresh);
            if(dismissal!=null)dismissal.close();
            if(order!=null)order.close();if(size!=null)size.close();if(position!=null)position.close();
            if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnGlobalLayoutListener(waveLayout);
            if(module.mediaWaves!=null)module.mediaWaves.removePlugin(wave);
            if(appearance!=null)safe(appearance::restore);if(dim!=null)safe(()->dim.refresh(false,0));rollback(0);}
        private void rollback(int start){for(int i=hooks.size()-1;i>=start;i--)hooks.remove(i).unhook();}
        private void safe(Runnable action){try{action.run();}catch(RuntimeException|LinkageError error){module.error("Optional capsule control failed; native lifecycle continues",error);}}
    }
}
