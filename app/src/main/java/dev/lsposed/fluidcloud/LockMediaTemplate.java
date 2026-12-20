package dev.lsposed.fluidcloud;

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

/** Only numeric layout and solid chrome cross the handoff. No view, title or image is retained. */
record LockMediaTemplate(int screenWidth, int rotation, int width, int height, int top,
                         float waveCenterFromEnd, float waveHeight, float waveScale,
                         Drawable background, Drawable foreground) {
    static LockMediaTemplate measure(View pill, ImageView wave, Rect bounds, float tall, float fit) {
        var display = pill.getDisplay();
        if (display == null || display.getDisplayId() != 0 || pill.getWidth() <= 0 || pill.getHeight() <= 0
                || pill.getAlpha() < .99f || Math.abs(pill.getScaleX()-1) > .01f
                || Math.abs(pill.getScaleY()-1) > .01f || pill.isLayoutRequested()) return null;
        int[] location = new int[2];
        pill.getLocationOnScreen(location);
        int x = location[0], y = location[1];
        int w = pill.getWidth(), h = pill.getHeight(), screenWidth = pill.getRootView().getWidth();
        if (x < 0 || x+w > screenWidth || w < h || y < 0 || y > h || bounds.isEmpty()
                || w != pill.getMeasuredWidth() || h != pill.getMeasuredHeight()) return null;
        wave.getLocationOnScreen(location);
        RectF area = new RectF(bounds);
        wave.getImageMatrix().mapRect(area);
        float fromEnd = x+w-(location[0]+wave.getPaddingLeft()+area.centerX());
        if (fromEnd <= 0 || fromEnd >= w/2f || area.width() <= 0 || area.height() <= 0) return null;
        return new LockMediaTemplate(screenWidth, display.getRotation(), w, h, y, fromEnd,
                tall * area.height()/bounds.height(), fit * area.width()/bounds.width(),
                chrome(pill.getBackground()), chrome(pill.getForeground()));
    }

    boolean fits(int displayWidth, int displayRotation, int barHeight) {
        return screenWidth == displayWidth && rotation == displayRotation && top >= 0 && top+height <= barHeight;
    }

    boolean accommodates(int cameraWidth, float density, MediaWaveOptions.Appearance look) {
        // Reject an intermediate expansion width that would place bars under the camera.
        float half = MediaWaveBars.width(look,look.count(),density)*waveScale/2;
        return waveCenterFromEnd >= half && width/2f - waveCenterFromEnd - half >= cameraWidth/2f;
    }

    private static Drawable chrome(Drawable source) {
        if (source instanceof CapsuleChromeDrawable custom) return custom.copy();
        if (!(source instanceof GradientDrawable gradient) || gradient.getConstantState() == null) return null;
        var copy = gradient.getConstantState().newDrawable().mutate();
        copy.setState(gradient.getState());
        copy.setLevel(gradient.getLevel());
        return copy;
    }
}
