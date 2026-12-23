package dev.howard.colorosenhance.controlcenter;

import android.graphics.Matrix;
import android.view.View;
import android.view.ViewGroup;

/** The system fades the panel and animates a separate brightness window.
 * Its padded frame owns the native shadow, so rotate it with its slider. */
final class FreeTileSliderMirror implements View.OnAttachStateChangeListener {
    final FreeTileSliders.Bar source,copy;
    final ViewGroup frame;
    private final Runnable detached;
    private final float rotation,x,y;
    private final Matrix matrix=new Matrix();
    private final float[] point=new float[2];

    FreeTileSliderMirror(FreeTileSliders.Bar source,ViewGroup frame,FreeTileSliders.Bar copy,Runnable detached) {
        this.source=source;
        this.frame=frame;
        this.copy=copy;
        this.detached=detached;
        rotation=frame.getRotation();
        x=frame.getTranslationX();
        y=frame.getTranslationY();
        frame.addOnAttachStateChangeListener(this);
    }

    private void center(View view,View parent) {
        matrix.reset();
        view.transformMatrixToGlobal(matrix);
        parent.transformMatrixToLocal(matrix);
        point[0]=view.getWidth()*.5f;
        point[1]=view.getHeight()*.5f;
        matrix.mapPoints(point);
    }

    void align() {
        if (!(frame.getParent() instanceof View parent)) return;
        if (frame.getRotation()!=90) frame.setRotation(90);
        if (copy.toggle.getRotation()!=-90) copy.toggle.setRotation(-90);
        // The original top left is now the top right. Match actual track
        // centers in translation coordinates, including scroll and padding.
        center(source.slider,parent);
        float cx=point[0],cy=point[1];
        center(copy.slider,parent);
        float dx=cx-point[0],dy=cy-point[1];
        if (Math.abs(dx)>.5f) frame.setTranslationX(frame.getTranslationX()+dx);
        if (Math.abs(dy)>.5f) frame.setTranslationY(frame.getTranslationY()+dy);
    }

    void restore() {
        frame.removeOnAttachStateChangeListener(this);
        frame.setRotation(rotation);
        frame.setTranslationX(x);
        frame.setTranslationY(y);
        copy.toggle.setRotation(copy.counter);
        copy.track.invalidate();
    }

    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { detached.run(); }
}
