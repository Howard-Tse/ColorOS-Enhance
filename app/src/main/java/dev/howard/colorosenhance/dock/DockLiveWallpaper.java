package dev.howard.colorosenhance.dock;

import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.view.Display;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;

/** UI thread. Factory bitmaps are borrowed, independent bitmaps are immutable GPU snapshots. */
final class DockLiveWallpaper {
    enum Status { OFF, CHECKING, STATIC, UNSUPPORTED, WAITING, STREAMING, HELD, STALE, NO_STREAM, BAD_FRAME }
    static final long MAX_AGE_MS=400;
    static final long FADE_MS=120;
    private static final long FIRST_CHECK_MS=760;
    private final View seat;
    private final DockDevice device;
    private final Class<?> helper;
    private final DockGlass glass;
    private final Runnable start=this::open;
    private final Runnable expire=this::expire;
    private final Runnable timeout=this::timeout;
    private final Runnable stop=this::stop;
    private final Runnable confirm=this::confirm;
    private final Runnable fullArea=this::retryFullArea;
    private DockPostEffect factory;
    private DockSampler sampler;
    private Rect requested;
    private boolean independent, preferContainer;
    private int rate,divisor;
    private String fallback;
    private int radius, attempts, wallpaperId, frameWidth, frameHeight;
    private long last=-1, revealAt=-1;
    private boolean live, hold, retried;
    boolean screenOffRegistered;
    int sampleTop;
    private boolean rejectLocal;
    private Status status=Status.OFF;
    final Rect area=new Rect();
    private Bitmap frame, first;

    DockLiveWallpaper(View seat,Class<?> helper,DockGlass glass) {
        this(seat,helper,glass,DockDevice.CURRENT);
    }

    DockLiveWallpaper(View seat,Class<?> helper,DockGlass glass,DockDevice device) {
        this.device=device;
        this.seat=seat;
        this.helper=helper;
        this.glass=glass;
    }

    Status status() { return status; }
    boolean isLive() { return live; }
    boolean local() { return factory!=null && factory.local; }
    boolean independent() { return sampler!=null; }
    boolean takeSummary() { return sampler!=null && sampler.takeSummary(); }
    String samplingDetails() {
        return sampler!=null ? " sampling=independent"+sampler.details()+" divisor="+divisor :
                fallback!=null ? " independentFallback="+fallback : "";
    }

    void configure(DockConfig config) {
        independent=config.on(DockOption.INDEPENDENT);
        preferContainer=config.on(DockOption.WALL_CONTAINER);
        rate=config.get(DockOption.SAMPLE_RATE);
        divisor=config.get(DockOption.SAMPLE_SCALE)==1?2:4;
        requested=null;
        fallback=null;
    }

    void region(DockGeometry g,int x,int y,float sx,float sy,float dp) {
        if (!independent) return;
        View root=seat.getRootView();
        Rect box=new Rect((int)Math.floor(x+g.x()*sx),(int)Math.floor(y+g.y()*sy),
                (int)Math.ceil(x+(g.x()+g.width())*sx),(int)Math.ceil(y+(g.y()+g.height())*sy));
        // Reserve motion and filter margins. Keep one stable crop through small gesture changes.
        if (requested!=null && requested.right<=root.getWidth() && requested.bottom<=root.getHeight()
                && requested.contains(box)) return;
        requested=DockSampler.region(box,root.getWidth(),root.getHeight(),Math.round(36*dp),device.profile(seat));
        if (sampler!=null) {
            if (requested==null) fallback("region");
            else sampler.move(requested);
        }
    }
    long age(long now) { return frame==null ? -1 : Math.max(0,now-last); }

    private boolean visible() {
        Display display=seat.getDisplay();
        DockDevice screen=device.profile(seat);
        return seat.isAttachedToWindow() && seat.hasWindowFocus() && seat.isShown() &&
                seat.getWindowVisibility()==View.VISIBLE && display!=null &&
                (screen!=DockDevice.TABLET || display.getDisplayId()==Display.DEFAULT_DISPLAY) &&
                screen.supportsRotation(display.getRotation());
    }

    void request(boolean enabled,int pixels,boolean keep) {
        if (!enabled || !visible()) {
            if (status!=Status.OFF) stop();
            return;
        }
        View root=seat.getRootView();
        if (status!=Status.OFF && pixels==radius && keep==hold &&
                ((frame==null && first==null) || root.getWidth()==frameWidth && root.getHeight()==frameHeight)) return;
        if (status!=Status.OFF) close();
        radius=pixels;
        hold=keep;
        status=Status.CHECKING;
        seat.post(start);
    }

    void checkWallpaper(WallpaperManager manager) {
        if (status==Status.OFF || status==Status.CHECKING) return;
        try {
            if (manager==null || manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)!=wallpaperId ||
                    (manager.getWallpaperInfo()!=null)!=isLive()) {
                stop();
                seat.invalidate();
            }
        } catch (RuntimeException ignored) {
            if (sampler!=null) stop();
        }
    }

    private void fallback(String reason) {
        if (sampler==null) return;
        disconnect();
        if ("hidden".equals(reason) || !visible()) {stop();return;}
        fallback=reason;
        status=Status.CHECKING;
        seat.post(start);
        seat.invalidate();
    }

    private void sample(Context context,int id,int width,int height) {
        int resolution=divisor;
        boolean container=preferContainer;
        sampler=new DockSampler(()->new DockWallpaperLayer(context,id,width,height,resolution,container),
                new DockSampler.Listener() {
                    @Override public boolean visible() {
                        View root=seat.getRootView();
                        return DockLiveWallpaper.this.visible() && root.getWidth()==width &&
                                root.getHeight()==height && seat.getDisplay().getDisplayId()==Display.DEFAULT_DISPLAY;
                    }
                    @Override public void ready(Bitmap bitmap,Rect region,long sampledAt) {
                        area.set(region);
                        frameWidth=width;
                        frameHeight=height;
                        frame=bitmap;
                        last=sampledAt;
                        status=Status.STREAMING;
                        glass.newFrame();
                        seat.invalidate();
                    }
                    @Override public void failed(String reason) { fallback(reason); }
                },rate);
        status=Status.WAITING;
        sampler.start(requested);
    }

    private void open() {
        if (!visible()) { stop(); return; }
        try {
            Context context=seat.getContext();
            WallpaperManager manager=context.getSystemService(WallpaperManager.class);
            if (manager==null) { status=Status.UNSUPPORTED; return; }
            int id=manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            live=manager.getWallpaperInfo()!=null;
            wallpaperId=id;
            if (!live) { status=Status.STATIC; return; }
            PowerManager power=context.getSystemService(PowerManager.class);
            KeyguardManager lock=context.getSystemService(KeyguardManager.class);
            boolean unlocked=DockWallpaperLayer.unlocked(power,lock);
            View root=seat.getRootView();
            if (unlocked && independent && fallback==null && screenOffRegistered && requested!=null &&
                    seat.getDisplay().getDisplayId()==Display.DEFAULT_DISPLAY) {
                sample(context,id,root.getWidth(),root.getHeight());
                return;
            }
            if (helper==null) { status=Status.UNSUPPORTED; return; }
            SurfaceControl surface=DockPostEffect.surface(seat);
            if (surface==null || !unlocked) {
                if (++attempts<=6) seat.postDelayed(start,180);
                else status=Status.UNSUPPORTED;
                return;
            }
            status=Status.WAITING;
            seat.postDelayed(timeout,retried?2200:FIRST_CHECK_MS);
            Rect region=!rejectLocal && sampleTop>0 && sampleTop<root.getHeight()-4 ?
                    new Rect(0,sampleTop,root.getWidth(),root.getHeight()) : null;
            try {
                factory=new DockPostEffect(helper,context,surface,radius,region,this::receive);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                if (region==null) throw error;
                rejectLocal=true;
                factory=new DockPostEffect(helper,context,surface,radius,this::receive);
            }
            if (local() && status==Status.BAD_FRAME) seat.post(fullArea);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            disconnect();
            status=Status.UNSUPPORTED;
        } finally {
            seat.invalidate();
        }
    }

    // Never unlink a listener while ColorOS is iterating its callback list.
    private void retryFullArea() {
        if (!local()) return;
        rejectLocal=true;
        disconnect();
        status=Status.CHECKING;
        seat.post(start);
        seat.invalidate();
    }

    private void receive(Bitmap bitmap,Rect crop,int rotation) {
        // Do not queue a borrowed buffer or mutate the OEM listener list during delivery.
        if (Looper.myLooper()!=Looper.getMainLooper()) return;
        try {
            if (!visible()) { seat.post(stop); return; }
            View root=seat.getRootView();
            accept(bitmap,crop,rotation,root.getWidth(),root.getHeight(),SystemClock.uptimeMillis());
            if (local() && status==Status.BAD_FRAME) {
                seat.removeCallbacks(fullArea);
                seat.post(fullArea);
            }
            // The factory has finished publishing ContentImage on the next main-loop turn.
            if (first!=null) {
                seat.removeCallbacks(confirm);
                seat.post(confirm);
            }
        } catch (RuntimeException | LinkageError failure) {
            seat.post(stop);
        }
    }

    private void confirm() {
        if (!visible() || status!=Status.WAITING || first==null) return;
        checkWallpaper(seat.getContext().getSystemService(WallpaperManager.class));
        if (holdSingleFrame()) {
            seat.removeCallbacks(timeout);
            seat.invalidate();
        }
    }

    static boolean fits(Bitmap bitmap,int width,int height) {
        return width>0 && height>0 &&
                Math.abs((double)bitmap.getWidth()*height/(bitmap.getHeight()*(double)width)-1)<=.05;
    }

    void accept(Bitmap bitmap,Rect crop,int rotation,int width,int height,long now) {
        if (crop==null || crop.isEmpty()) area.set(0,0,width,height);
        else area.set(crop);
        // Only use frames already in the current window's coordinate system.
        DockDevice screen=device.profile(seat);
        boolean aligned=rotation==Surface.ROTATION_0 || screen==DockDevice.TABLET &&
                seat.getDisplay()!=null && rotation==seat.getDisplay().getRotation();
        if (!aligned || bitmap==null || bitmap.isRecycled() ||
                area.isEmpty() || (width>height && screen!=DockDevice.TABLET) || area.left<0 || area.top<0 ||
                area.right>width || area.bottom>height ||
                !fits(bitmap,area.width(),area.height())) {
            if (status!=Status.BAD_FRAME) {
                clear();
                status=Status.BAD_FRAME;
                seat.removeCallbacks(timeout);
                seat.postDelayed(timeout,3000);
                seat.postInvalidateOnAnimation();
            }
            return;
        }
        // A single reply is not a stream. Check its ownership on the next main-loop turn.
        boolean resumed=frame!=null && hold && frameWidth==width && frameHeight==height;
        if (last<0 || now-last>=MAX_AGE_MS && !resumed) {
            boolean waiting=status==Status.WAITING;
            clear();
            last=now;
            first=hold?bitmap:null;
            frameWidth=width;
            frameHeight=height;
            status=Status.WAITING;
            if (!waiting) {
                seat.removeCallbacks(timeout);
                seat.postDelayed(timeout,FIRST_CHECK_MS);
            }
            seat.postInvalidateOnAnimation();
            return;
        }
        if (now==last && frame==null) {
            first=hold?bitmap:null;
            return;
        }
        first=null;
        last=now;
        if (frame==null || status==Status.HELD) {
            seat.removeCallbacks(timeout);
            seat.removeCallbacks(expire);
            seat.postDelayed(expire,MAX_AGE_MS-FADE_MS);
        }
        status=Status.STREAMING;
        frameWidth=width;
        frameHeight=height;
        frame=bitmap;
        glass.newFrame();
        // Already on the UI thread. Coalesce multiple deliveries into the next traversal
        // without first posting another animation callback.
        seat.invalidate();
    }

    Bitmap current(DockGeometry g,int x,int y,long now) {
        return current(g,x,y,now,1,1);
    }

    Bitmap current(DockGeometry g,int x,int y,long now,float sx,float sy) {
        if (frame==null) return null;
        if (frame.isRecycled() || (status==Status.HELD || now-last>=MAX_AGE_MS) && !canHold()) {
            clear();
            status=Status.STALE;
            return null;
        }
        if (!(sx>0 && sy>0) || !Float.isFinite(sx) || !Float.isFinite(sy)) return null;
        float left=Math.max(0,x+g.x()*sx), top=Math.max(0,y+g.y()*sy);
        float right=Math.min(frameWidth,x+(g.x()+g.width())*sx);
        float bottom=Math.min(frameHeight,y+(g.y()+g.height())*sy);
        if (right<=left || bottom<=top) return null;
        if (area.left>left || area.top>top || area.right<right || area.bottom<bottom) {
            if (local()) {
                seat.removeCallbacks(fullArea);
                seat.post(fullArea);
            }
            revealAt=-1;
            return null;
        }
        return frame;
    }

    // Only start the fade when there is a fresh, usable frame.
    float reveal(long now,int duration) {
        if (duration<=0) return 1;
        if (revealAt<0) revealAt=now;
        float t=Math.clamp((now-revealAt)/(float)duration,0f,1f);
        if (t<1) seat.postInvalidateOnAnimation();
        return t*t*(3-2*t);
    }

    private boolean canHold() { return hold && (sampler!=null || factory!=null && factory.owns(frame)); }

    // Only fade if we cannot keep the factory's current image.
    float weight(long now) {
        if (frame==null || frame.isRecycled()) return 0;
        if (now-last<=MAX_AGE_MS-FADE_MS || canHold()) return 1;
        float t=Math.clamp((last+MAX_AGE_MS-now)/(float)FADE_MS,0f,1f);
        return t*t*(3-2*t);
    }

    private void expire() {
        long remaining=last+MAX_AGE_MS-SystemClock.uptimeMillis();
        if (remaining>FADE_MS) {
            seat.postDelayed(expire,remaining-FADE_MS);
            return;
        }
        if (canHold()) {
            if (remaining>0) {
                seat.postDelayed(expire,remaining);
                return;
            }
            if (!visible()) { stop(); return; }
            checkWallpaper(seat.getContext().getSystemService(WallpaperManager.class));
            if (frame==null) return;
            status=Status.HELD;
            seat.invalidate();
            return;
        }
        if (remaining>0) {
            seat.invalidate();
            seat.postOnAnimation(expire);
            return;
        }
        clear();
        status=Status.STALE;
        seat.invalidate();
    }

    boolean holdSingleFrame() {
        if (!hold || status!=Status.WAITING || first==null || factory==null || !factory.owns(first)) return false;
        frame=first;
        first=null;
        status=Status.HELD;
        glass.newFrame();
        return true;
    }

    private void timeout() {
        if (!visible()) {stop();return;}
        if (local()) { retryFullArea(); return; }
        if (status==Status.WAITING) {
            checkWallpaper(seat.getContext().getSystemService(WallpaperManager.class));
            if (status==Status.OFF) return;
            if (holdSingleFrame()) {seat.invalidate();return;}
            // Some gesture returns register while the wallpaper surface is still being replaced.
            // Retry once after focus and geometry have settled, never poll a stopped wallpaper.
            if (!retried) {
                retried=true;
                disconnect();
                status=Status.CHECKING;
                seat.post(start);
                return;
            }
        }
        disconnect();
        if (status!=Status.BAD_FRAME) status=Status.NO_STREAM;
        seat.invalidate();
    }

    private void clear() {
        seat.removeCallbacks(expire);
        seat.removeCallbacks(confirm);
        if (frame!=null) glass.dropTexture();
        first=frame=null;
        revealAt=last=-1;
    }

    private void disconnect() {
        if (sampler!=null) sampler.stop();
        sampler=null;
        seat.removeCallbacks(fullArea);
        seat.removeCallbacks(timeout);
        clear();
        if (factory!=null) factory.close();
        factory=null;
    }

    void stop() {
        rejectLocal=false;
        if (device!=DockDevice.PHONE) requested=null;
        close();
    }

    private void close() {
        seat.removeCallbacks(start);
        seat.removeCallbacks(stop);
        area.setEmpty();
        disconnect();
        fallback=null;
        attempts=0;
        retried=false;
        live=false;
        status=Status.OFF;
    }
}
