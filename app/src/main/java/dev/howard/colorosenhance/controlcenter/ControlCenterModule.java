package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.diagnostics.ProcessCrashGuard;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class ControlCenterModule extends XposedModule {
    private volatile ControlCenterConfig config=ControlCenterConfig.from(Map.of());
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<Object,ControlCenterSession> sessions=new IdentityHashMap<>();
    private final ControlCenterMedia media=new ControlCenterMedia(()->config);
    private final ControlCenterBackground background=new ControlCenterBackground();
    private volatile ControlCenterGlass glass;
    private CloudCardTintRenderer cardTint;
    private XposedInterface.HookHandle blurDraw;
    private boolean tileDrawInstalled;
    private TileIcons tileIcons;
    private final ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
    private SharedPreferences preferences;
    private SharedPreferences cloudPreferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener cloudListener=(prefs,key)->{
        if(key==null || key.equals("enabled") || key.equals(CloudCardTint.TINT_ENABLED) || key.equals(CloudCardTint.TINT))
            main.post(this::reloadCardTint);
    };
    private SharedPreferences.OnSharedPreferenceChangeListener listener;
    private boolean allowed,initialized;
    @Override public void onModuleLoaded(ModuleLoadedParam param){
        allowed=!param.isSystemServer() && "com.android.systemui".equals(param.getProcessName());
    }
    @Override public void onPackageReady(PackageReadyParam param){
        if(!allowed || initialized || !param.isFirstPackage() || !"com.android.systemui".equals(param.getPackageName()))return;
        if (!ProcessCrashGuard.allowHooks(this, param)) return;
        initialized=true;
        try {
            preferences=getRemotePreferences(ControlCenterConfig.GROUP);listener=(prefs,key)->reload();
            cardTint=new CloudCardTintRenderer(this,param.getClassLoader());
            try{
                cloudPreferences=getRemotePreferences(dev.lsposed.fluidcloud.CloudConfig.GROUP);
                cloudPreferences.registerOnSharedPreferenceChangeListener(cloudListener);
            }catch(RuntimeException error){
                cloudPreferences=null;
                DiagnosticReporter.failure(DiagnosticPoint.NOTIFICATION_CLOUD_TINT,error);
            }
            main.post(this::reloadCardTint);
            tileIcons=TileIcons.install(this,param.getClassLoader());
            preferences.registerOnSharedPreferenceChangeListener(listener);reload();
            // SystemUI caches themed resources. Apply the whole setting once per process.
            SystemUiTheme.install(this, param.getClassLoader(), config.keepThemeInDarkMode());
            media.install(this, param.getClassLoader());
            background.install(this, param.getClassLoader(), () -> config.disableBackgroundZoom(),
                    () -> config.iosShadeBackground());
            NativeControlCenter api=new NativeControlCenter(param.getClassLoader());
            boolean editorRows=VerticalTileDrag.install(this,api,param.getClassLoader(),sessions.values(),hooks);
            var freeEdit=ControlCenterFreeEdit.install(this,api,param.getClassLoader(),sessions.values(),media,preferences);
            hooks.add(hook(api.attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();safe(()->{
                    Object owner=chain.getThisObject();ControlCenterSession previous=sessions.remove(owner);if(previous!=null)previous.close();
                    var session=new ControlCenterSession(api,owner,()->config,this::warn,message->log(Log.INFO,"ControlCenter",message));
                    session.editorRows=editorRows;
                    sessions.put(owner,session);
                    if(freeEdit!=null)freeEdit.attach(session);
                });return result;
            }));
            hooks.add(hook(api.detach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                safe(()->{ControlCenterSession session=sessions.remove(chain.getThisObject());if(session!=null)session.close();});return chain.proceed();
            }));
            hooks.add(hook(api.enterEdit).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var session=sessions.get(chain.getThisObject());
                if(session!=null)safe(session::suspend);
                try{return chain.proceed();}finally{if(session!=null)safe(session::resume);}
            }));
            hooks.add(hook(api.exitEdit).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var session=sessions.get(chain.getThisObject());
                if(session!=null)safe(session::suspend);
                try{
                    Object result=chain.proceed();
                    if(session!=null && session.free!=null)safe(session.free::commit);
                    return result;
                }finally{if(session!=null)safe(session::resume);}
            }));
            hooks.add(hook(api.panelExpanded).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();safe(()->{var session=sessions.get(chain.getThisObject());if(session!=null)session.expandedChanged();});return result;
            }));
            if(api.seamless!=null){
                hooks.add(hook(api.seamless.fraction).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();safe(()->{for(var session:sessions.values())session.iconFraction(chain.getThisObject(),(float)chain.getArg(0));});return result;
                }));deoptimize(api.seamless.fraction);
            }
            hooks.add(hook(api.dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var session=forRoot((View)chain.getThisObject());MotionEvent event=(MotionEvent)chain.getArg(0);
                if(session!=null && session.free!=null && session.free.resizeTouch(event))return true;
                if(session!=null)safe(()->session.observe(event));
                try{
                    if(session!=null && session.free!=null &&
                            (session.free.routeSlider(event) || session.free.routeGap(event)))return true;
                    return chain.proceed();
                }finally{if(session!=null)safe(()->session.finishGesture(event));}
            }));
            hooks.add(hook(api.intercept).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var session=forRoot((View)chain.getThisObject());
                if(session!=null && session.keepGesture((MotionEvent)chain.getArg(0)))return true;
                return chain.proceed();
            }));
            hooks.add(hook(api.touch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var session=forRoot((View)chain.getThisObject());
                if(session!=null && session.ownsTouch())return session.scrollTouch((MotionEvent)chain.getArg(0));
                return chain.proceed();
            }));
            // Leave dispatchTouchEvent intact: tile clicks, long presses and
            // embedded controls still receive their ordinary touch stream.
            // Only the pager's own interception/scroll handling is disabled.
            if(api.tileIntercept!=null && api.tileTouch!=null)for(var method:List.of(api.tileIntercept,api.tileTouch)){
                hooks.add(hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    View view=(View)chain.getThisObject();
                    for(var session:sessions.values())if(session.blocksTileScrolling(view))return false;
                    return chain.proceed();
                }));deoptimize(method);
            }
            if(api.pagingArea!=null){
                hooks.add(hook(api.pagingArea).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    var session=sessions.get(chain.getThisObject());
                    // The outer native panel uses this area to exclude pager
                    // touches from its horizontal edge rebound. A flattened
                    // grid is no longer a pager; keep the native panel gesture.
                    if(session!=null && session.verticalTiles())return new android.graphics.Rect();
                    return chain.proceed();
                }));deoptimize(api.pagingArea);
            }
            hooks.add(hook(api.subSize).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                int result=(int)chain.proceed();Object manager=NativeControlCenter.get(api.pullManager,chain.getThisObject());
                for(var session:sessions.values())result=session.animationRows(manager,result);
                return result;
            }));
            hooks.add(hook(api.setLocations).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();safe(()->{for(var session:sessions.values())session.nativeLocations(chain.getThisObject(),(List<?>)chain.getArg(0));});return result;
            }));
            hooks.add(hook(api.gridNum).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();safe(()->{for(var session:sessions.values())session.nativeGrid(chain.getThisObject(),(int)chain.getArg(0));});return result;
            }));
            hooks.add(hook(api.refreshPages).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();safe(()->{for(var session:sessions.values())session.nativePages(chain.getThisObject());});return result;
            }));
            hooks.add(hook(api.draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                View view=(View)chain.getThisObject();
                for(var session:sessions.values())if(session.fade(view)){safe(()->session.pagerDrawn(view));break;}
                return result;
            }));
            deoptimize(api.attach);deoptimize(api.dispatch);deoptimize(api.intercept);deoptimize(api.touch);deoptimize(api.subSize);deoptimize(api.setLocations);deoptimize(api.gridNum);deoptimize(api.refreshPages);
            DiagnosticReporter.report(DiagnosticPoint.CONTROL_CENTER, DiagnosticPoint.State.INSTALLED);
            if (editorRows && freeEdit!=null && background.supportsGlass()) {
                glass=new ControlCenterGlass(this,param.getClassLoader(),freeEdit.sliders);
                glass.configure(config.glassEnabled());
            } else DiagnosticReporter.report(DiagnosticPoint.CONTROL_CENTER_GLASS,DiagnosticPoint.State.UNSUPPORTED);
            log(Log.INFO,"ControlCenter","Native grid/scroll contracts installed; seamless scroll handoff="+(api.seamless!=null)+"; optional controls default off");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            for(var handle:hooks)handle.unhook();hooks.clear();for(var session:sessions.values())session.close();sessions.clear();warn(error);
        }
    }
    private ControlCenterSession forRoot(View root){for(var session:sessions.values())if(session.root==root)return session;return null;}
    synchronized void ensureBlurDraw(java.lang.reflect.Method method,boolean tiles) {
        if (blurDraw==null) {
            blurDraw=hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var target=cardTint.target(chain);
                if(target!=null) return cardTint.draw(chain,target);
                var current=glass;
                return current==null ? chain.proceed() : current.draw(chain);
            });
        }
        tileDrawInstalled|=tiles;
    }
    synchronized void endTintDraw() {
        if (!tileDrawInstalled && blurDraw!=null) {
            blurDraw.unhook();
            blurDraw=null;
        }
    }
    private void reloadCardTint(){
        Map<String,?> cloud=Map.of();
        try{if(cloudPreferences!=null)cloud=cloudPreferences.getAll();}
        catch(RuntimeException error){DiagnosticReporter.failure(DiagnosticPoint.NOTIFICATION_CLOUD_TINT,error);}
        cardTint.configure(CloudCardTint.from(cloud));
    }
    private void reload(){ControlCenterConfig previous=config;
        Map<String,?> values;
        try{values=preferences.getAll();}catch(RuntimeException error){values=Map.of();warn(error);}
        config=ControlCenterConfig.from(values);
        if(tileIcons!=null)tileIcons.configure(preferences,config.enabled());
        if(!previous.equals(config))log(Log.INFO,"ControlCenter","Configuration changed: "+config);
        main.post(()->{
            if (glass!=null) glass.configure(config.glassEnabled());
            if(!config.iosShadeBackground())background.resetMaterial();
            media.settingsChanged();
            for(var session:sessions.values())session.settingsChanged();
        });}
    private void safe(Runnable action){try{action.run();}catch(RuntimeException|LinkageError error){warn(error);}}
    private void warn(Throwable error) {
        DiagnosticReporter.report(DiagnosticPoint.CONTROL_CENTER, DiagnosticPoint.State.FAILED);
        DiagnosticReporter.failure(DiagnosticPoint.CONTROL_CENTER, error);
        log(Log.ERROR, "ControlCenter", "Control-center adapter unavailable; native behavior retained", error);
    }
}
