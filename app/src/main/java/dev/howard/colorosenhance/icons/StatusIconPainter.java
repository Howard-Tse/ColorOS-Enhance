package dev.howard.colorosenhance.icons;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.*;
import static dev.howard.colorosenhance.icons.IconStyles.Flag.*;
import static dev.howard.colorosenhance.icons.IconReflection.read;

/** Computes the same bounds for measurement, direct drawing and the panel mirrors. */
final class StatusIconPainter {
    static final class Item {
        final String slot;
        int naturalWidth, tint, lastWidth = -1;
        boolean hasTint, modernTint, layoutPending, keyguard;
        int recordedDetail;
        int cachedHeight, cachedDensity, recordedInk;
        Plan cached, recorded, compact;
        IconOrderPlan.NetworkFit fit;
        boolean single, styled;
        RenderNode node;
        float batteryDark = Float.NaN;
        BatteryColors.Motion batteryMotion;
        long speed = Long.MIN_VALUE;
        java.lang.ref.WeakReference<View.OnAttachStateChangeListener> listener;
        boolean softwareOnly;
        Item(String slot) { this.slot = slot; }
        boolean setTint(int color, boolean modern) {
            if (modernTint && !modern) return false;
            modernTint = modern;
            if (hasTint && tint == color) return false;
            hasTint = true;
            tint = color;
            return true;
        }
        void changed() { cached = null; recorded = null; compact = null; fit = null; styled = false; }
        void single(View view, boolean value) {
            if (single == value) return;
            single = value;
            view.invalidate();
        }
        Plan displayed(Plan full) {
            if (!single || full == null || full.network == null) return full;
            if (full != cached) return full.single();
            if (compact == null) compact = full.single();
            return compact;
        }
        void release() {
            changed();
            batteryMotion = null;
            single = false;
            if (node != null) node.discardDisplayList();
            node = null;
        }
    }
    record Box(float x, float y, float width, float height, int extent) {
        RectF rect() { return new RectF(x, y, x + width, y + height); }
    }
    static Box box(float width, float height, int row, float density, IconStyles.Style style, float start) {
        return padded(width, height, row, density, style, start, 0, 0);
    }
    static Box padded(float width, float height, int row, float density, IconStyles.Style style, float start,
                              float before, float after) {
        float factor = style.size() / 100f;
        float w = width * factor, h = height * factor;
        float left = Math.max(-w / 3, (style.left() + before) * density);
        float right = Math.max(-w / 3, (style.right() + after) * density);
        return new Box(start + left, (row - h) / 2 + style.offset() * density, w, h,
                Math.max(1, Math.round(w + left + right)));
    }
    record Part(String slot, String state, Box box, IconArtwork.Mark mark, View original, String text) {
        boolean levels() { return mark != null && mark.layer() instanceof IconArtwork.LevelLayer; }
    }
    record NativePair(int top, int bottom) { }
    record Plan(int width, Part main, Part network, boolean badges, NativePair nativePair) {
        static final Plan HIDDEN = new Plan(0, null, null, false, null);
        boolean levels() { return main != null && main.levels() || network != null && network.levels(); }
        // Wi-Fi is present here only when it is the default route. On mobile
        // data keep the signal bars, dropping the type label first.
        private boolean keepWifi() { return network.slot.equals("wifi"); }
        Plan single() {
            if (keepWifi()) return new Plan(width, network, null, true, null);
            Box b = main.box;
            Box right = new Box(b.x + network.box.extent, b.y, b.width, b.height, b.extent);
            Part bars = new Part(main.slot, main.state, right, main.mark, main.original, main.text);
            return new Plan(width, bars, null, badges, nativePair);
        }
        IconOrderPlan.NetworkFit fit(float density, float halfGap) {
            Box bars = main.box;
            boolean wifi = keepWifi();
            Box kept = wifi ? network.box : bars;
            float before = wifi ? kept.x - bars.extent : bars.x;
            float trimFull = Math.clamp(bars.x, 0f, 4 * density);
            float trimSingle = Math.clamp(before, 0f, (wifi ? halfGap : 4) * density);
            return new IconOrderPlan.NetworkFit(width - trimFull, kept.extent, kept.extent - trimSingle);
        }
    }
    final WeakHashMap<View, Item> items = new WeakHashMap<>();
    private int lockDetail = 255;
    private boolean dozing;

    void wakeDetail(int detail) {
        if (lockDetail == detail) return;
        lockDetail = detail;
        invalidateLockLevels(true);
    }

    void dozeAmount(float amount) {
        if (!Float.isFinite(amount)) return;
        boolean next = amount > 0;
        if (next == dozing) return;
        dozing = next;
        invalidateLockLevels(false);
    }

    private void invalidateLockLevels(boolean detailOnly) {
        if (styles == IconStyles.STOCK) return;
        items.forEach((view, item) -> {
            if (!item.keyguard || !view.isAttachedToWindow()) return;
            boolean changes = "battery".equals(item.slot) ? (styles.style("battery").ios() || item.batteryMotion != null)
                    && (!detailOnly || item.batteryMotion != null && signals.battery < 100)
                    : isRadio(item.slot) && (item.cached == null || item.cached.levels());
            if (changes && active(item.slot)) view.invalidate();
        });
    }
    private final Map<String,Integer> ids = new HashMap<>();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final IconArtwork artwork;
    private final StatusSignals signals;
    private final StackedSignalState stacked;
    IconStyles styles = IconStyles.STOCK;
    StatusIconConfig display = StatusIconConfig.from(Map.of());
    boolean hidden(Item item, String slot) {
        return display.hidden(slot, item.keyguard ? "KEYGUARD" : "HOME");
    }
    BluetoothStateReader.Display bluetooth;
    boolean dimTransfer;
    com.howard.batterypercentweight.TypographySettings batteryText =
            com.howard.batterypercentweight.TypographySettings.defaults();

    StatusIconPainter(IconArtwork artwork, StatusSignals signals, StackedSignalState stacked) {
        this.artwork = artwork;
        this.signals = signals;
        this.stacked = stacked;
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
    }
    boolean active(String slot) {
        if ((signals.source != 0 || display.hidden("network","HOME"))
                && ("mobile".equals(slot) || "stacked_mobile".equals(slot))) return true;
        if (styles == IconStyles.STOCK) return false;
        if (styles.changed(slot)) return true;
        return switch (slot) {
            case "mobile", "stacked_mobile" -> styles.has(STACK) || styles.has(MERGE) || styles.has(NO_TYPE)
                    || styles.has(NO_MOBILE_DATA) || styles.changed("network") || styles.changed("stacked_mobile");
            case "wifi" -> styles.has(MERGE) || styles.has(NO_WIFI_VERSION) || styles.has(NO_WIFI_DATA);
            default -> false;
        };
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private View child(View host, String name) {
        int id = ids.computeIfAbsent(name, key -> host.getResources().getIdentifier(key, "id", "com.android.systemui"));
        return id == 0 ? null : host.findViewById(id);
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private int nativeBar(View host, boolean primary, int level) {
        int res = primary ? stacked.primary() : stacked.secondary();
        if (res > 0) return res;
        String name = "stat_signal_lte_signal_stacked_" + (primary ? "primary_" : "secondary_") + level;
        return ids.computeIfAbsent(name, key -> host.getResources().getIdentifier(key, "drawable", "com.android.systemui"));
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private int nativeSingle(View host, int bars) {
        return ids.computeIfAbsent("single:" + bars, unused -> {
            String base = "stat_signal_signal_lte_single_" + bars;
            for (String name : new String[]{base + "_os17", base, "stat_sys_signal_" + bars + "_fully"}) {
                int id = host.getResources().getIdentifier(name, "drawable", "com.android.systemui");
                if (id != 0) return id;
            }
            return 0;
        });
    }

    private Part singleSignal(View host, int sub, int height, boolean composed) {
        View original = composed ? null : child(host, "mobile_signal");
        int raw = composed ? stacked.level(sub, signals) : level(original, signals.bars(sub), 4);
        var service = signals.service(sub);
        int bars = service.bars(raw);
        if (bars < 0) return null;
        String key = service.key(raw);
        Part signal = symbol(host, "mobile", key, original, height, 0, false);
        if (signal != null || !composed) return signal;
        int id = nativeSingle(host, bars);
        if (id == 0) return null;
        Drawable drawable = androidx.core.content.res.ResourcesCompat.getDrawable(host.getResources(), id, host.getContext().getTheme());
        if (drawable == null) return null;
        drawable.mutate();
        float d = host.getResources().getDisplayMetrics().density;
        float h = Math.min(height, drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : 16 * d);
        float aspect = drawable.getIntrinsicHeight() > 0 ? (float) drawable.getIntrinsicWidth() / drawable.getIntrinsicHeight() : 1;
        var mark = new IconArtwork.Mark(aspect, h / d, (canvas, bounds, tint) -> {
            drawable.setTint(tint);
            drawable.setBounds(Math.round(bounds.left), Math.round(bounds.top), Math.round(bounds.right), Math.round(bounds.bottom));
            drawable.draw(canvas);
        });
        return new Part("mobile", key, padded(h * aspect, h, height, d, styles.style("mobile"), 0, 4, styles.halfGap()),
                mark, null, null);
    }

    private NativePair nativePair(View host, StatusSignals.Pair pair) {
        int top = nativeBar(host, true, pair.top()), bottom = nativeBar(host, false, pair.bottom());
        return top > 0 && bottom > 0 ? new NativePair(top, bottom) : null;
    }
    private static int number(Object owner, String name, int fallback) {
        return read(owner, name) instanceof Number n ? n.intValue() : fallback;
    }
    private static boolean visible(View view) {
        return view != null && view.getVisibility() == View.VISIBLE && view.getAlpha() > 0;
    }
    private View peer(View host, String target, int subscription) {
        if (!(host.getParent() instanceof ViewGroup parent)) return null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View view = parent.getChildAt(i);
            Item item = items.get(view);
            if (view == host || item == null || !target.equals(item.slot) || view.getVisibility() == View.GONE
                    || Boolean.FALSE.equals(read(view, "isIconVisible")) || Boolean.TRUE.equals(read(view, "isIconBlocked")))
                continue;
            if (subscription < 0 || number(view, "getSubId", -1) == subscription) return view;
        }
        return null;
    }
    private View dataAnchor(View wifi) {
        Item item = items.get(wifi);
        if (item != null && (hidden(item,"wifi") || separateWifi(item))) return null;
        int selected = signals.selected();
        if (signals.airplane || signals.noSim || selected < 0 && signals.service(signals.data).nativeOnly()
                || signals.activeIds != null && signals.activeIds.isEmpty()) return null;
        View pair = peer(wifi, "stacked_mobile", -1);
        if (pair != null) {
            if (selected >= 0) {
                int raw = stacked.level(selected, signals);
                var service = signals.service(selected);
                int bars = service.bars(raw);
                if (bars >= 0 && (styles.style("mobile").ios() || styles.image("mobile", service.key(raw)) != null
                        || nativeSingle(pair, bars) != 0)) return pair;
            }
            var levels = stacked.strength(signals);
            if (levels != null && (styles.has(STACK) || styles.style("stacked_mobile").ios()
                    || styles.image("stacked_mobile", levels.key()) != null || nativePair(pair, levels) != null)) return pair;
        }
        View mobile = peer(wifi, "mobile", selected >= 0 ? selected : signals.data);
        if (mobile != null && signals.service(number(mobile, "getSubId", signals.data)).nativeOnly()) return null;
        return mobile != null && child(mobile, "mobile_signal") instanceof ImageView iv && iv.getDrawable() != null
                ? mobile : null;
    }
    // A merged Wi-Fi glyph lives on the signal view. Keep a separate native slot if their
    // display rules differ so the Wi-Fi can fade in independently, or remain visible alone.
    private boolean separateWifi(Item item) {
        return hidden(item,"mobile") || hidden(item,"stacked_mobile")
                || display.enabled() && (!item.keyguard || display.keyguardFollow())
                && (display.shadeOnly().contains("wifi") || display.shadeOnly().contains("mobile")
                    || display.shadeOnly().contains("stacked_mobile"));
    }
    private View wifiSource(View host) {
        View visible = peer(host, "wifi", -1);
        if (visible != null || signals.wifiLevel < 0 && !signals.wifiWarning
                || !(host.getParent() instanceof ViewGroup group)) return visible;
        // The default route can change before ColorOS has bound its Wi-Fi drawable.
        // Use only a registered, unblocked slot in this same row and a known level.
        if (!styles.style("wifi").ios() && styles.image("wifi", signals.wifiWarning ? "warning" : Integer.toString(signals.wifiLevel)) == null)
            return null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View candidate = group.getChildAt(i);
            Item item = items.get(candidate);
            if (item != null && "wifi".equals(item.slot)
                    && Boolean.FALSE.equals(read(candidate, "isIconBlocked"))) return candidate;
        }
        return null;
    }
    int tint(View host, Item item) {
        if (SpeedStyle.slot(item.slot)) return SpeedText.tint(host, item.hasTint ? item.tint : Color.WHITE);
        // Compose has no ImageView tint to query. Store even a transparent tint
        // and never borrow a color from a different row (KEYGUARD, QS or HOME).
        if (item.modernTint && isRadio(item.slot)) return item.tint;
        int color = number(host, "mCurrentSetColor", 0);
        if (Color.alpha(color) > 0 || item.keyguard && dozing && color != 0) return color;
        if (item.slot.equals("battery")) {
            // onDarkChanged's last argument can be a placeholder. Prefer the
            // bound model, including transparent frames during a lock transition.
            Object applied = read(read(host, "getBatteryIcon"), "tintColor");
            if (applied instanceof Integer tint && (Color.alpha(tint) > 0 || item.keyguard && dozing)) return tint;
        }
        View target = switch (item.slot) {
            case "wifi" -> child(host, "wifi_signal");
            case "mobile" -> child(host, "mobile_signal");
            default -> host;
        };
        if (target instanceof ImageView image && image.getImageTintList() != null)
            return image.getImageTintList().getColorForState(image.getDrawableState(), Color.WHITE);
        return item.hasTint ? item.tint : Color.WHITE;
    }
    private static String resource(View icon) {
        if (!(icon instanceof ImageView)) return "";
        int id = number(icon, "mResource", 0);
        if (id == 0) return "";
        try { return icon.getResources().getResourceEntryName(id); }
        catch (Resources.NotFoundException missing) { return ""; }
    }
    private static int level(View icon, int fallback, int max) {
        String id = resource(icon);
        if (!id.isEmpty()) {
            String[] words = id.split("_");
            for (int i = words.length - 1; i >= 0; i--)
                if (words[i].length() == 1 && words[i].charAt(0) >= '0' && words[i].charAt(0) <= '5')
                    return Math.min(max, words[i].charAt(0) - '0');
        }
        if (fallback >= 0) return Math.min(max, fallback);
        if (icon instanceof ImageView image && image.getDrawable() != null) {
            int value = image.getDrawable().getLevel();
            if (value > 0 && (value & 255) <= 5) return Math.min(max, value & 255);
        }
        return -1;
    }
    static String typeResource(String name) {
        // Match compound resource tokens first. Splitting e.g. 4_5g_plus
        // directly on underscores would turn a 4.5G+ icon into 5G.
        String value = name.replace("5_dot_5g", "5.5g").replace("4_5g", "4.5g")
                .replace("5g_a", "5ga").replace("5g_e", "5ge")
                .replace("5g_uwb", "5guw").replace("5g_uc", "5guc")
                .replace("4gp_", "4g+_").replace("3gp_", "3g+_")
                .replace("_plus", "+").replace("_h_p_", "_h+_");
        for (var word : value.split("_")) {
            var label = StatusSignals.label(word);
            if (label != null) return label;
        }
        return null;
    }
    private String network(View host, boolean compose) {
        if (compose && stacked.type != null) return stacked.type;
        View label = child(host, "mobile_type_text");
        if (visible(label) && label instanceof TextView t) {
            var name = StatusSignals.label(t.getText().toString());
            if (name != null) return name;
        }
        for (String id : new String[]{"mobile_type_image","mobile_type","mobile_type_alone"}) {
            View view = child(host, id);
            if (!visible(view)) continue;
            String type = typeResource(resource(view));
            if (type != null) return type;
        }
        return signals.type();
    }
    private Part symbol(View host, String slot, String state, View original, int height, float start, boolean forceIos) {
        var mark = slot.equals("bluetooth") && bluetooth != null
                ? artwork.mark(host.getContext(), styles, slot, state, forceIos, bluetooth.percent(), dimTransfer)
                : artwork.mark(host.getContext(), styles, slot, state, forceIos);
        boolean label = slot.equals("network");
        if (mark == null && !label && !(original instanceof ImageView iv && iv.getDrawable() != null)) return null;
        float density = host.getResources().getDisplayMetrics().density;
        float heightDp = mark != null ? mark.height() : 14;
        float h = Math.min(height, heightDp * density);
        float w;
        if (mark != null) w = h * mark.aspect();
        else if (label) {
            text.setTextSize(h);
            w = text.measureText(state) + density;
        } else {
            w = original.getMeasuredWidth() > 0 ? original.getMeasuredWidth() : 20 * density;
            if (original.getMeasuredHeight() > 0) h = original.getMeasuredHeight();
        }
        float after = isRadio(slot) || label ? styles.halfGap() : 2;
        float before = slot.equals("mobile") || slot.equals("stacked_mobile") || IconStyles.noSim(slot) ? 4 : after;
        return new Part(slot, state, padded(w, h, height, density, styles.style(slot), start, before, after), mark,
                mark == null ? original : null, mark == null && label ? state : null);
    }
    private Plan plain(View view, Item item, int height) {
        var style = styles.style(item.slot);
        if (style.size() == 100 && style.left() == 0 && style.right() == 0 && style.offset() == 0) return null;
        var bounds = box(item.naturalWidth, height, height, view.getResources().getDisplayMetrics().density, style, 0);
        return new Plan(bounds.extent(), new Part(item.slot, "", bounds, null, view, null), null, false, null);
    }

    static boolean isRadio(String slot) {
        return "wifi".equals(slot) || "mobile".equals(slot) || "stacked_mobile".equals(slot) || IconStyles.noSim(slot);
    }

    // Never retain a View in the value of the weak host map. A native child
    // also has its own invalidation and visibility lifecycle, so draw it live.
    private static boolean reusable(Plan plan) {
        return plan != null && plan != Plan.HIDDEN && plan.nativePair == null && plan.main.original == null
                && (plan.network == null || plan.network.original == null);
    }
    private static boolean samePart(Part a, Part b) {
        return a == b || a != null && b != null && a.slot.equals(b.slot) && a.state.equals(b.state)
                && a.box.equals(b.box) && (a.mark == null) == (b.mark == null);
    }
    // Called only for a state event, never across a preference change. A change
    // to another SIM or a hidden activity arrow need not re-record this row.
    boolean unchangedRadio(Plan previous, Plan next) {
        if (previous == Plan.HIDDEN && next == Plan.HIDDEN) return true;
        return reusable(previous) && reusable(next) && styles.has(NO_MOBILE_DATA)
                && styles.has(NO_WIFI_VERSION) && styles.has(NO_WIFI_DATA)
                && samePart(previous.main, next.main) && samePart(previous.network, next.network);
    }
    Plan prepared(View host, Item item, int height) {
        int dpi = host.getResources().getDisplayMetrics().densityDpi;
        // Some firmware variants update the speed without requesting a new measure.
        if (SpeedStyle.slot(item.slot) && styles.speed().enabled()) {
            long current = read(host, "mSpeed") instanceof Number n ? n.longValue() : Long.MIN_VALUE;
            if (current != item.speed) {
                item.speed = current;
                item.changed();
            }
        }
        if (item.cached != null && item.cachedHeight == height && item.cachedDensity == dpi)
            return item.cached;
        var next = plan(host, item, height);
        item.compact = null;
        item.styled = next != null;
        item.fit = next != null && next.network != null && styles.has(MERGE)
                ? next.fit(host.getResources().getDisplayMetrics().density, styles.halfGap()) : null;
        if (next == Plan.HIDDEN || reusable(next)) {
            item.cached = next;
            item.cachedHeight = height;
            item.cachedDensity = dpi;
        } else item.cached = null;
        return next;
    }
    Plan plan(View host, Item item, int height) {
        String slot = item.slot;
        if (height <= 0 || !active(slot)) return null;
        float d = host.getResources().getDisplayMetrics().density;
        if (slot.equals("dynamic_info")) return plain(host, item, height);
        boolean composed = slot.equals("stacked_mobile");
        if (SpeedStyle.slot(slot)) {
            var label = styles.speed().enabled() ? SpeedText.live(host, styles.speed()) : null;
            if (label == null) {
                if (styles.speed().enabled() && host.isAttachedToWindow())
                    DiagnosticReporter.report(DiagnosticPoint.ICON_SPEED, DiagnosticPoint.State.NATIVE);
                return plain(host, item, height);
            }
            float h = Math.min(height, label.height() * d);
            var bounds = padded(label.aspect() * h, h, height, d, styles.style(slot), 0, 2, 2);
            return new Plan(bounds.extent(), new Part(slot, "", bounds, label, null, null), null, false, null);
        }
        boolean merge = styles.has(MERGE);
        boolean useWifi = signals.showWifi(merge);
        if (slot.equals("wifi")) {
            if (merge && signals.route != StatusRoutes.Path.UNKNOWN && !useWifi) return Plan.HIDDEN;
            Part wifi = wifi(host, height, 0);
            if (useWifi && wifi != null && dataAnchor(host) != null) return Plan.HIDDEN;
            if (wifi != null && wifi.mark != null) return new Plan(wifi.box.extent(), wifi, null, true, null);
            return plain(host, item, height);
        }
        if (slot.equals("battery")) {
            if (signals.battery < 0 || !IconParts.compose(styles, slot,
                    IconStyles.powerState(signals.battery, signals.charging, signals.saver))) {
                item.batteryMotion = null;
                return plain(host, item, height);
            }
            float h = Math.min(height, 12 * d);
            Box b = padded(h * 32 / 15, h, height, d, styles.style(slot), 0, styles.halfGap(), 0);
            return new Plan(b.extent(), new Part(slot, "", b, null, null, null), null, false, null);
        }
        if (IconStyles.noSim(slot) && styles.style(slot).ios() && styles.image(slot, "default") == null) {
            if (signals.airplane) return Plan.HIDDEN;
            if (!signals.noSim) {
                // Some builds also publish an empty slot alongside the other active SIM.
                if (!slot.equals("nosim_all") && signals.activeIds != null && !signals.activeIds.isEmpty()
                        && peer(host, "mobile", -1) != null) return Plan.HIDDEN;
                return plain(host, item, height);
            }
            if (!slot.equals("nosim_all") && (peer(host, "nosim_all", -1) != null
                    || slot.equals("nosim_two") && peer(host, "nosim_one", -1) != null)) return Plan.HIDDEN;
        }
        if (!slot.equals("mobile") && !composed) {
            String state = switch (slot) {
                case "volume" -> signals.ringer;
                case "bluetooth" -> bluetooth != null ? bluetooth.state() : null;
                default -> "default";
            };
            if (state == null) return plain(host, item, height);
            Part part = symbol(host, slot, state, null, height, 0, false);
            return part == null ? plain(host, item, height) : new Plan(part.box.extent(), part, null, false, null);
        }
        int sub = composed ? signals.data : number(host, "getSubId", signals.data);
        if (signals.airplane) return styles.style(slot).ios() ? Plan.HIDDEN : plain(host, item, height);
        if (signals.noSim && styles.style(slot).ios()) {
            // Older layouts can reuse the mobile view instead of publishing a no-SIM slot.
            if (peer(host, "nosim_all", -1) != null || peer(host, "nosim_one", -1) != null
                    || peer(host, "nosim_two", -1) != null) return Plan.HIDDEN;
            Part empty = symbol(host, "nosim_all", "default", null, height, 0, false);
            return empty == null ? plain(host, item, height) : new Plan(empty.box.extent(), empty, null, false, null);
        }
        if (signals.activeIds != null && signals.activeIds.isEmpty()) return plain(host, item, height);
        int selected = signals.selected();
        if (selected >= 0) {
            int hostId = composed ? selected : number(host, "getSubId", -1);
            if (hostId >= 0 && hostId != selected && peer(host, "mobile", selected) != null) return Plan.HIDDEN;
            if (hostId == selected) {
                Part single = singleSignal(host, selected, height, composed);
                if (single != null) {
                    if (!composed && selected == signals.data && single.mark == null && !merge && !styles.changed("network"))
                        return plain(host, item, height);
                    return withNetwork(host, item, height, single, null, signals.service(signals.data), composed, selected);
                }
            }
        }
        var service = signals.service(sub);
        if (service.nativeOnly()) return plain(host, item, height);
        boolean data = composed || signals.data < 0 || sub == signals.data;
        StatusSignals.Pair pair = composed ? stacked.strength(signals) : styles.has(STACK) ? signals.pair() : null;
        if (!composed && !data && pair != null && styles.has(STACK) && peer(host, "mobile", signals.data) != null)
            return Plan.HIDDEN;
        boolean combine = composed || data && styles.has(STACK) && pair != null;
        Part signal;
        NativePair nativePair = null;
        if (combine) {
            if (pair == null) return plain(host, item, height);
            service = pair.upper();
            signal = symbol(host, "stacked_mobile", pair.key(), null, height, 0, styles.has(STACK));
            if (signal == null) {
                boolean redrawArrows = styles.has(NO_MOBILE_DATA) && stacked.activity > 0 && !stacked.handlesArrows();
                if (!merge && !styles.has(NO_TYPE) && !hidden(item,"network") && !redrawArrows && !styles.changed("network"))
                    return plain(host, item, height);
                nativePair = nativePair(host, pair);
                if (nativePair == null) return plain(host, item, height);
                signal = new Part(slot, pair.key(), padded(19 * d, 16 * d, height, d, styles.style(slot), 0, 2, 2), null, null, null);
            }
        } else {
            View original = child(host, "mobile_signal");
            int bars = level(original, signals.bars(sub), 4);
            signal = symbol(host, slot, service.key(bars), original, height, 0, false);
            if (signal == null) return plain(host, item, height);
            if (signal.mark == null && !merge && !styles.changed("network")) return plain(host, item, height);
        }
        if (data) return withNetwork(host, item, height, signal, nativePair, service, composed, sub);
        return new Plan(signal.box.extent(), signal, null, service.allowsType() && signals.showType(merge), nativePair);
    }

    private Plan withNetwork(View host, Item item, int height, Part signal, NativePair nativePair,
                             StatusSignals.Service service, boolean composed, int displayed) {
        int width = signal.box.extent();
        boolean merge = styles.has(MERGE);
        Part network = null;
        if (signals.showWifi(merge)) {
            View wifi = wifiSource(host);
            if (wifi != null && dataAnchor(wifi) == host) network = wifi(wifi, height, width);
        } else if (!hidden(item,"network")
                && service.allowsType() && signals.showType(merge) && (merge || !styles.has(NO_TYPE))) {
            View owner = !composed && displayed != signals.data ? peer(host, "mobile", signals.data) : host;
            String type = owner == null ? signals.type() : network(owner, composed);
            if (type != null) network = symbol(host, "network", type, null, height, width, false);
        }
        if (network != null) width += network.box.extent();
        return new Plan(width, signal, network, service.allowsType() && signals.showType(merge), nativePair);
    }

    private Part wifi(View host, int height, float x) {
        View original = child(host, "wifi_signal");
        int bars = host.getVisibility() == View.GONE ? signals.wifiLevel : level(original, signals.wifiLevel, 3);
        String state = signals.wifiWarning ? "warning" : bars < 0 ? "" : Integer.toString(bars);
        return symbol(host, "wifi", state, original, height, x, false);
    }

    boolean draw(Canvas canvas, View host, Item item, Plan plan) {
        if (plan == Plan.HIDDEN) return true;
        // The temporary icon in DynamicContentLayout has no StatusIconContainer. Its
        // getVisibleState stays at the constructor default (2) even while the tip is visible.
        if (plan == null || number(host, "getVisibleState", 0) != 0
                && !DynamicStatusEvents.isTip(host)) return false;
        if (SpeedStyle.slot(item.slot) && !SpeedText.transform(host, canvas)) return true;
        var main = plan.main;
        int color = tint(host, item);
        if ("battery".equals(item.slot)) updateBattery(host, item, color);
        if (!content(canvas, host, item, plan, color)) return false;
        DiagnosticPoint.ICONS.observed();
        DiagnosticPoint.ICON_STYLE.observed();
        if ("battery".equals(item.slot)) {
            DiagnosticPoint.ICON_POWER.observed();
            if (batteryText.enabled()) DiagnosticPoint.BATTERY.observed("styled");
        } else if (SpeedStyle.slot(item.slot) && main.mark != null) DiagnosticPoint.ICON_SPEED.observed();
        else if ("bluetooth".equals(item.slot) && main.mark != null)
            DiagnosticPoint.ICON_ACCESSORY.observed();
        else if (isRadio(item.slot))
            DiagnosticPoint.ICON_RADIO.observed();
        if (!styles.has(NO_MOBILE_DATA) || !styles.has(NO_WIFI_DATA) || !styles.has(NO_WIFI_VERSION)) {
            if (plan.badges) {
                View owner = main.slot.equals("wifi") && !item.slot.equals("wifi") ? peer(host, "wifi", -1) : host;
                if (item.slot.equals("mobile") && signals.selected() >= 0 && signals.selected() != signals.data)
                    owner = peer(host, "mobile", signals.data);
                if (owner != null) badges(canvas, owner, main, color, item.slot.equals("stacked_mobile"));
            }
            if (plan.network != null && plan.network.slot.equals("wifi")) {
                var wifi = peer(host, "wifi", -1);
                if (wifi != null) badges(canvas, wifi, plan.network, color, false);
            }
        }
        return true;
    }

    private void updateBattery(View host, Item item, int color) {
        String state = IconStyles.powerState(signals.battery, signals.charging, signals.saver);
        if (item.batteryMotion == null) item.batteryMotion = new BatteryColors.Motion();
        var motion = item.batteryMotion;
        var before = motion.colors();
        float dark = BatteryColors.appliedDark(color, item.batteryDark);
        float scale = !(item.keyguard && dozing) && host.isAttachedToWindow() && host.getWindowVisibility() == View.VISIBLE
                ? android.animation.ValueAnimator.getDurationScale() : 0;
        motion.update(state, color, dark, android.view.animation.AnimationUtils.currentAnimationTimeMillis(), scale);
        if (motion.colors() != before) item.recorded = null;
        if (motion.moving()) host.postInvalidateOnAnimation();
    }

    private boolean content(Canvas canvas, View host, Item item, Plan plan, int color) {
        int detail = item.keyguard && lockDetail != 255
                && (plan.levels() || item.batteryMotion != null && signals.battery < 100)
                ? LockscreenInk.forTint(lockDetail, color) : 255;
        if (!canvas.isHardwareAccelerated() || item.softwareOnly || item.cached != plan && item.compact != plan)
            return paintContent(canvas, host, item, plan, color, detail);
        int ink = color | Color.BLACK;
        try {
            if (item.node == null) {
                item.node = new RenderNode("Status icon " + item.slot);
                item.node.setClipToBounds(false);
            }
            RenderNode node = item.node;
            if (item.recorded != plan || item.recordedInk != ink || item.recordedDetail != detail || !node.hasDisplayList()) {
                // Without group compositing HWUI can multiply each draw (including
                // DST_OUT) by the tint alpha. The track then leaks into the numbers.
                // Bound the layer by the artwork, not the spacing-adjusted slot.
                boolean composite = item.batteryMotion != null;
                if ("battery".equals(item.slot)) node.setUseCompositingLayer(composite, null);
                int left = 0, top = 0;
                if (composite) {
                    Box b = plan.main.box;
                    left = (int) Math.floor(b.x);
                    top = (int) Math.floor(b.y);
                    node.setPosition(left, top, (int) Math.ceil(b.x + b.width), (int) Math.ceil(b.y + b.height));
                } else node.setPosition(0, 0, plan.width, item.cachedHeight);
                item.recorded = null;
                Canvas recording = node.beginRecording();
                try {
                    if (composite) recording.translate(-left, -top);
                    if (!paintContent(recording, host, item, plan, ink, detail)) return false;
                } finally { node.endRecording(); }
                item.recorded = plan;
                item.recordedInk = ink;
                item.recordedDetail = detail;
            }
            // View/ancestor alpha and the OEM mirror transition are already
            // applied by their respective owners. Only the ink alpha belongs here.
            node.setAlpha(Color.alpha(color) / 255f);
            canvas.drawRenderNode(node);
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            item.softwareOnly = true;
            item.node = null;
            item.recorded = null;
            return paintContent(canvas, host, item, plan, color, detail);
        }
    }
    private boolean paintContent(Canvas canvas, View host, Item item, Plan plan, int color, int detail) {
        var main = plan.main;
        if ("battery".equals(item.slot))
            return artwork.battery(host.getContext(), canvas, styles, main.box.rect(), color,
                    signals.battery, signals.charging, signals.saver, batteryText,
                    item.batteryMotion == null ? null : item.batteryMotion.colors(), detail);
        if (plan.nativePair != null) {
            if (!stackedDrawable(canvas, host, plan.nativePair.top, main.box, color)
                    || !stackedDrawable(canvas, host, plan.nativePair.bottom, main.box, color)) return false;
        } else if (!part(canvas, host, main, color, detail)) return false;
        return plan.network == null || part(canvas, host, plan.network, color, detail);
    }
    private boolean part(Canvas canvas, View host, Part part, int color, int detail) {
        RectF target = part.box.rect();
        if (part.mark != null) {
            part.mark.draw(canvas, target, color, detail);
        } else if (part.text != null) {
            text.setColor(color);
            text.setTextSize(target.height());
            canvas.drawText(part.text, target.centerX(), target.centerY() - (text.ascent() + text.descent()) / 2, text);
        } else if (part.original != null && part.original != host) {
            return original(canvas, part.original, target);
        } else return false;
        return true;
    }
    private static boolean original(Canvas canvas, View view, RectF box) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        int save = canvas.save();
        try {
            canvas.translate(box.left, box.top);
            canvas.scale(box.width() / view.getWidth(), box.height() / view.getHeight());
            view.draw(canvas);
            return true;
        } finally { canvas.restoreToCount(save); }
    }
    private static boolean stackedDrawable(Canvas canvas, View host, int id, Box bounds, int color) {
        if (id <= 0) return false;
        Drawable drawable = androidx.core.content.res.ResourcesCompat.getDrawable(host.getResources(), id, host.getContext().getTheme());
        if (drawable == null) return false;
        drawable.mutate().setTint(color);
        Rect rect = new Rect();
        bounds.rect().round(rect);
        drawable.setBounds(rect);
        drawable.draw(canvas);
        return true;
    }
    private void badges(Canvas canvas, View host, Part part, int color, boolean composed) {
        var b = part.box;
        float size = Math.min(b.height * .55f, b.width * .48f);
        var end = new RectF(b.x + b.width - size, b.y + b.height - size, b.x + b.width, b.y + b.height);
        if (part.slot.equals("wifi")) {
            if (!styles.has(NO_WIFI_VERSION)) {
                var left = new RectF(b.x, end.top, b.x + size, end.bottom);
                badge(canvas, host, left, "wifi_left", "wifi_left_tv");
            }
            if (!styles.has(NO_WIFI_DATA)) {
                View arrows = child(host, "wifi_inout");
                if (visible(arrows)) original(canvas, arrows, arrows.getWidth() > size * 1.8f ? b.rect() : end);
                else badge(canvas, host, end, "wifi_in", "wifi_out");
            }
        } else if (!styles.has(NO_MOBILE_DATA)) {
            if (composed && stacked.activity > 0)
                stackedDrawable(canvas, host, stacked.activity, new Box(end.left, end.top, size, size, 0), color);
            else badge(canvas, host, end, "data_inout", "data_inout_alone", "mobile_in", "mobile_out");
        }
    }
    private void badge(Canvas canvas, View host, RectF bounds, String... names) {
        for (String name : names) {
            var view = child(host, name);
            if (visible(view)) original(canvas, view, bounds);
        }
    }
}
