package dev.howard.colorosenhance.icons;

import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Network availability and the system user's hidden icons always remain authoritative. */
public record StatusIconConfig(boolean enabled, int bluetoothMode, Set<String> shadeOnly, boolean forceHdHome,
                               boolean keyguardFollow,boolean orderEnabled,IconOrder order, StatusBarAppearance appearance,
                               boolean overflowCountEnabled, boolean keyguardOrder, int shadeAnimation, boolean wakeContrast,
                               Set<String> hidden) {
    public static final String GROUP = "icons", PREFIX = "shade_only.", HIDDEN = "hidden.";
    public static final java.util.List<String> DISPLAY = java.util.List.of("跟随系统", "仅下拉后显示", "始终隐藏");
    public static final String NOTIFICATION_OVERFLOW_COUNT = "notification_overflow_count";
    public static final String KEYGUARD_ORDER = "keyguard_order", SHADE_ANIMATION = "shade_animation";
    public static final String WAKE_CONTRAST = "wake_contrast";
    public static final java.util.List<String> ANIMATIONS = java.util.List.of("淡入淡出", "从右向左展开并淡入");
    public static final String[] BLUETOOTH_LABELS = {"跟随系统", "仅连接时可见", "仅连接耳机或有电量的设备时可见"};
    public StatusIconConfig { shadeOnly = Set.copyOf(shadeOnly);hidden=Set.copyOf(hidden);order=java.util.Objects.requireNonNull(order).withoutFixedSlots(); }
    public StatusIconConfig(boolean enabled,int bluetoothMode,Set<String> shadeOnly,boolean forceHdHome,boolean keyguardFollow){
        this(enabled,bluetoothMode,shadeOnly,forceHdHome,keyguardFollow,false,IconOrder.EMPTY,StatusBarAppearance.STOCK,false,true,0,false,Set.of());
    }
    public static boolean validSlot(String slot) {
        // Used during panel layout as well as preference decoding. Avoid
        // compiling an ICU regular expression for every slot on every frame.
        if (slot == null || slot.isEmpty() || slot.length() > 96) return false;
        for (int i = 0; i < slot.length(); i++) {
            char c = slot.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') continue;
            if (i == 0 || (c != '.' && c != ':' && c != '-')) return false;
        }
        return true;
    }
    public static boolean validValue(String key, Object value) {
        if (LockCarrierPolicy.MODE.equals(key)) return value instanceof Integer n && n >= 0 && n < LockCarrierPolicy.MODES.size();
        if (LockCarrierPolicy.PRIORITY.equals(key)) return value instanceof Integer n && n >= 0 && n < LockCarrierPolicy.PRIORITIES.size();
        if (key != null && MobileDisplay.KEYS.contains(key)) return MobileDisplay.valid(key, value);
        if (IconStyles.KEY.equals(key)) return IconStyles.valid(value);
        if ("enabled".equals(key) || "force_hd_home".equals(key) || "keyguard_follow".equals(key) || "order_enabled".equals(key)
                || KEYGUARD_ORDER.equals(key) || WAKE_CONTRAST.equals(key) || NOTIFICATION_OVERFLOW_COUNT.equals(key)) return value instanceof Boolean;
        if (SHADE_ANIMATION.equals(key)) return value instanceof Integer n && n >= 0 && n < ANIMATIONS.size();
        if (IconOrder.KEY.equals(key))return value instanceof String text && IconOrder.valid(text);
        if ("bluetooth_mode".equals(key)) return value instanceof Integer n && n >= 0 && n <= 2;
        var appearanceSetting = StatusBarAppearance.setting(key);
        if (appearanceSetting != null) return appearanceSetting.accepts(value);
        return displayKey(key) && value instanceof Boolean;
    }
    public static boolean displayKey(String key) {
        if (key == null) return false;
        if (key.startsWith(PREFIX)) return validSlot(key.substring(PREFIX.length()));
        if (!key.startsWith(HIDDEN)) return false;
        String slot = key.substring(HIDDEN.length());
        return validSlot(slot) && !IconOrder.NOTIFICATIONS.equals(slot);
    }
    public static StatusIconConfig from(Map<String, ?> values) {
        int mode = values.get("bluetooth_mode") instanceof Integer n && n >= 0 && n <= 2 ? n : 0;
        Set<String> selected = new HashSet<>();
        Set<String> hidden = new HashSet<>();
        values.forEach((key, value) -> {
            if (!Boolean.TRUE.equals(value) || !displayKey(key)) return;
            if (key.startsWith(PREFIX)) selected.add(key.substring(PREFIX.length()));
            else hidden.add(key.substring(HIDDEN.length()));
        });
        selected.removeAll(hidden);
        IconOrder order=IconOrder.EMPTY;
        try{if(values.get(IconOrder.KEY) instanceof String text)order=IconOrder.decode(text);}catch(IllegalArgumentException ignored){/* Native defaults. */}
        return new StatusIconConfig(Boolean.TRUE.equals(values.get("enabled")), mode, selected,
                Boolean.TRUE.equals(values.get("force_hd_home")),!Boolean.FALSE.equals(values.get("keyguard_follow")),
                Boolean.TRUE.equals(values.get("order_enabled")),order,StatusBarAppearance.from(values),
                Boolean.TRUE.equals(values.get(NOTIFICATION_OVERFLOW_COUNT)), !Boolean.FALSE.equals(values.get(KEYGUARD_ORDER)),
                Integer.valueOf(1).equals(values.get(SHADE_ANIMATION)) ? 1 : 0,
                Boolean.TRUE.equals(values.get(WAKE_CONTRAST)),hidden);
    }
    public int display(String slot) { return hidden.contains(slot) ? 2 : shadeOnly.contains(slot) ? 1 : 0; }
    boolean hidden(String slot, String location) {
        return enabled && slot != null && hidden.contains(slot) && appliesTo(location);
    }
    boolean hidden(android.view.View view, String slot, String location) {
        if (!enabled || hidden.isEmpty()) return false;
        return hidden(slot, location) || DynamicStatusEvents.matches(view, slot, hidden) && appliesTo(location);
    }
    boolean shade(android.view.View view, String slot) {
        return !shadeOnly.isEmpty() && (shadeOnly.contains(slot) || DynamicStatusEvents.matches(view, slot, shadeOnly));
    }
    boolean reveals(android.view.View view, String slot) {
        return enabled && shadeAnimation == 1 && slot != null && !"clock".equals(slot) && shade(view, slot);
    }
    public boolean ordersHome(){return enabled && orderEnabled;}
    public boolean ordersKeyguard(){return ordersHome() && keyguardOrder && !order.equals(IconOrder.EMPTY);}
    boolean reveals(String slot){return reveals(null,slot);}
    boolean showsOverflowCount() { return enabled && overflowCountEnabled; }
    StatusBarAppearance homeAppearance() { return enabled ? appearance : StatusBarAppearance.STOCK; }
    IconOrder homeOrder() { return ordersHome() ? order : IconOrder.EMPTY; }
    boolean placesSystemIcons() {
        return enabled && (appearance.iconGap() != 0 || orderEnabled && (!order.left().isEmpty() || !order.right().isEmpty()));
    }
    public boolean appliesTo(String location) {
        return enabled && ("HOME".equals(location) || "QS".equals(location) || "SHADE_CARRIER_GROUP".equals(location)
                || (keyguardFollow && "KEYGUARD".equals(location)));
    }
    public boolean restricts(String slot, String location, BluetoothState bluetooth) {
        if (!appliesTo(location)) return false;
        if (hidden.contains(slot)) return true;
        if (("HOME".equals(location) || "KEYGUARD".equals(location)) && shadeOnly.contains(slot)) return true;
        return restrictsBluetooth(slot, location, bluetooth);
    }
    public boolean restrictsBluetooth(String slot, String location, BluetoothState bluetooth) {
        if (!"bluetooth".equals(slot) || bluetoothMode == 0 || !bluetooth.known()) return false;
        if (!appliesTo(location)) return false;
        if (!bluetooth.connected()) return true;
        return bluetoothMode == 2 && Boolean.FALSE.equals(bluetooth.qualified());
    }
    public record BluetoothState(boolean known, boolean connected, Boolean qualified) {
        public static BluetoothState unknown() { return new BluetoothState(false, false, null); }
    }
}
