package dev.lsposed.fluidcloud;

import android.graphics.drawable.Icon;
import android.view.View;
import android.view.ViewGroup;

/** Data selected after keyguard filtering. Nothing here is written to disk or diagnostics. */
record LockCapsuleContent(String key, String caption, Icon icon, int progress, long revision,
                          View nativeMini, boolean urgent, NativeCapsuleSelection.Pill pill,
                          boolean nativePill, NativeMediaWave.LockSlot wave) {
    LockCapsuleContent(String key, String caption, Icon icon, int progress, long revision,
                       View nativeMini, boolean urgent) {
        this(key, caption, icon, progress, revision, nativeMini, urgent, null, false, null);
    }
    LockCapsuleContent original(NativeCapsuleSelection.Pill selected) {
        return original(selected,null);
    }
    LockCapsuleContent original(NativeCapsuleSelection.Pill selected, NativeMediaWave.LockSlot slot) {
        if (selected == null || !selected.current()) return this;
        return new LockCapsuleContent(key, caption, icon, progress, revision, null, urgent, selected, true, slot);
    }
    // The confirmed task is still switchable when the optional waveform is unsupported.
    LockCapsuleContent mediaFallback(NativeCapsuleSelection.Pill selected) {
        return new LockCapsuleContent(key, caption, icon, progress, revision, null, urgent, selected, false, null);
    }
    boolean switchable(boolean ambient) { return !ambient && pill != null && pill.current(); }
    // A non-selected CapsuleView can remain attached with just its black background.
    static boolean drawable(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0 || view.getTransitionAlpha() <= 0
                || view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        if (!(view instanceof ViewGroup group)) return true;
        for (int i=0; i<group.getChildCount(); i++) if (drawable(group.getChildAt(i))) return true;
        return false;
    }
    String mediaPlayer() {
        return key.startsWith("music:") && key.length() > 6 ? key.substring(6) : null;
    }

    boolean sameSource(LockCapsuleContent other) {
        return other != null && key.equals(other.key) && nativePill == other.nativePill
                && java.util.Objects.equals(pill, other.pill);
    }
    boolean changed(LockCapsuleContent other) {
        return !sameSource(other) || !caption.equals(other.caption) || progress != other.progress
                || revision != other.revision || nativeMini != other.nativeMini;
    }
    boolean important(LockCapsuleContent other) {
        return !sameSource(other) || urgent && (!caption.equals(other.caption) || revision != other.revision)
                || progress == 100 && other.progress != 100;
    }
}
