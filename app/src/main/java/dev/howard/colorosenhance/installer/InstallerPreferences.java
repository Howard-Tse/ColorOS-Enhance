package dev.howard.colorosenhance.installer;

import java.util.Map;

public final class InstallerPreferences {
    public static final String TARGET_KEY="target_package";
    public static final String SKIP_ADB_CONFIRMATION="skip_adb_confirmation";

    static String target(Map<String, ?> values) {
        Object selected = values.get(TARGET_KEY);
        return selected instanceof String text && validPackage(text) ? text : "";
    }

    public static boolean validPackage(String value) {
        return value!=null && value.length()<=255 && (value.isEmpty()
                || value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"));
    }
    private InstallerPreferences() {}
}
