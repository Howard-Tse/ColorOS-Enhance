package dev.howard.colorosenhance.icons;

import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Network availability and the system user's hidden icons always remain authoritative. */
public record StatusIconConfig(boolean enabled, int bluetoothMode, Set<String> shadeOnly, boolean forceHdHome,
                               boolean keyguardFollow,boolean orderEnabled,IconOrder order, StatusBarAppearance appearance,
                               boolean overflowCountEnabled) {
    public static final String GROUP = "icons", PREFIX = "shade_only.";
    public static final String NOTIFICATION_OVERFLOW_COUNT = "notification_overflow_count";
    public static final String[] BLUETOOTH_LABELS = {"跟随系统", "仅连接时可见", "仅连接耳机或有电量的设备时可见"};
    public StatusIconConfig { shadeOnly = Set.copyOf(shadeOnly);order=java.util.Objects.requireNonNull(order).withoutFixedSlots(); }
    public StatusIconConfig(boolean enabled,int bluetoothMode,Set<String> shadeOnly,boolean forceHdHome,boolean keyguardFollow){
        this(enabled,bluetoothMode,shadeOnly,forceHdHome,keyguardFollow,false,IconOrder.EMPTY,StatusBarAppearance.STOCK,false);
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
        if (IconStyles.KEY.equals(key)) return IconStyles.valid(value);
        if ("enabled".equals(key) || "force_hd_home".equals(key) || "keyguard_follow".equals(key) || "order_enabled".equals(key)
                || NOTIFICATION_OVERFLOW_COUNT.equals(key)) return value instanceof Boolean;
        if (IconOrder.KEY.equals(key))return value instanceof String text && IconOrder.valid(text);
        if ("bluetooth_mode".equals(key)) return value instanceof Integer n && n >= 0 && n <= 2;
        var appearanceSetting = StatusBarAppearance.setting(key);
        if (appearanceSetting != null) return appearanceSetting.accepts(value);
        return key != null && key.startsWith(PREFIX) && validSlot(key.substring(PREFIX.length())) && value instanceof Boolean;
    }
    public static StatusIconConfig from(Map<String, ?> values) {
        int mode = values.get("bluetooth_mode") instanceof Integer n && n >= 0 && n <= 2 ? n : 0;
        Set<String> selected = new HashSet<>();
        values.forEach((key, value) -> {
            if (key.startsWith(PREFIX) && Boolean.TRUE.equals(value) && validSlot(key.substring(PREFIX.length())))
                selected.add(key.substring(PREFIX.length()));
        });
        IconOrder order=IconOrder.EMPTY;
        try{if(values.get(IconOrder.KEY) instanceof String text)order=IconOrder.decode(text);}catch(IllegalArgumentException ignored){/* Native defaults. */}
        return new StatusIconConfig(Boolean.TRUE.equals(values.get("enabled")), mode, selected,
                Boolean.TRUE.equals(values.get("force_hd_home")),!Boolean.FALSE.equals(values.get("keyguard_follow")),
                Boolean.TRUE.equals(values.get("order_enabled")),order,StatusBarAppearance.from(values),
                Boolean.TRUE.equals(values.get(NOTIFICATION_OVERFLOW_COUNT)));
    }
    public boolean ordersHome(){return enabled && orderEnabled;}
    boolean showsOverflowCount() { return enabled && overflowCountEnabled; }
    StatusBarAppearance homeAppearance() { return enabled ? appearance : StatusBarAppearance.STOCK; }
    IconOrder homeOrder() { return ordersHome() ? order : IconOrder.EMPTY; }
    boolean placesSystemIcons() {
        return enabled && (appearance.iconGap() != 0 || orderEnabled && (!order.left().isEmpty() || !order.right().isEmpty()));
    }
    public boolean appliesTo(String location) {
        return enabled && (Set.of("HOME","QS","SHADE_CARRIER_GROUP").contains(location==null?"":location)
                || (keyguardFollow && "KEYGUARD".equals(location)));
    }
    public boolean restricts(String slot, String location, BluetoothState bluetooth) {
        if (!appliesTo(location)) return false;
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
