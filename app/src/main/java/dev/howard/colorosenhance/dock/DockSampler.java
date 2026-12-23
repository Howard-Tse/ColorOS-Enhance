package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One outstanding local wallpaper read. Only the worker owns the window handle. */
final class DockSampler implements Choreographer.FrameCallback {
    interface Source {
        String kind();
        default boolean useWindow() { return false; }
        Bitmap read(Rect area) throws ReflectiveOperationException;
        void close();
    }
    interface Open { Source open() throws ReflectiveOperationException; }
    interface Listener {
        boolean visible();
        void ready(Bitmap image,Rect area,long sampledAt);
        void failed(String reason);
    }

    private static final Executor WORKER=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),r->new Thread(r,"Dock wallpaper"));
    private final Choreographer clock=Choreographer.getInstance();
    // Results can arrive while a Launcher traversal is queued. Let them update the next draw.
    private final Handler main=Handler.createAsync(Looper.getMainLooper());
    private final Open open;
    private final Executor worker;
    private final Listener listener;
    private final Cadence cadence;
    private final Rect area=new Rect();
    private volatile boolean stopped;
    private boolean busy;
    private long requestedAt;
    private int errors;
    private int completed;
    private String kind="pending";
    private String rejected;
    private long firstAt;
    private int receivedPerSecond=-1;
    private boolean summary;
    // Worker thread only.
    private Source source;
    private long nextCheck;
    private int[] previous;
    private int unchanged;
    private int emptyMirrors;
    private Rect previousArea;

    DockSampler(Open open,Listener listener,int rate) { this(open,listener,rate,WORKER); }
    DockSampler(Open open,Listener listener,int rate,Executor worker) {
        this.open=open;
        this.worker=worker;
        this.listener=listener;
        cadence=new Cadence(rate);
    }

    static final class Cadence {
        private final int limit;
        private int fast;
        private long next;
        private int fps;
        Cadence(int rate) {
            limit=rate*30;
            fps=limit==0?60:limit;
        }

        boolean due(long vsync) {
            // Keep the fractional phase, e.g. three requests per four 120 Hz frames for 90 FPS.
            if (vsync+300_000L<next) return false;
            long period=1_000_000_000L/fps;
            if (next==0 || vsync-next>=period) next=vsync;
            next+=period;
            return true;
        }

        void feedback(long elapsedNs,boolean idle) {
            int before=fps;
            if (idle) {
                fps=15;
                fast=0;
            } else if (limit!=0) fps=limit;
            else {
                if (fps==15) fps=60;
                if (elapsedNs>13_000_000L) fps=30;
                else if (elapsedNs>7_500_000L && fps>60) fps=60;
                fast=elapsedNs<6_000_000L?fast+1:0;
                if (fast>=12) fps=120;
                else if (fast>=4 && fps==30) fps=60;
            }
            if (fps!=before) next=0;
        }
        int fps() { return fps; }
        void wake() {
            if (fps!=15) return;
            fps=limit==0?60:limit;
            next=0;
        }
    }

    static Rect region(Rect box,int width,int height,int margin,DockDevice device) {
        if (width<16 || !device.supportsWindow(width,height) || box.isEmpty() || margin<0) return null;
        Rect area=new Rect(box);
        if (!area.intersect(0,0,width,height)) return null;
        area.inset(-margin,-margin);
        area.set(Math.max(0,area.left & ~3),Math.max(0,area.top & ~3),
                Math.min(width,(area.right+3)&~3),Math.min(height,(area.bottom+3)&~3));
        return area.width()>=8 && area.height()>=8 && area.height()<=height/2?area:null;
    }

    void start(Rect initial) {
        area.set(initial);
        clock.postFrameCallback(this);
    }
    void move(Rect next) {
        if (!area.equals(next)) area.set(next);
    }
    String details() {
        return " layer="+kind+" target="+cadence.fps()+" received="+completed+
                (rejected==null?"":" mirrorFallback="+rejected)+
                (receivedPerSecond<0?"":" initialCallbacksPerSec="+receivedPerSecond);
    }
    boolean takeSummary() {
        boolean pending=summary;
        summary=false;
        return pending;
    }

    @Override public void doFrame(long vsync) {
        if (stopped) return;
        try {
            if (!listener.visible()) { fail("hidden"); return; }
            if (busy && SystemClock.uptimeMillis()-requestedAt>=400) { fail("timeout"); return; }
            if (!busy && cadence.due(vsync)) {
                busy=true;
                requestedAt=SystemClock.uptimeMillis();
                Rect crop=new Rect(area);
                worker.execute(()->capture(crop));
            }
            if (!stopped) clock.postFrameCallback(this);
        } catch (RuntimeException | LinkageError unavailable) { fail("unavailable"); }
    }

    private void capture(Rect crop) {
        if (stopped) return;
        long start=System.nanoTime();
        try {
            if (source==null) source=open.open();
            if (stopped) return;
            long sampledAt=SystemClock.uptimeMillis();
            String from=source.kind();
            boolean mirror="mirror".equals(from);
            Bitmap image=source.read(crop);
            if (image==null) { empty(mirror,"empty"); return; }
            if (stopped) { image.recycle(); return; }
            // Do not interpret a change of crop as wallpaper movement.
            if (!crop.equals(previousArea)) {
                previousArea=crop;
                previous=null;
                unchanged=0;
                nextCheck=0;
            }
            boolean idle=idle(image,sampledAt);
            if (mirror && (previous==null || transparent(previous))) {
                image.recycle();
                previous=null;
                nextCheck=0;
                empty(true,"emptyMirror");
                return;
            }
            emptyMirrors=0;
            long elapsed=System.nanoTime()-start;
            main.post(()->deliver(image,crop,sampledAt,elapsed,idle,from));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            boolean denied=failure instanceof SecurityException || failure.getCause() instanceof SecurityException;
            if (!denied && fallback("unavailable")) return;
            main.post(()->fail(denied?"denied":"unavailable"));
        }
    }

    private void empty(boolean mirror,String reason) {
        // The first mirror transaction may still be queued in SurfaceFlinger.
        if (mirror && ++emptyMirrors>=2 && fallback(reason)) return;
        main.post(()->missing(reason));
    }

    private boolean fallback(String reason) {
        if (stopped || source==null) return false;
        try {
            if (!source.useWindow()) return false;
        } catch (RuntimeException | LinkageError invalid) { return false; }
        previousArea=null;
        previous=null;
        main.post(()->{
            if (stopped) return;
            rejected=reason;
            busy=false;
            errors=0;
            cadence.wake();
        });
        return true;
    }

    private static boolean transparent(int[] pixels) {
        for (int pixel:pixels) if ((pixel>>>24)!=0) return false;
        return true;
    }

    // Only a small in-memory thumbnail is compared, at most four times a second while active.
    private boolean idle(Bitmap image,long now) {
        if (now<nextCheck) return unchanged>=3;
        try {
            Picture picture=new Picture();
            picture.beginRecording(16,6).drawBitmap(image,null,new Rect(0,0,16,6),new Paint(Paint.FILTER_BITMAP_FLAG));
            picture.endRecording();
            Bitmap mini=Bitmap.createBitmap(picture,16,6,Bitmap.Config.ARGB_8888);
            int[] pixels=new int[96];
            try { mini.getPixels(pixels,0,16,0,0,16,6); }
            finally { mini.recycle(); }
            unchanged=java.util.Arrays.equals(previous,pixels)?Math.min(3,unchanged+1):0;
            previous=pixels;
            nextCheck=now+(unchanged>=3?64:250);
        } catch (RuntimeException | LinkageError unsupported) {
            previous=null;
            unchanged=0;
            nextCheck=Long.MAX_VALUE;
        }
        return unchanged>=3;
    }

    private void deliver(Bitmap image,Rect crop,long sampledAt,long elapsed,boolean idle,String from) {
        if (stopped) { image.recycle(); return; }
        busy=false;
        if (SystemClock.uptimeMillis()-sampledAt>120) {
            image.recycle();
            missing("late");
            return;
        }
        try {
            if (!listener.visible()) { image.recycle(); fail("hidden"); return; }
            errors=0;
            if (completed>0 && !kind.equals(from)) summary=true;
            kind=from;
            long now=SystemClock.uptimeMillis();
            if (++completed==1) firstAt=now;
            else if (receivedPerSecond<0 && now-firstAt>=2000) {
                // One diagnostic per session. The delivery count includes identical wallpaper frames.
                receivedPerSecond=Math.round((completed-1)*1000f/(now-firstAt));
                summary=true;
            }
            // The first read includes opening the window and resolving the platform API.
            if (completed>1) cadence.feedback(elapsed,idle);
            listener.ready(image,crop,sampledAt);
        } catch (RuntimeException | LinkageError unsupported) { fail("unavailable"); }
    }

    private void missing(String reason) {
        busy=false;
        if (!stopped && ++errors>=3) fail(reason);
    }

    private void fail(String reason) {
        if (stopped) return;
        stop();
        listener.failed(reason);
    }

    void stop() {
        if (stopped) return;
        stopped=true;
        clock.removeFrameCallback(this);
        worker.execute(()->{
            if (source!=null) {
                try { source.close(); } catch (RuntimeException | LinkageError ignored) {}
                source=null;
            }
            previous=null;
        });
    }
}
