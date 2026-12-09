package dev.lsposed.fluidcloud;

import android.view.ViewGroup;
import android.widget.ImageView;
import java.lang.ref.WeakReference;

/** Reserves space for a recognized waveform independently of its drawable. */
final class MediaWaveViewWidth {
    private final WeakReference<ImageView> view;
    private Integer nativeWidth, ownedWidth;
    private ImageView.ScaleType nativeScale;

    MediaWaveViewWidth(ImageView view) { this.view = new WeakReference<>(view); }

    boolean needsUpdate(int width) {
        ImageView view = this.view.get();
        if (view == null) return false;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        return params != null && (ownedWidth == null || params.width != width
                || view.getScaleType() != ImageView.ScaleType.FIT_XY);
    }

    void apply(int width) {
        ImageView view = this.view.get();
        if (view == null) return;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null) return;
        if (ownedWidth == null || params.width != ownedWidth) nativeWidth = params.width;
        if (ownedWidth == null || view.getScaleType() != ImageView.ScaleType.FIT_XY) nativeScale = view.getScaleType();
        ownedWidth = width;
        if (view.getScaleType() != ImageView.ScaleType.FIT_XY) view.setScaleType(ImageView.ScaleType.FIT_XY);
        if (params.width != width) {
            params.width = width;
            view.setLayoutParams(params);
        }
    }

    void restore() {
        ImageView view = this.view.get();
        if (view == null) return;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (ownedWidth != null && params != null && params.width == ownedWidth) {
            params.width = nativeWidth;
            view.setLayoutParams(params);
        }
        if (nativeScale != null && view.getScaleType() == ImageView.ScaleType.FIT_XY) view.setScaleType(nativeScale);
        ownedWidth = null;
        nativeScale = null;
    }
}
