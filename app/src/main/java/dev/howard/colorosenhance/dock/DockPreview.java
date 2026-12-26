package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import androidx.core.content.ContextCompat;
import java.util.Map;

/** Local sample wallpaper only. Tap to replay the selected lock and unlock motion. */
public final class DockPreview extends View {
    private static final int[] COLORS={0xff22be54,0xff1672ed,0xff34c759,0xffef344f};
    private final Drawable[] icons;
    private final DockGlass glass=new DockGlass();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape=new Path();
    private DockConfig c;
    private Map<String,?> previous;
    private Bitmap sample,softened;
    private int softenBy;
    private float dp;
    private ValueAnimator motion;
    private boolean previewRecents;
    private DockMotion.Frame frame=DockMotion.Frame.IDLE;

    public DockPreview(Context context) {
        super(context);
        setContentDescription(dev.howard.colorosenhance.SettingsCatalog.displayLabel(
                getContext(), "四图标示意，点按预览锁屏与解锁，长按预览最近任务转场"));
        icons=new Drawable[]{ContextCompat.getDrawable(context,android.R.drawable.ic_menu_call),
                ContextCompat.getDrawable(context,android.R.drawable.ic_menu_compass),
                ContextCompat.getDrawable(context,android.R.drawable.ic_dialog_email),
                ContextCompat.getDrawable(context,android.R.drawable.ic_media_play)};
        for (Drawable icon:icons) if (icon!=null) icon.mutate().setTint(Color.WHITE);
        setOnClickListener(v -> replay(false));
        setOnLongClickListener(v -> {replay(true); return true;});
    }
    public void bind(Map<String,?> values) {
        if (values.equals(previous)) return;
        previous=new java.util.HashMap<>(values);
        stop();
        c=new DockConfig(values);
        invalidate();
    }
    private void stop() {
        if (motion!=null) motion.cancel();
        motion=null;
        previewRecents=false;
        frame=DockMotion.Frame.IDLE;
    }
    @Override protected void onDetachedFromWindow() {
        stop(); glass.release();
        super.onDetachedFromWindow();
    }
    private void replay(boolean recents) {
        if (c==null || c.get(PRESET)==3 || !ValueAnimator.areAnimatorsEnabled()) return;
        stop();
        if (recents && c.on(RECENTS)) {invalidate(); return;}
        previewRecents=recents;
        int exit=recents?c.get(RECENTS_IN):c.get(LOCK)==0?220:c.get(LOCK_MS);
        int enter=recents?c.get(RECENTS_OUT):c.on(GESTURE)?520:c.get(UNLOCK_MS);
        int delay=exit+300+(recents || c.on(GESTURE)?0:c.get(DELAY));
        motion=ValueAnimator.ofInt(0,delay+enter);
        motion.setDuration(delay+enter);
        motion.setInterpolator(null);
        motion.addUpdateListener(a -> {
            int time=(int)a.getAnimatedValue();
            float d=getHeight();
            if (time>=delay+enter) frame=DockMotion.Frame.IDLE;
            else if (recents) {
                float hidden=time<exit ? DockMotion.progress(c,time/(float)exit) :
                        time<delay ? 1 : 1-DockMotion.progress(c,(time-delay)/(float)enter);
                frame=DockMotion.recents(c,d,hidden);
            }
            else if (time<exit) frame=c.get(LOCK)==0 ? new DockMotion.Frame(0,1,1-time/(float)exit,1,1)
                    : DockMotion.lock(c,d,time/(float)exit,DockMotion.Frame.IDLE);
            else if (time<delay) frame=new DockMotion.Frame(0,1,0,0,0);
            else frame=DockMotion.unlock(c,d,(time-delay)/(float)enter,0,1,false);
            invalidate();
        });
        motion.start();
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        sample=softened=null;
        if (w<=0 || h<=0) return;
        sample=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas bg=new Canvas(sample);
        paint.setAlpha(255);
        // Contrasting curved boundaries make blur and edge displacement visible between icons.
        paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xff201a21,0xff564551,0xff463c51,0xffac9eb0},
                null,Shader.TileMode.CLAMP));
        bg.drawPaint(paint);
        float radius=w*.57f;
        paint.setShader(new android.graphics.RadialGradient(w*1.05f,h*.63f,radius,
                new int[]{0xffcbb6bb,0xff847287,0xff312c3b,0xffa399a0},
                new float[]{0,.42f,.99f,1},Shader.TileMode.CLAMP));
        bg.drawCircle(w*1.05f,h*.63f,radius,paint);
        paint.setShader(new android.graphics.RadialGradient(w*.10f,-h*.94f,h*1.49f,
                new int[]{0xffaa7565,0xff7d5951,0xff46323b,0xffddc9bd},
                new float[]{0,.49f,.99f,1},Shader.TileMode.CLAMP));
        bg.drawCircle(w*.10f,-h*.94f,h*1.49f,paint);
        paint.setShader(null);
        float device=DockGeometry.screenRadius(getRootView());
        float screen=getResources().getConfiguration().screenWidthDp*getResources().getDisplayMetrics().density;
        float bottom=device>0 && screen>0 ? device*w/screen : w*123/927f;
        float top=h*.12f;
        shape.reset();
        shape.addRoundRect(0,0,w,h,new float[]{top,top,top,top,bottom,bottom,bottom,bottom},Path.Direction.CW);
    }
    /** Approximate the launcher's already blurred wallpaper cache on the built-in sample only. */
    private Bitmap previewTexture() {
        if (c.get(RENDER)==2 || c.get(RENDER)==1 && !c.on(BLUR)) return null;
        if (c.curved()) return sample; // The lens filters and bends the same sharp image.
        int factor=Math.max(1,Math.round(dp*c.blur()*(c.get(RENDER)==0?5:21)));
        if (softened!=null && factor==softenBy) return softened;
        softenBy=factor;
        Bitmap image=sample;
        for(int step=1;step<factor;) {
            step=Math.min(factor,step*2);
            image=Bitmap.createScaledBitmap(image,Math.max(1,sample.getWidth()/step),
                    Math.max(1,sample.getHeight()/step),true);
        }
        softened=image;
        return softened;
    }
    @Override protected void onDraw(Canvas canvas) {
        if (sample==null || c==null) return;
        int save=canvas.save();
        canvas.clipPath(shape);
        canvas.drawBitmap(sample,0,0,null);
        if (c.get(PRESET)==3) {
            paint.setTextSize(15*getResources().getDisplayMetrics().density);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(Color.WHITE);
            canvas.drawText(dev.howard.colorosenhance.SettingsCatalog.displayLabel(getContext(), "使用原厂 Dock"),getWidth()/2f,getHeight()*.55f,paint);
            canvas.restoreToCount(save);
            return;
        }
        int screen=Math.clamp(getResources().getConfiguration().screenWidthDp,320,480);
        dp=Math.min(getWidth()/(float)screen,getHeight()/136f);
        float width=screen*dp;
        float x=(getWidth()-width)/2;
        float radius=DockGeometry.screenRadius(getRootView())*dp/getResources().getDisplayMetrics().density;
        DockGeometry g=DockGeometry.preview(c,width,getHeight(),dp,radius);
        boolean dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        glass.configure(c,dp,dark,0xff655565);
        canvas.translate(x,0);
        int plate=canvas.save();
        canvas.translate(0,frame.dy());
        canvas.scale(frame.scale(),frame.scale(),g.x()+g.width()/2,g.centerY());
        boolean live=c.get(RENDER)==0 && c.on(LIVE) && canvas.isHardwareAccelerated();
        glass.draw(canvas,g,g.width(),1,frame,null,previewTexture(),x,0,getWidth(),getHeight(),live?1:-1);
        boolean sync=previewRecents || c.on(SYNC);
        if (!sync) canvas.restoreToCount(plate);
        float r=g.icon()/2;
        for(int k=0;k<4;k++) {
            float cx=g.first()+g.spacing()*k,cy=g.centerY();
            float corner=c.on(ICON_CLIP)?c.dp(ICON_RADIUS)*dp:r*.47f;
            paint.setColor(COLORS[k]);
            paint.setAlpha(sync?Math.round(255*frame.alpha()):255);
            canvas.drawRoundRect(cx-r,cy-r,cx+r,cy+r,corner,corner,paint);
            if (icons[k]!=null) {
                int s=(int)(r*.62f);
                icons[k].setBounds((int)cx-s,(int)cy-s,(int)cx+s,(int)cy+s);
                icons[k].setAlpha(paint.getAlpha());
                icons[k].draw(canvas);
            }
        }
        canvas.restoreToCount(save);
    }
}
