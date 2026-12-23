package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static dev.howard.colorosenhance.dock.DockIcons.find;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;

import android.animation.Animator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.os.PowerManager;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;

/** One attached hotseat. No references survive detachment. */
final class DockHost {
    private static final String BASE="com.android.launcher3.";
    final ViewGroup seat;
    final Drawable silent=new ColorDrawable(0);
    final Activity launcher;
    final Object workspace;
    private final ViewGroup row;
    private final DockIcons icons;
    private final DockTransitions motion;
    private final DockGlass glass;
    private final DockLiveWallpaper live;
    private final DockCompositor compositor;
    private final DockDevice device;
    private DockDevice screen;
    private int windowWidth,windowHeight,windowRotation=-1;
    private boolean depthClear;
    private String reportedDepth;
    private DockTone reportedTone;
    private boolean night;
    private final int[] position=new int[2];
    private final IdentityHashMap<View,Integer> hidden=new IdentityHashMap<>();
    private final Method depth, dragging, rearranging, folderOpen, wallpaper, hotseatIconSize;
    private final Method backgroundBlur, iconBlur;
    private final Method drawerController, drawerProgress, popupOpen, dragController, dragActive;
    private final Field preDrag;
    private final Object normal, overview, modal, split, quickSwitch, drawer, edit, preview, tools, app;
    private final Class<?> searchBox, popupBlur, floatingContainer;
    private ViewGroup dragLayer, floating;
    private View drawerTab;
    private final RectF foreground=new RectF(), bounds=new RectF();
    private final RectF flight=new RectF();
    private View flightIcon;
    private View launchIcon;
    private Opening launch;
    private boolean precise;
    private boolean underOverlay, restoreOverlap;
    private int departing=-1;
    private float coverage=1;
    private final View.OnLayoutChangeListener rowLayout=(v,l,t,r,b,ol,ot,or,ob)->layout();
    private final ViewTreeObserver.OnWindowFocusChangeListener focus=this::focus;
    private final ViewTreeObserver.OnWindowVisibilityChangeListener visibility=this::visibility;
    private final ViewTreeObserver.OnPreDrawListener beforeDraw=this::beforeDraw;
    private final Runnable restoreSkipped=this::resumeIfUnlocked;
    private final BroadcastReceiver screenOff=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                resumeIfUnlocked();
            } else if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                suspendGlass();
            } else if (Intent.ACTION_WALLPAPER_CHANGED.equals(intent.getAction())) {
                compositor.release();
                live.stop();
                seat.invalidate();
            }
        }
    };
    private final WallpaperManager.OnColorsChangedListener colors=(palette,flags)->{
        if ((flags & WallpaperManager.FLAG_SYSTEM)!=0) {
            wallColor=palette==null ? 0 : palette.getPrimaryColor().toArgb();
            checkWallpaper();
            refreshMaterial();
        }
    };
    private WallpaperManager manager;
    private int wallColor;
    private DockConfig c;
    private DockGeometry geometry;
    private DockGlass.Source source;
    private DockLiveWallpaper.Status stream;
    private Object state;
    private DockIcons.Layout iconLayout=new DockIcons.Layout(0,false);
    private boolean listening, broken, moving, active, sleeping, waking;
    private float drawerPosition=1;
    private boolean nativeTransition, reportedTexture, reportedIndependent;
    private float material=1, rowVisibility=1, scaleX=1, scaleY=1, parentAlpha=1;
    private float rowBlur;
    private boolean reportedFocus;
    private float dp;
    private ViewGroup unclipped;
    private boolean unclipSeat, unpadSeat;
    private int shiftedTop, appliedShift;

    DockHost(ViewGroup seat, ViewGroup row, ClassLoader loader) {
        this(seat,row,loader,new DockDepthLayer());
    }

    DockHost(ViewGroup seat, ViewGroup row, ClassLoader loader,DockDepthLayer depthLayer) {
        this.seat=seat;
        device=depthLayer.device;
        screen=device.profile(seat);
        compositor=new DockCompositor(seat,depthLayer);
        this.row=row;
        glass=new DockGlass(new DockBackdrop(seat));
        Context ctx=seat.getContext();
        for(int i=0;i<10 && ctx instanceof ContextWrapper w && !(ctx instanceof Activity);i++)
            ctx=w.getBaseContext();
        launcher=ctx instanceof Activity a?a:null;
        workspace=get(launcher,"getWorkspace");
        depth=find(launcher==null?null:launcher.getClass(),"getDepthController");
        Class<?> controller=resolve(loader,BASE+"uioverrides.states.OplusDepthController");
        backgroundBlur=progressGetter(controller,"getCurrentBlur");
        iconBlur=progressGetter(controller,"getCurrentIconBlur");
        dragging=find(seat.getClass(),"isDragging");
        rearranging=find(seat.getClass(),"isMoving");
        hotseatIconSize=staticMethod(resolve(loader,BASE+"hotseat.animations.HotseatResizeHelper$Companion"),
                "getHotseatIconSize");
        drawerController=find(launcher==null?null:launcher.getClass(),"getAllAppsController");
        drawerProgress=progressGetter(resolve(loader,BASE+"allapps.AllAppsTransitionController"),"getProgress");
        popupOpen=staticMethod(resolve(loader,BASE+"popup.PopupMenuManager"),"hasOpenPopup");
        popupBlur=resolve(loader,BASE+"popup.PopupBlurView");
        floatingContainer=resolve(loader,BASE+"views.FloatingIconViewContainer");
        dragController=find(launcher==null?null:launcher.getClass(),"getDragController");
        Class<?> drag=resolve(loader,BASE+"dragndrop.DragController");
        dragActive=find(drag,"isDraggingBeforeDrop");
        preDrag=preDragField(drag);
        folderOpen=staticMethod(resolve(loader,BASE+"folder.Folder"),"isFolderOpened",
                resolve(loader,BASE+"views.ActivityContext"));
        searchBox=resolve(loader,"com.android.launcher.bottomsearch.BottomSearchBoxContainerView");
        Class<?> material=resolve(loader,BASE+"uioverrides.states.blurdrawable.MaterialBlurAnimHelper");
        wallpaper=staticMethod(material,"getStaticWallpaperBlurBitmap");
        live=new DockLiveWallpaper(seat,material,glass,device);
        Class<?> states=resolve(loader,BASE+"LauncherState");
        normal=constant(states,"NORMAL");
        overview=constant(states,"OVERVIEW");
        modal=constant(states,"OVERVIEW_MODAL_TASK");
        split=constant(states,"OVERVIEW_SPLIT_SELECT");
        quickSwitch=constant(states,"QUICK_SWITCH");
        drawer=constant(states,"ALL_APPS");
        edit=constant(states,"SPRING_LOADED");
        preview=constant(states,"PAGE_PREVIEW");
        tools=constant(states,"TOGGLE_BAR");
        app=constant(states,"BACKGROUND_APP");
        icons=new DockIcons(row,resolve(loader,BASE+"BubbleTextView"),device,
                resolve(loader,BASE+"hotseat.HotseatDividerView"));
        motion=new DockTransitions(seat);
    }

    private static Method progressGetter(Class<?> type,String name) {
        Method getter=find(type,name);
        return getter!=null && getter.getReturnType()==float.class && !Modifier.isStatic(getter.getModifiers())
                ? getter : null;
    }

    private static Field preDragField(Class<?> type) {
        if (type==null) return null;
        try {
            Field f=type.getDeclaredField("mIsInPreDrag");
            if (f.getType()!=boolean.class || Modifier.isStatic(f.getModifiers())) return null;
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {return null;}
    }
    private static Method staticMethod(Class<?> type,String name,Class<?>... args) {
        for(Class<?> arg:args) if(arg==null) return null;
        Method m=find(type,name,args);
        return m!=null && Modifier.isStatic(m.getModifiers()) ? m:null;
    }
    private static Class<?> resolve(ClassLoader loader,String name) {
        try {return Class.forName(name,false,loader);}
        catch (ClassNotFoundException | LinkageError unavailable) {return null;}
    }
    private static Object constant(Class<?> type,String key) {
        if(type!=null) try {
            Field f=type.getField(key);
            if(Modifier.isStatic(f.getModifiers())) return f.get(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {}
        return new Object();
    }
    private static Object get(Object v,String name) {
        return v==null?null:call(find(v.getClass(),name),v);
    }
    private static Object call(Method m,Object receiver,Object... args) {
        if (m==null) return null;
        try {return m.invoke(receiver,args);}
        catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {return null;}
    }
    private void fail(Throwable error) {
        broken=true;
        release();
        DiagnosticReporter.report(DOCK,State.FAILED);
        DiagnosticReporter.failure(DOCK,error);
    }

    void bind(DockConfig config) {
        try {
            release();
            c=config;
            live.configure(config);
            broken=false;
            if (!config.enabled) return;
            if (get(launcher,"getDragLayer") instanceof ViewGroup group) dragLayer=group;
            if (findView(seat.getRootView(),floatingContainer) instanceof ViewGroup group) floating=group;
            motion.configure(c);
            listening=true;
            row.addOnLayoutChangeListener(rowLayout);
            seat.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
            seat.getViewTreeObserver().addOnWindowVisibilityChangeListener(visibility);
            seat.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
            boolean palette=c.get(THEME)==1 || c.on(WALL_TINT);
            if (palette || wantsLive()) {
                try {
                    manager=seat.getContext().getSystemService(WallpaperManager.class);
                    if(manager!=null) {
                        manager.addOnColorsChangedListener(colors,seat.getHandler());
                        if (wantsLive()) {
                            IntentFilter changes=new IntentFilter(Intent.ACTION_SCREEN_OFF);
                    changes.addAction(Intent.ACTION_USER_PRESENT);
                            changes.addAction(Intent.ACTION_WALLPAPER_CHANGED);
                            seat.getContext().registerReceiver(screenOff,changes,Context.RECEIVER_NOT_EXPORTED);
                            live.screenOffRegistered=true;
                        }
                        if (palette) colors.onColorsChanged(manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM),WallpaperManager.FLAG_SYSTEM);
                    }
                } catch (RuntimeException unavailable) {wallColor=0;}
            }
            layout();
        } catch (RuntimeException | LinkageError failure) {fail(failure);}
    }

    void release() {
        active=false;
        depthClear=false;
        reportedDepth=null;
        waking=sleeping=moving=false;
        drawerPosition=1;
        nativeTransition=false;
        dragLayer=floating=null;
        drawerTab=null;
        underOverlay=false;
        departing=-1;
        coverage=1;
        foreground.setEmpty();
        flightIcon=null;
        launchIcon=null;
        launch=null;
        precise=false;
        material=rowVisibility=scaleX=scaleY=parentAlpha=1;
        rowBlur=0;
        compositor.reset();
        live.stop();
        geometry=null;
        source=null;
        if(listening) {
            listening=false;
            row.removeOnLayoutChangeListener(rowLayout);
            ViewTreeObserver tree=seat.getViewTreeObserver();
            if(tree.isAlive()) {
                tree.removeOnWindowFocusChangeListener(focus);
                tree.removeOnWindowVisibilityChangeListener(visibility);
                tree.removeOnPreDrawListener(beforeDraw);
            }
        }
        if(manager!=null) {
            try {manager.removeOnColorsChangedListener(colors);} catch (RuntimeException ignored) {}
            manager=null;
        }
        if (live.screenOffRegistered) {
            live.screenOffRegistered=false;
            try {seat.getContext().unregisterReceiver(screenOff);} catch (RuntimeException ignored) {}
        }
        seat.removeCallbacks(restoreSkipped);
        motion.reset();
        icons.restore();
        restoreBounds();
        glass.release();
        restoreHidden();
        seat.invalidate();
    }

    private void restoreHidden() {
        for (var entry:hidden.entrySet()) if(entry.getKey().getVisibility()==View.INVISIBLE)
            entry.getKey().setVisibility(entry.getValue());
        hidden.clear();
    }

    boolean active() {return active && geometry!=null && !broken;}
    boolean movesIcons() {return active() && (motion.switching() || c.on(SYNC) && motion.frame()!=DockMotion.Frame.IDLE);}
    private void hide(View v) {
        if(v!=null && v.getVisibility()==View.VISIBLE) {
            hidden.putIfAbsent(v,View.VISIBLE);
            v.setVisibility(View.INVISIBLE);
        }
    }
    private static View findView(View parent,Class<?> type) {
        if (type==null || parent==null) return null;
        if (type.isInstance(parent)) return parent;
        if (parent instanceof ViewGroup group) for (int i=0;i<group.getChildCount();i++) {
            View found=findView(group.getChildAt(i),type);
            if(found!=null) return found;
        }
        return null;
    }

    private boolean wantsLive() {
        return c.get(RENDER)==0 && c.on(LIVE) && c.on(HOME);
    }
    private void checkWallpaper() { live.checkWallpaper(manager); }
    private void updateRegion() {
        if (!c.on(INDEPENDENT) || geometry==null) return;
        seat.getLocationOnScreen(position);
        live.region(geometry,position[0],position[1],scaleX,scaleY,dp);
    }
    private boolean nightMode() {
        int mode=seat.getResources().getConfiguration().uiMode;
        return (mode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private void refreshMaterial() {
        if (c==null || !listening) return;
        night=nightMode();
        glass.configure(c,dp,night,wallColor);
        seat.invalidate();
    }

    private void restoreBounds() {
        if (restoreOverlap) {
            if (!seat.getHasOverlappingRendering()) seat.forceHasOverlappingRendering(true);
            restoreOverlap=false;
        }
        if (appliedShift!=0 && seat.getTop()==shiftedTop) seat.offsetTopAndBottom(-appliedShift);
        appliedShift=0;
        if (unclipped!=null) unclipped.setClipChildren(true);
        if (unclipSeat) seat.setClipChildren(true);
        if (unpadSeat) seat.setClipToPadding(true);
        unclipped=null;
        unclipSeat=unpadSeat=false;
    }

    private DockGeometry place(int w,int h,boolean landscape) {
        View root=seat.getRootView();
        int systemIcon=icons.systemSize();
        if (systemIcon<=0 && call(hotseatIconSize,null) instanceof Integer px) systemIcon=px;
        live.sampleTop=0;
        if (!c.on(FREE) || (landscape && screen!=DockDevice.TABLET) || root==seat || root.getHeight()<=h ||
                root.getWidth()<=0 || !(seat.getParent() instanceof ViewGroup parent)) {
            restoreBounds();
            return DockGeometry.fit(c,w,h,dp,iconLayout.count(),0,systemIcon,iconLayout.adaptive());
        }
        // Ignore temporary scale/translation from unlock, swipe and overview animations.
        int left=0,top=0;
        for (View v=seat;v!=root && v.getParent() instanceof View p;v=p) {
            left+=v.getLeft()-p.getScrollX();
            top+=v.getTop()-p.getScrollY();
        }
        DockGeometry g=DockGeometry.fit(c,root.getWidth(),root.getHeight(),dp,iconLayout.count(),
                DockGeometry.screenRadius(root),systemIcon,iconLayout.adaptive());
        if (c.on(LOCAL_SAMPLE)) {
            // Leave headroom for the launcher's native zoom and the unlock displacement.
            live.sampleTop=Math.max(0,(int)(g.y()-Math.max(g.height(),64*dp)));
        }
        // Move the existing touch target with its icons. Keep Launcher's translationY
        // channel free and discard our delta if the parent has already laid it out again.
        if (seat.getTop()!=shiftedTop) appliedShift=0;
        if (c.get(ICON_LAYOUT)!=1 && row.getHeight()>0) {
            int delta=Math.round(g.centerY()-top-row.getTop()-row.getHeight()/2f);
            if (delta!=0) seat.offsetTopAndBottom(delta);
            shiftedTop=seat.getTop();
            appliedShift+=delta;
            top+=delta;
        }
        g=g.offset(-left,-top);
        boolean overflow=g.x()<0 || g.x()+g.width()>w || g.y()<0 || g.y()+g.height()>h ||
                g.centerY()-g.icon()/2<0 || g.centerY()+g.icon()/2>h;
        if (overflow && parent.getClipChildren()) {
            unclipped=parent;
            parent.setClipChildren(false);
        } else if (!overflow && unclipped!=null) {
            unclipped.setClipChildren(true);
            unclipped=null;
        }
        if (seat.getClipChildren()) {unclipSeat=true; seat.setClipChildren(false);}
        if (seat.getClipToPadding()) {unpadSeat=true; seat.setClipToPadding(false);}
        // A partially transparent RenderNode with overlapping content is first
        // flattened to the stock seat's smaller bounds, even with clipChildren
        // disabled. Let the launcher apply alpha to the individual draws.
        if (overflow && seat.getHasOverlappingRendering()) {
            seat.forceHasOverlappingRendering(false);
            restoreOverlap=true;
        } else if (!overflow && restoreOverlap) {
            seat.forceHasOverlappingRendering(true);
            restoreOverlap=false;
        }
        return g;
    }
    private int rotation() {
        Display display=seat.getDisplay();
        return display==null?-1:display.getRotation();
    }

    private boolean windowChanged() {
        View root=seat.getRootView();
        return windowWidth!=root.getWidth() || windowHeight!=root.getHeight() || windowRotation!=rotation() ||
                screen!=device.profile(seat);
    }

    private void updateWindow() {
        View root=seat.getRootView();
        screen=device.profile(seat);
        windowWidth=root.getWidth();
        windowHeight=root.getHeight();
        windowRotation=rotation();
        if (!active) return;
        // The previous crop, frame and flying icon all refer to the old window.
        compositor.reset();
        live.stop();
        glass.dropTexture();
        depthClear=false;
        source=null;
        launch=null;
        launchIcon=flightIcon=null;
        foreground.setEmpty();
        departing=-1;
        precise=false;
    }

    void layout() {
        if(!listening || broken) return;
        try {
            int w=seat.getWidth(),h=seat.getHeight();
            boolean landscape=seat.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
            var next=icons.measure();
            boolean resized=(device==DockDevice.FOLD || next.adaptive() || iconLayout.adaptive()) && windowChanged();
            if (resized) updateWindow();
            if (screen!=DockDevice.TABLET && landscape && compositor.split()) compositor.release();
            boolean inner=device==DockDevice.FOLD && screen==DockDevice.TABLET;
            boolean valid=w>0 && h>0 && w>h && row.getParent()==seat && (!landscape||c.on(inner?INNER_LAND:LAND));
            if(!valid) {
                if (active) {
                    active=false;
                    geometry=null;
                    compositor.release();
                    live.stop();
                    icons.restore();
                    restoreBounds();
                    restoreHidden();
                    motion.reset();
                    glass.release();
                    seat.removeCallbacks(restoreSkipped);
                }
                return;
            }
            if (!active) {
                state=get(get(launcher,"getStateManager"),"getState");
                motion.recents(hideForRecents(state),false);
                motion.show(showIn(state),false);
            }
            boolean changed=active && !resized && iconLayout.count()!=next.count();
            iconLayout=next;
            dp=seat.getResources().getDisplayMetrics().density;
            active=true;
            moving=isMoving();
            geometry=place(w,h,landscape);
            if (changed || motion.width()!=geometry.width()) motion.resize(geometry.width(),changed);
            if (c.on(HIDE_SEARCH)) {
                if (get(seat,"getQsb") instanceof View qsb) hide(qsb);
                if (hidden.keySet().stream().noneMatch(v->searchBox!=null && searchBox.isInstance(v)))
                    hide(findView(seat.getRootView(),searchBox));
            }
            if (c.on(HIDE_DOTS) && get(workspace,"getPageIndicator") instanceof View dots) hide(dots);
            if (moving) icons.restore();
            else icons.apply(geometry,c,dp,iconLayout);
            refreshMaterial();
        } catch(RuntimeException | LinkageError failure) {fail(failure);}
    }

    void returnTarget(View icon,RectF out) {
        if (active() && !moving && c.get(ICON_LAYOUT)!=1 && row.getParent()==seat && !isMoving())
            icons.returnTarget(icon,dragLayer,geometry,out);
    }

    // Only immutable snapshots cross from the animation thread to pre-draw.
    // A location query alone is not proof that the icon was launched.
    static final class Opening {
        private final RectF origin;
        private volatile RectF projected;

        Opening(RectF start) { origin=new RectF(start); }

        RectF bounds(boolean atOrigin) {
            RectF frame=projected;
            return frame==null && atOrigin ? origin : frame;
        }

        void project(RectF start,RectF current) {
            if (origin.equals(start) && !current.isEmpty() &&
                    Float.isFinite(current.left+current.top+current.right+current.bottom))
                projected=new RectF(current);
        }
    }

    Opening launchTarget(View icon,RectF start) {
        if (!active() || moving || sleeping || compositor.split() || !c.on(COMPOSITOR) || !wantsLive() ||
                icon.getParent()!=row || start.isEmpty()) return null;
        launchIcon=icon;
        return launch=new Opening(start);
    }

    void iconFrame(View icon,RectF rect) {
        if (!active() || moving || sleeping || compositor.split() || icon.getParent()!=row || !c.on(COMPOSITOR)) return;
        if (rect.isEmpty() || !Float.isFinite(rect.left+rect.top+rect.right+rect.bottom)) return;
        launch=null;
        launchIcon=null;
        if (flightIcon!=icon || !flight.equals(rect)) {
            flightIcon=icon;
            flight.set(rect);
            seat.invalidate();
        }
    }

    private boolean isMoving() {
        boolean spring=Boolean.TRUE.equals(call(rearranging,seat));
        if (!spring && !Boolean.TRUE.equals(call(dragging,seat))) return false;
        // The hotseat enters drag mode as soon as the shortcut popup is requested.
        // Only release our transforms on a real drag, through the final native spring.
        if (Boolean.TRUE.equals(call(popupOpen,null))) return false;
        // isDraggingBeforeDrop goes false before onDragEnd releases the row.
        if (spring || moving) return true;
        Object controller=call(dragController,launcher);
        if (controller==null) return true;
        if (preDrag!=null) try {
            if (preDrag.getBoolean(controller)) return false;
        } catch (IllegalAccessException | RuntimeException ignored) {}
        return !Boolean.FALSE.equals(call(dragActive,controller));
    }

    // The popup flag clears before the reverse fade ends. The blur view stays
    // attached to this launcher's drag layer throughout both fades.
    static View overlayView(ViewGroup parent,Class<?> type) {
        if (parent==null || type==null) return null;
        for (int i=parent.getChildCount()-1;i>=0;i--) {
            View child=parent.getChildAt(i);
            if (type.isInstance(child) && child.getVisibility()==View.VISIBLE) return child;
        }
        return null;
    }

    private boolean editing(Object scene) { return scene==edit || scene==preview || scene==tools; }

    private boolean glassScene(Object scene) {
        return scene==normal || scene==app || scene==drawer || editing(scene);
    }

    // The app's travelling icon is drawn outside the hotseat. Its actual
    // transformed child can cross the glass even after Launcher reports HOME.
    static void foregroundBounds(ViewGroup group,RectF out,int[] location) {
        out.setEmpty();
        if (group==null || group.getVisibility()!=View.VISIBLE || group.getAlpha()<=0) return;
        for (int i=0;i<group.getChildCount();i++) {
            View v=group.getChildAt(i);
            if (v.getVisibility()!=View.VISIBLE || v.getAlpha()<=0) continue;
            v.getLocationInWindow(location);
            float w=v.getWidth()*v.getScaleX(), h=v.getHeight()*v.getScaleY();
            if (w>0 && h>0 && Float.isFinite(w+h))
                out.union(location[0],location[1],location[0]+w,location[1]+h);
        }
    }
    private boolean isRecents(Object next) {
        return next==overview || next==modal || next==split || next==quickSwitch;
    }
    private boolean hideForRecents(Object next) {return !c.on(RECENTS) && isRecents(next);}
    private boolean showIn(Object next) {
        return next==app ? !c.on(LAUNCH) : isRecents(next) ? c.on(RECENTS) :
                next==drawer ? c.on(DRAWER) : editing(next) ? c.on(EDIT) : c.on(HOME);
    }
    void scene(Object next,boolean start) {
        if (!active() || next==state) return;
        Object previous=state;
        state=next;
        if (next!=normal) {
            live.stop();
            motion.cancelMotion();
        }
        boolean entering=hideForRecents(next), leaving=hideForRecents(previous);
        if (!glassScene(next)) compositor.hide();
        if (entering || next==app) glass.pauseRegion(true);
        if (entering || leaving) {
            if (entering && leaving) return;
            boolean home=entering ? previous==normal : next==normal;
            // Keep the home plate drawn under the same transform as its icons, including a reversal.
            motion.show(entering ? home && c.on(HOME) : showIn(next),false);
            motion.recents(entering,home);
            DiagnosticReporter.detail(DOCK_MOTION,State.ACTIVE,entering?"recents enter":
                    home?"recents home":"recents exit");
            return;
        }
        if (next!=normal) motion.recents(false,false);
        boolean animate=start && (next==app ? c.on(LAUNCH):previous==app ? c.on(RETURN):c.on(EDIT_ANIM));
        // Drawer position already includes the native easing and reversal.
        motion.show(showIn(next),animate && next!=drawer && previous!=drawer);
    }
    private void suspendGlass() {
        waking=false;
        sleeping=true;
        depthClear=false;
        compositor.release();
        glass.pauseRegion(true);
        live.stop();
        seat.invalidate();
    }

    private void resumeIfUnlocked() {
        if (!active() || !sleeping || seat.getWindowVisibility()!=View.VISIBLE) return;
        Context ctx=seat.getContext();
        if (!DockWallpaperLayer.unlocked(ctx.getSystemService(PowerManager.class),
                ctx.getSystemService(KeyguardManager.class))) return;
        // The Java SurfaceControl can survive replacement of its underlying layer.
        // Never reuse the scene attachment or a transient registration failure.
        waking=sleeping=false;
        seat.removeCallbacks(restoreSkipped);
        compositor.reset();
        motion.wakeIfSkipped();
        checkWallpaper();
        refreshMaterial();
    }

    void sleep(Object controller) {
        if (!active() || launcher==null || call(depth,launcher)!=controller) return;
        suspendGlass();
        if (state==normal) motion.sleep();
        seat.removeCallbacks(restoreSkipped);
        seat.postDelayed(restoreSkipped,2000);
    }
    void unlock(Animator animator) {
        if(!active()) return;
        if (motion.follows(animator)) return;
        suspendGlass();
        waking=true;
        seat.removeCallbacks(restoreSkipped);
        if(state==normal) motion.unlock(animator);
        else motion.cancelMotion();
        resumeIfUnlocked();
        if (sleeping) seat.postDelayed(restoreSkipped,500);
    }
    private void visibility(int value) {
        if (value!=View.VISIBLE) {
            compositor.hide();
            glass.pauseRegion(true);
            live.stop();
        }
        else if (active()) {
            resumeIfUnlocked();
            checkWallpaper();
            seat.invalidate();
        }
    }
    private void focus(boolean hasFocus) {
        if(!active()) return;
        if(hasFocus) {
            resumeIfUnlocked();
            checkWallpaper();
            Object current=get(get(launcher,"getStateManager"),"getState");
            if (current!=null && (isRecents(current) || isRecents(state))) scene(current,false);
            if (!sleeping) motion.wakeIfSkipped();
            if (state==normal && !sleeping && !isMoving()) layout();
            else refreshMaterial();
        } else {
            glass.pauseRegion(true);
            live.stop();
            seat.invalidate();
        }
    }

    private static float progress(Object controller,Method getter) {
        return controller!=null && call(getter,controller) instanceof Float f ? DockMotion.progressValue(f) : 0;
    }

    private float drawerProgress() {
        if (drawerProgress!=null && (state==drawer || state==normal)) {
            Object controller=call(drawerController,launcher);
            if (controller!=null && call(drawerProgress,controller) instanceof Float p && Float.isFinite(p))
                return Math.clamp(p,0f,1f);
        }
        return state==drawer?0:1;
    }

    // The sliding tab and every app below it are foreground content. The
    // controller's progress can include an offset for insets and search.
    private void drawerBounds(float progress) {
        View root=seat.getRootView();
        if (drawerTab==null || !drawerTab.isAttachedToWindow()) {
            Object apps=get(launcher,"getAppsView");
            drawerTab=get(apps,"getCategoryTabView") instanceof View v ? v : null;
        }
        float top=root.getHeight()*progress;
        if (drawerTab!=null && drawerTab.isShown() && drawerTab.getRootView()==root && drawerTab.getHeight()>0) {
            drawerTab.getLocationInWindow(position);
            top=position[1]-drawerTab.getHeight()*.2f;
        }
        bounds.set(0,top,root.getWidth(),root.getHeight());
    }

    // Gesture transforms can run before LauncherState changes and without re-recording
    // Hotseat.onDraw. Observe traversals, including those where an ancestor skips the seat.
    private boolean beforeDraw() {
        try {
            // A 180 degree turn need not cause a layout pass.
            if ((device!=DockDevice.PHONE || iconLayout.adaptive()) && listening && windowChanged()) layout();
            if (!active()) return true;
            // Launcher can handle a configuration change without recreating the hotseat.
            if (night!=nightMode()) refreshMaterial();
            if (waking) {
                resumeIfUnlocked();
                if (sleeping && motion.unlocking() && seat.isShown()) seat.postInvalidateOnAnimation();
            }
            // Child-only reorder animations can finish without another seat layout.
            // Never write icon transforms during the launcher spring.
            if (moving!=isMoving()) layout();
            if (!active()) return true;
            if (!moving && !sleeping && (state==normal || state==edit) && !motion.unlocking() && !motion.switching() &&
                    c.get(ICON_LAYOUT)!=1 && icons.displaced() && !Boolean.TRUE.equals(call(popupOpen,null))) {
                if (iconLayout.adaptive() || !iconLayout.equals(icons.measure())) layout();
                else icons.apply(geometry,c,dp,iconLayout);
            }
            float position=drawerProgress();
            if (position!=drawerPosition) {
                drawerPosition=position;
                seat.invalidate();
            }
            View veil=overlayView(dragLayer,popupBlur);
            boolean popup=veil!=null || Boolean.TRUE.equals(call(popupOpen,null));
            boolean overlay=popup || position<1 || state==drawer || editing(state);
            float visible=veil==null ? (popup?0:1) : Math.clamp(1-veil.getAlpha(),0,1);
            boolean splitDepth=compositor.split();
            if (splitDepth) bounds.setEmpty();
            else if (position<1 && !motion.unlocking()) drawerBounds(position);
            else if (overlay || motion.unlocking()) bounds.setEmpty();
            else foregroundBounds(floating,bounds,this.position);
            int slot=splitDepth || overlay || moving || motion.unlocking() ? -1 : icons.departingSlot();
            if ((slot<0 && departing>=0) || overlay || moving || motion.unlocking()) {
                launch=null;
                launchIcon=null;
            }
            boolean follow=!sleeping && !overlay && (state==normal || state==app || hideForRecents(state));
            Object controller=follow && (backgroundBlur!=null || iconBlur!=null) ? call(depth,launcher) : null;
            Object rawBlur=controller==null?null:call(backgroundBlur,controller);
            float blur=rawBlur instanceof Float f?DockMotion.progressValue(f):0;
            float iconAmount=progress(controller,iconBlur);
            // Record only the root blur here. Window focus can lag the first
            // authenticated unlock draw and is checked when attaching the lens.
            boolean clear=state==normal && rawBlur instanceof Float value && value==0f;
            if (clear && !depthClear && !splitDepth && c.on(COMPOSITOR)) seat.invalidate();
            depthClear=clear;
            // Launcher can hide the original before the spring publishes its
            // first rectangle. Until motion actually begins the row still
            // covers the glyph; a full-height slot would flash a dark notch.
            boolean atOrigin=slot>=0 && state==normal && controller!=null && iconBlur!=null &&
                    seat.hasWindowFocus() && blur==0 && iconAmount==0;
            RectF projection=launch==null ? null : launch.bounds(atOrigin);
            boolean opening=projection!=null && icons.occupies(launchIcon,slot);
            boolean following=opening || icons.occupies(flightIcon,slot);
            // The container includes the full animation buffer, even when
            // most of it is transparent. Only guard the projected icon.
            if (opening) bounds.set(projection);
            else if (following) bounds.set(flight);
            else if (atOrigin && bounds.isEmpty()) slot=-1;
            if (!following || opening) flightIcon=null;
            if (following!=precise || slot!=departing || visible!=coverage || overlay!=underOverlay || !foreground.equals(bounds)) {
                if (following!=precise) android.util.Log.i("ColorOSEnhanceDock",
                        following ? (opening?"open bounds=true":"return bounds=true") : "projection released");
                precise=following;
                departing=slot;
                coverage=visible;
                underOverlay=overlay;
                foreground.set(bounds);
                seat.invalidate();
            }
            float rowAlpha=row.getVisibility()==View.VISIBLE ? row.getAlpha() : 0;
            float next=follow ? DockMotion.material(blur,iconAmount,rowAlpha) : rowAlpha;
            boolean transition=state==app || hideForRecents(state) || blur>0 || iconAmount>0 ||
                    !seat.hasWindowFocus() || !seat.isShown() || seat.getWindowVisibility()!=View.VISIBLE ||
                    rowAlpha<.999f;
            float sx=1, sy=1, hierarchy=1;
            for (View v=seat;v!=null;v=v.getParent() instanceof View parent ? parent : null) {
                sx*=v.getScaleX();
                sy*=v.getScaleY();
                hierarchy*=v.getAlpha();
                transition|=v.getAlpha()<.999f || Math.abs(v.getScaleX()-1)>.001f ||
                        Math.abs(v.getScaleY()-1)>.001f;
            }
            // Withdraw sampled buffers even if an ancestor skips the next draw.
            // A compositor child follows the visible seat across focus changes.
            if (!seat.isShown() || (!motion.unlocking() && hierarchy*rowAlpha<=0) || seat.getWindowVisibility()!=View.VISIBLE)
                compositor.hide();
            if (transition && !nativeTransition) {
                live.stop();
                glass.pauseRegion(true);
            }
            if (transition!=nativeTransition || rowVisibility!=rowAlpha || material!=next || rowBlur!=iconAmount ||
                    scaleX!=sx || scaleY!=sy ||
                    hierarchy!=parentAlpha || compositor.moved(seat)) {
                parentAlpha=hierarchy;
                scaleX=sx;
                scaleY=sy;
                nativeTransition=transition;
                material=next;
                rowBlur=iconAmount;
                rowVisibility=rowAlpha;
                seat.invalidate();
            }
        } catch (RuntimeException | LinkageError error) {fail(error);}
        return true;
    }
    private void transform(Canvas canvas) {
        DockMotion.Frame frame=motion.frame();
        canvas.translate(0,frame.dy());
        if(frame.scale()!=1) canvas.scale(frame.scale(),frame.scale(),
                geometry.x()+geometry.width()/2,geometry.centerY());
    }
    void transformIcons(Canvas canvas) {
        transform(canvas);
        if (motion.frame().alpha()<=0) canvas.clipRect(0,0,0,0);
        else if (motion.frame().alpha()<1) canvas.saveLayerAlpha(0,0,seat.getWidth(),seat.getHeight(),
                Math.clamp(Math.round(255*motion.frame().alpha()),0,255));
    }

    boolean paint(Canvas canvas,Drawable original) {
        int save=canvas.save();
        try {
            if (!active()) return false;
            boolean inDrawer=drawerPosition<1 || state==drawer;
            float opacity=inDrawer ? DockMotion.drawer(drawerPosition,c.on(HOME),c.on(DRAWER)) : motion.opacity();
            if (inDrawer) original=null;
            if (opacity<=0 || motion.frame().alpha()<=0 || iconLayout.count()==0 && !c.on(EMPTY)
                    || (!c.on(FOLDER) && launcher!=null && Boolean.TRUE.equals(call(folderOpen,null,launcher)))) {
                live.stop();
                compositor.hide();
                glass.hide();
                return true;
            }
            View root=seat.getRootView();
            int width=root.getWidth(),height=root.getHeight();
            boolean unlock=motion.unlocking();
            transform(canvas);
            // The parent alpha and blur reported on the UI thread can still
            // describe the locked scene. During unlock the visible render node
            // controls the independent layer, including its first visible frame.
            // Behind sees the wallpaper after Launcher blur. Only the fallback
            // texture path needs separate blur-based attenuation.
            float weight=unlock?1:rowVisibility*parentAlpha*(original==null || underOverlay?1:original.getAlpha()/255f);
            boolean supported=screen.supportsWindow(width,height);
            boolean composed=canvas.isHardwareAccelerated() && supported && !sleeping &&
                    glassScene(state) && c.curved() && wantsLive() && c.on(COMPOSITOR) &&
                    live.screenOffRegistered && compositor.show(depthClear,c,glass.tone(),geometry,motion.width(),motion.frame(),
                        scaleX,scaleY,dp,opacity*weight*motion.frame().alpha(),
                            iconLayout.count(),icons.dividers(),!moving && c.get(ICON_LAYOUT)!=1 && c.get(LABEL)==0,
                            coverage,foreground,departing,precise,unlock?0:rowBlur,unlock?canvas:null);
            if (!composed && canvas.isHardwareAccelerated()) compositor.hide();
            boolean system=sleeping || unlock || underOverlay || inDrawer || nativeTransition || !seat.hasWindowFocus() || hideForRecents(state) ||
                    state==app || motion.switching() || opacity<1 || motion.frame().alpha()<1;
            if (canvas.isHardwareAccelerated()) {
                boolean enabled=!composed && !system && state==normal && wantsLive() && !sleeping && supported &&
                        glass.canStream(c.on(INDEPENDENT));
                if (enabled) updateRegion();
                live.request(enabled,DockConfig.liveRadius(dp,c.blur()),c.on(HOLD));
            }
            Bitmap texture=null;
            float liveMix=-1;
            boolean outside=false;
            if (!system && live.isLive() && canvas.isHardwareAccelerated()) {
                seat.getLocationOnScreen(position);
                long now=SystemClock.uptimeMillis();
                texture=live.current(geometry,position[0],position[1],now,scaleX,scaleY);
                outside=texture==null && (live.status()==DockLiveWallpaper.Status.STREAMING ||
                        live.status()==DockLiveWallpaper.Status.HELD);
                if (texture!=null) {
                    int ms=android.animation.ValueAnimator.areAnimatorsEnabled()?c.get(LIVE_FADE):0;
                    liveMix=live.weight(now)*live.reveal(now,ms);
                    position[0]-=live.area.left;
                    position[1]-=live.area.top;
                    width=live.area.width();
                    height=live.area.height();
                }
            } else if (!system && c.get(RENDER)==0 && (!wantsLive() || live.status()==DockLiveWallpaper.Status.STATIC)
                    && call(wallpaper,null) instanceof Bitmap bitmap && !bitmap.isRecycled() &&
                    (screen!=DockDevice.TABLET || width<height || DockLiveWallpaper.fits(bitmap,width,height))) {
                texture=bitmap;
                seat.getLocationInWindow(position);
            }
            glass.pauseRegion(composed || system || outside);
            float sx=liveMix>=0 ? scaleX : 1, sy=liveMix>=0 ? scaleY : 1;
            DockGlass.Source next=glass.draw(canvas,geometry,motion.width(),opacity*(composed?rowVisibility:material),motion.frame(),original,
                    texture,position[0]/sx,position[1]/sy,width/sx,height/sy,liveMix,composed);
            boolean sampled=next==DockGlass.Source.LIVE && liveMix>0;
            String depthStatus=compositor.depthStatus();
            boolean layerChanged=!depthStatus.equals(reportedDepth) || reportedTone!=glass.tone();
            if (source!=next || stream!=live.status() || reportedFocus!=seat.hasWindowFocus() || layerChanged ||
                    sampled!=reportedTexture || reportedIndependent!=live.independent() || live.takeSummary()) {
                if (c.on(COMPOSITOR) && (reportedFocus!=seat.hasWindowFocus() || source!=next || layerChanged))
                    android.util.Log.i("ColorOSEnhanceDock","plate="+compositor.status()+" focus="+seat.hasWindowFocus()+
                            " row="+rowVisibility+" fallback="+material+" weight="+weight+" coverage="+coverage+" depth="+depthStatus+
                            " tone="+glass.tone()+" theme="+c.get(THEME));
                reportedTone=glass.tone();
                reportedDepth=depthStatus;
                reportedFocus=seat.hasWindowFocus();
                reportedIndependent=live.independent();
                source=next;
                stream=live.status();
                reportedTexture=sampled;
                DiagnosticReporter.report(DOCK,State.ACTIVE);
                boolean fallback=live.isLive() && source!=DockGlass.Source.LIVE &&
                        source!=DockGlass.Source.TRANSITION &&
                        stream!=DockLiveWallpaper.Status.WAITING;
                State status=glass.degraded(source) || fallback ? State.PARTIAL:State.ACTIVE;
                DiagnosticReporter.report(DOCK_MATERIAL,status);
                DiagnosticReporter.detail(DOCK_MATERIAL,status,glass.details(source)+" live="+stream+
                        (device==DockDevice.FOLD?(screen==DockDevice.TABLET?" inner=":" cover=")+
                                windowWidth+"x"+windowHeight+" rotation="+windowRotation:
                                device==DockDevice.TABLET?" tablet="+windowWidth+"x"+windowHeight+" rotation="+windowRotation:"")+
                        " blur="+c.get(BLUR)+" focus="+reportedFocus+" compositor="+compositor.status()+" depth="+depthStatus+
                        " age="+live.age(SystemClock.uptimeMillis())+" mix="+Math.max(0,Math.round(100*liveMix))+
                        " local="+live.local()+" area="+live.area.width()+"x"+live.area.height()+live.samplingDetails());
            }
            return true;
        } catch(RuntimeException | LinkageError failure) {
            fail(failure);return false;
        } finally {canvas.restoreToCount(save);}
    }
}
