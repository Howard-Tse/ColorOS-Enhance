package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import com.howard.batterypercentweight.TypographySettings;
import java.util.HashMap;
import java.util.Map;

/** Page-scoped, UI-thread only. Static samples don't require SystemUI hooks or a live device connection. */
public final class IconPreviewRenderer {
    private final Context context;
    private final IconArtwork art = new IconArtwork(null);
    private final TypographySettings typography;
    private final Map<String, IconArtwork.Mark> stock = new HashMap<>();
    private static final String HOST = "com.android.systemui";
    private final Resources host;

    public IconPreviewRenderer(Context context, TypographySettings typography) {
        this.context = context;
        this.typography = typography;
        Resources resources = null;
        try {
            resources = context.createPackageContext(HOST, 0).getResources();
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) { }
        host = resources;
    }

    public IconArtwork.Mark mark(IconStyles styles, String slot, String state, int level, boolean dim) {
        if (SpeedStyle.slot(slot)) {
            var speed = styles.speed();
            return SpeedText.preview(speed.enabled() ? speed : SpeedStyle.DEFAULT, level);
        }
        if (slot.equals("battery") && IconParts.compose(styles, slot, state)) {
            var power = BatteryState.sample(state, level, false);
            return new IconArtwork.Mark(32f / 15, 12, (canvas, rect, color) ->
                    art.battery(context, canvas, styles, rect, color, power, typography, null, 255));
        }
        var mark = art.mark(context, styles, slot, state, false, level, dim);
        if (mark != null) return mark;
        return stock.computeIfAbsent(slot + "/" + state, ignored -> nativeSample(slot, state));
    }

    public BatteryPreview.Transition transition() { return new BatteryPreview.Transition(typography); }

    public void drawBattery(Canvas canvas, RectF rect, int color, BatteryPreview.Transition preview) {
        art.battery(context, canvas, preview.styles, rect, color, preview.state, typography, preview.motion(color), 255);
    }

    public void combination(Canvas canvas, float x, float y, float density, int color, IconArtwork.SignalPreview signal,
                            String link, BatteryPreview.Transition preview, String slot, String state) {
        art.preview(context, canvas, preview.styles, typography, x, y, density, color, signal, link,
                preview.state, preview.motion(color), slot, state);
    }

    private IconArtwork.Mark nativeSample(String slot, String state) {
        if (DynamicStatusEvents.VOICE.equals(slot)) {
            try {
                String pkg = DynamicStatusEvents.MANAGER;
                var raw = drawable(context.getPackageManager().getResourcesForApplication(pkg),pkg,"ic_voice_call_nc_status_bar");
                if (raw != null) return raw;
            } catch (PackageManager.NameNotFoundException | SecurityException ignored) { /* Not installed. */ }
            return label(context.getString(dev.howard.colorosenhance.R.string.icon_display_voice_preview));
        }
        if (slot.equals("network")) return label(state);
        if (slot.equals("battery")) return batterySample(state);
        if (slot.equals("stacked_mobile")) {
            if (state.contains("sos")) return label(state.toUpperCase(java.util.Locale.ROOT));
            var upper = drawable("stat_signal_lte_signal_stacked_primary_" + state.charAt(0));
            var lower = drawable("stat_signal_lte_signal_stacked_secondary_" + state.charAt(2));
            if (upper != null && lower != null && upper.aspect() == lower.aspect())
                return new IconArtwork.Mark(upper.aspect(), 16, (canvas, bounds, color) -> {
                    upper.draw(canvas, bounds, color);
                    lower.draw(canvas, bounds, color);
                });
            return signalSample(slot, state);
        }
        // Firmware aliases differ across ColorOS releases. Resolve them only in the editor.
        String alias = switch (slot) {
            case "volte" -> "stat_signal_volte";
            case "vowifi" -> "stat_signal_vowifi";
            case "hd" -> "stat_signal_hd_plus_newicon";
            case "managed_profile" -> "stat_sys_managed_profile_status";
            case "privacy_call" -> "ic_call";
            case "secure_pay" -> "ic_device_security_system";
            case "secure" -> "ic_device_lock";
            case "stealth_mode" -> "stat_stealth_mode";
            case "satellite" -> "ic_satellite_connected_2";
            case "oplus_satellite" -> "stat_satellite_icon";
            case "dynamic_info" -> "ic_dynamic_bundle";
            case "scenario_assistant" -> "scenario_assistant_icon";
            case "ime" -> "ic_keyboard";
            case "microphone" -> "stat_sys_mic_none";
            case "speakerphone" -> "ic_speaker_on";
            case "data_connection" -> "stat_signal_activity_inout_public_os17";
            case "phone_signal", "phone_evdo_signal" -> "stat_sys_signal_4_fully";
            case "cdma_eri" -> "stat_sys_roaming";
            case "rotate" -> "stat_sys_rotate_portrait";
            case "vpn" -> "stat_sys_vpn_ic";
            case "tty" -> "stat_sys_tty_mode";
            case "wifi" -> state.equals("warning") ? null :
                    "stat_signal_wifi_signal_" + (state.equals("3") ? "4" : state) + "_os17";
            case "mobile" -> "stat_signal_signal_lte_single_" + state + "_os17";
            case "nosim_all", "nosim_one", "nosim_two" -> "ic_no_sim";
            case "bluetooth" -> "stat_sys_data_bluetooth" + switch (state) {
                case "default", "idle" -> "";
                case "transfer" -> "_connected_ing";
                default -> "_connected";
            };
            default -> null;
        };
        if (alias != null) {
            var candidate = drawable(alias);
            if (candidate != null) return candidate;
        }
        String name = switch (slot) {
            case "alarm_clock" -> "alarm";
            case "volume" -> state.equals("vibrate") ? "ringer_vibrate" : "ringer_silent";
            case "mute" -> "ringer_silent";
            case "bluetooth" -> state.equals("idle") || state.equals("default") ? "bluetooth" : "bluetooth_connected";
            case "mobile" -> "signal_" + state;
            case "wifi" -> "wifi_signal_" + state;
            case "zen" -> "dnd";
            case "airplane" -> "airplane_mode";
            case "rotate" -> "rotate_lock_portrait";
            default -> slot;
        };
        if (host != null) {
            for (String prefix : new String[]{"stat_sys_", "oplus_stat_sys_", "ic_status_bar_", "stat_"}) {
                var drawable = drawable(prefix + name);
                if (drawable != null) return drawable;
            }
        }
        // Some hosts only expose a dynamic view. Use an identifiable sample, labelled 原厂示意 in the editor.
        if (slot.equals("mobile") && state.equals("sos")) return label("SOS");
        if (slot.equals("wifi") || slot.equals("mobile")) return signalSample(slot, state);
        String platform = switch (slot) {
            case "sync_active" -> "stat_notify_sync_noanim";
            case "sync_failing" -> "stat_notify_sync_error";
            case "speakerphone" -> "stat_sys_speakerphone";
            case "call_forward" -> "stat_sys_phone_call_forward";
            case "managed_profile" -> "stat_sys_managed_profile_status";
            case "secure" -> "ic_lock_lock";
            default -> null;
        };
        if (platform != null) {
            var candidate = drawable(Resources.getSystem(), "android", platform);
            if (candidate != null) return candidate;
        }
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        return new IconArtwork.Mark(1, 12, (c, b, color) -> {
            dot.setColor(color);
            float d = b.height() / 4;
            for (int x = -1; x <= 1; x += 2) for (int y = -1; y <= 1; y += 2)
                c.drawCircle(b.centerX() + x*d, b.centerY() + y*d, d*.72f, dot);
        });
    }

    private IconArtwork.Mark drawable(String name) {
        return host == null ? null : drawable(host, HOST, name);
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private IconArtwork.Mark drawable(Resources resources, String owner, String name) {
        try {
            int id = resources.getIdentifier(name, "drawable", owner);
            if (id == 0) return null;
            Drawable d = androidx.core.content.res.ResourcesCompat.getDrawable(resources, id, null);
            if (d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0) return null;
            float scale = 96f / Math.max(d.getIntrinsicWidth(), d.getIntrinsicHeight());
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(scale * d.getIntrinsicWidth())),
                    Math.max(1, Math.round(scale * d.getIntrinsicHeight())), Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
            d.draw(new Canvas(bitmap));
            return nativeBitmap(bitmap, name.contains("_stacked_"));
        } catch (RuntimeException ignored) { return null; }
    }

    // Only inspect firmware thumbnails. User artwork has its own explicit tint preference.
    IconArtwork.Mark nativeBitmap(Bitmap bitmap, boolean keepPadding) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[] data = new int[w * h];
        bitmap.getPixels(data, 0, w, 0, 0, w, h);
        int left = w, top = h, right = -1, bottom = -1;
        boolean colored = false;
        for (int i = 0; i < data.length; i++) {
            int p = data[i];
            if (Color.alpha(p) == 0) continue;
            left = Math.min(left, i % w);
            top = Math.min(top, i / w);
            right = Math.max(right, i % w);
            bottom = Math.max(bottom, i / w);
            // Avoid interpreting antialiased edge noise as an intentional accent.
            if (Color.alpha(p) < 128) continue;
            int r = Color.red(p), g = Color.green(p), b = Color.blue(p);
            if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 32) colored = true;
        }
        if (right < left) return null;
        // Stacked signal layers use complementary transparent margins for alignment.
        Bitmap image = keepPadding ? bitmap : Bitmap.createBitmap(bitmap, left, top, right-left+1, bottom-top+1);
        float aspect = (float) image.getWidth() / image.getHeight();
        if (!colored) return new IconArtwork.Mark(aspect, 14, (c, b, color) -> art.draw(c, image, b, color, null));
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        return new IconArtwork.Mark(aspect, 14, (c, b, color) -> c.drawBitmap(image, null, b, paint));
    }

    private static IconArtwork.Mark label(String text) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(100);
        float aspect = paint.measureText(text) / 80f;
        return new IconArtwork.Mark(aspect, 11, (c, box, color) -> {
            paint.setColor(color);
            paint.setTextSize(box.height() / .8f);
            c.drawText(text, box.centerX(), box.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
        });
    }

    private static IconArtwork.Mark batterySample(String state) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        return new IconArtwork.Mark(2, 12, (c, b, color) -> {
            float u = b.height() / 12;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(u);
            c.drawRoundRect(b.left + u, b.top + u, b.right - 3*u, b.bottom - u, 2*u, 2*u, paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawRect(b.right - 2*u, b.top + 4*u, b.right, b.bottom - 4*u, paint);
            int width = switch (state) { case "low" -> 3; case "lowpower" -> 7; case "charging" -> 14; case "full" -> 16; case "paused" -> 13; default -> 11; };
            c.drawRect(b.left + 3*u, b.top + 3*u, b.left + (3+width)*u, b.bottom - 3*u, paint);
        });
    }

    private static IconArtwork.Mark signalSample(String slot, String state) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        String[] levels = state.split("-");
        return new IconArtwork.Mark(1.4f, 12, (c, b, color) -> {
            if (slot.equals("wifi")) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(b.height() * .18f);
                for (int i = 0; i < 3; i++) {
                    p.setColor(state.equals("warning") || i < state.charAt(0)-'0' ? color : (color & 0xffffff) | 0x44000000);
                    float r = (.17f + .34f * i) * b.height();
                    c.drawArc(b.centerX()-r, b.bottom-r, b.centerX()+r, b.bottom+r, 220, 100, false, p);
                }
                if (state.equals("warning")) {
                    p.setColor(color);
                    c.drawLine(b.right, b.centerY(), b.right, b.bottom - b.height() * .2f, p);
                    c.drawPoint(b.right, b.bottom, p);
                }
                return;
            }
            float width = b.width() / 4, height = b.height() / levels.length;
            for (int row = 0; row < levels.length; row++) {
                float y = b.top + height * (row + .96f);
                for (int i = 0; i < 4; i++) {
                    p.setColor(i < levels[row].charAt(0)-'0' ? color : (color & 0xffffff) | 0x44000000);
                    c.drawRect(b.left+i*width, y-height*(.32f+.19f*i), b.left+(i+.68f)*width, y, p);
                }
            }
        });
    }
}
