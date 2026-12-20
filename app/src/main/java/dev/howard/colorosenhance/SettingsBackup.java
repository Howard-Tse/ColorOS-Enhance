package dev.howard.colorosenhance;

import android.content.Context;
import android.content.SharedPreferences;
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig;
import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot;
import dev.howard.colorosenhance.icons.IconOrder;
import dev.howard.colorosenhance.icons.StatusIconCatalog;
import dev.howard.colorosenhance.icons.StatusIconConfig;
import dev.howard.colorosenhance.installer.InstallerPreferences;
import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.navigation.NavigationFollowModule;
import dev.howard.colorosenhance.navigation.NavigationInsetRules;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.lsposed.fluidcloud.CapsuleSize;
import dev.lsposed.fluidcloud.MediaWaveBands;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import dev.howard.colorosenhance.icons.IconStyleBackup;
import dev.howard.colorosenhance.icons.IconStyleCatalog;
import dev.howard.colorosenhance.icons.IconStyles;

/** Portable settings snapshots. Missing keys are untouched; explicit nulls restore defaults. */
final class SettingsBackup {
    static final String FORMAT = "coloros-enhance-settings";
    static final int MAX_BYTES = 512 * 1024;
    static final String UI = SettingsPresentation.PREFERENCES;
    static final String UPDATES = "app_updates";
    static final String MANAGEMENT = "management";
    static final String APPEARANCE = "appearance";
    static final String NOTIFICATION_APPS = "notification_apps";
    static final String NOTIFICATION_APPS_TITLE = "通知转流体云逐应用设置";
    static final String NAVIGATION_INSET_APPS = "navigation_inset_apps";
    static final String NAVIGATION_INSET_APPS_TITLE = "应用与页面留白规则";
    private static final Set<String> APP_RULE_FIELDS = Set.of("allowed", "denied", "appFloating", "overrides",
            "clones", "appCapsule");
    private static final String LAUNCHER = "launcher_visible";
    private static final String LEGACY_GLASS = "liquid_navigation";
    private static final String MOVED_HANDLE = NavigationFollowModule.HIDE_CONTROL_CENTER_HANDLE;
    private static final String NAV = NavigationFollowModule.GROUP;
    private static final Map<String, Set<String>> KEYS = settingKeys();

    record Issue(String path, String reason) {}
    enum ImportMode {
        SKIP, REPLACE, MERGE_LOCAL, MERGE_FILE;

        boolean merges() { return this == MERGE_LOCAL || this == MERGE_FILE; }
    }
    record Plan(Map<String, Map<String, Object>> groups, List<Issue> issues,
                ImportMode navigationMode, ImportMode notificationMode, Set<String> skippedIcons) {}
    record Result(int restored, List<Issue> issues) {}
    record Scope(String key, String title) {}
    static final class BackupException extends IllegalArgumentException {
        BackupException(String message) { super(message); }
    }

    static List<Scope> exportScopes() {
        var scopes = new ArrayList<Scope>();
        for (SettingsCatalog.Group group : SettingsCatalog.GROUPS) {
            scopes.add(new Scope(group.key(), switch (group.key()) {
                case "cloud" -> "流体云与通知全局规则";
                case "battery" -> "电池内显文字与位置";
                case ControlCenterConfig.GROUP -> "控制中心增强（含自由编辑的磁贴布局）";
                case "icons" -> "状态栏图标（含电池样式、图片与部件）";
                default -> group.title();
            }));
            if ("cloud".equals(group.key())) scopes.add(new Scope(NOTIFICATION_APPS, NOTIFICATION_APPS_TITLE));
            if (NAV.equals(group.key())) scopes.add(new Scope(NAVIGATION_INSET_APPS, NAVIGATION_INSET_APPS_TITLE));
        }
        scopes.add(new Scope(UI, "应用外观与底部导航"));
        scopes.add(new Scope("integration", "系统设置入口"));
        scopes.add(new Scope(MANAGEMENT, "桌面图标"));
        scopes.add(new Scope(UPDATES, "更新偏好"));
        return List.copyOf(scopes);
    }

    static String export(EnhanceApplication app, Set<String> scopes) {
        return export(app, scopes, new ArrayList<>());
    }

    static String export(EnhanceApplication app, Set<String> scopes, List<Issue> issues) {
        var snapshot = new LinkedHashMap<String, Map<String, ?>>();
        SettingsCoordinator coordinator = app.settings();
        synchronized (coordinator) {
            coordinator.refresh();
            for (String group : KEYS.keySet()) {
                if (!SettingsCoordinator.knownGroup(group) || !includesGroup(scopes, group)) continue;
                var state = coordinator.read(group);
                if (state == null || !state.writable())
                    throw invalid("无法读取模块设置，请检查 LSPosed 配置服务后再导出。");
                snapshot.put(group, state.values());
            }
        }
        if (scopes.contains(UI)) {
            var ui = new LinkedHashMap<String, Object>(preferences(app, UI).getAll());
            if (!ui.containsKey(SettingsPresentation.NAVIGATION_STYLE) && Boolean.TRUE.equals(ui.get(LEGACY_GLASS)))
                ui.put(SettingsPresentation.NAVIGATION_STYLE, 2);
            snapshot.put(UI, ui);
        }
        if (scopes.contains(UPDATES)) snapshot.put(UPDATES, app.updatePreferences().getAll());
        if (scopes.contains(MANAGEMENT)) snapshot.put(MANAGEMENT, Map.of(LAUNCHER, new LauncherVisibility(app).visible()));
        return encode(snapshot, scopes, scopes.contains("icons") ? StatusIconCatalog.slots(app) : List.of(), issues);
    }

    static String encode(Map<String, ? extends Map<String, ?>> snapshot, Set<String> scopes, List<String> iconSlots) {
        return encode(snapshot, scopes, iconSlots, new ArrayList<>());
    }

    static String encode(Map<String, ? extends Map<String, ?>> snapshot, Set<String> scopes, List<String> iconSlots,
                         List<Issue> issues) {
        try {
            var skippedIcons = new LinkedHashSet<String>();
            var settings = new JSONObject();
            for (String group : KEYS.keySet()) {
                boolean included = scopes.contains(group);
                boolean cloud = "cloud".equals(group);
                boolean appRules = cloud && scopes.contains(NOTIFICATION_APPS);
                Map<String, ?> stored = snapshot.get(group);
                if (stored == null || !includesGroup(scopes, group)) continue;
                var values = new JSONObject();
                if (included) {
                    var keys = new LinkedHashSet<>(KEYS.get(group));
                    if (StatusIconConfig.GROUP.equals(group)) {
                        var slots = new LinkedHashSet<>(iconSlots);
                        slots.addAll(IconStyleCatalog.slots(iconSlots));
                        slots.addAll(dev.howard.colorosenhance.icons.DynamicStatusEvents.keys());
                        slots.add("network");
                        for (String slot : slots) if (StatusIconConfig.validSlot(slot)) {
                            keys.add(StatusIconConfig.PREFIX + slot);
                            keys.add(StatusIconConfig.HIDDEN + slot);
                        }
                        stored.keySet().stream().filter(key -> knownKey(group, key)).sorted().forEach(keys::add);
                    }
                    for (String key : keys) {
                        if (cloud && NotificationCloudRules.KEY.equals(key)) continue;
                        if (NAV.equals(group) && NavigationInsetRules.KEY.equals(key)) continue;
                        Object value = stored.get(key);
                        // A missing layout may still be waiting for migration from SystemUI.
                        if (FreeTileSnapshot.KEY.equals(key) && value == null) continue;
                        if (value == null) values.put(key, JSONObject.NULL);
                        else if (IconStyles.KEY.equals(key) && value instanceof String text) {
                            try { values.put(key, IconStyleBackup.checked(text, skippedIcons)); }
                            catch (IllegalArgumentException invalid) { issues.add(new Issue("状态栏图标", "样式格式异常，未导出样式")); }
                        }
                        else if (validValue(group, key, value)) values.put(key, normalize(group, key, value));
                        else issues.add(new Issue(group + " / " + key, "值无效，未导出"));
                    }
                }
                if (cloud) {
                    exportRules(stored, included, appRules, values);
                    if (!values.has(NotificationCloudRules.KEY)) issues.add(new Issue("通知转流体云", "规则无效，未导出"));
                }
                if (NAV.equals(group) && scopes.contains(NAVIGATION_INSET_APPS)) {
                    Object configured = stored.get(NavigationInsetRules.KEY);
                    if (configured == null) values.put(NavigationInsetRules.KEY, JSONObject.NULL);
                    else if (validValue(group, NavigationInsetRules.KEY, configured))
                        values.put(NavigationInsetRules.KEY, configured);
                    else issues.add(new Issue(NAVIGATION_INSET_APPS_TITLE, "规则无效，未导出"));
                }
                settings.put(group, values);
            }
            var document = new JSONObject().put("format", FORMAT).put("schema", 1)
                    .put("versionName", BuildConfig.VERSION_NAME).put("versionCode", BuildConfig.VERSION_CODE)
                    .put("settings", settings);
            if (!skippedIcons.isEmpty()) {
                document.put("skippedIcons", new JSONArray(skippedIcons));
                for (String part : skippedIcons) issues.add(new Issue("状态栏图标 / " + part, "无效或重复，未导出"));
            }
            String encoded = document.toString(2);
            if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw invalid("配置文件过大。");
            return encoded;
        } catch (JSONException failure) { throw invalid("无法生成配置文件。"); }
    }

    private static boolean includesGroup(Set<String> scopes, String group) {
        return scopes.contains(group) || "cloud".equals(group) && scopes.contains(NOTIFICATION_APPS)
                || NAV.equals(group) && scopes.contains(NAVIGATION_INSET_APPS);
    }

    private static void exportRules(Map<String, ?> stored, boolean global, boolean apps, JSONObject values) throws JSONException {
        Object encoded = stored.get(NotificationCloudRules.KEY);
        NotificationCloudRules rules = encoded instanceof String text ? NotificationCloudRules.parse(text)
                : encoded == null ? NotificationCloudRules.DEFAULT : null;
        if (rules == null) return;
        var all = ruleJson(rules);
        var selected = new JSONObject().put("schema", all.get("schema"));
        for (var keys = all.keys(); keys.hasNext();) {
            String key = keys.next();
            if (!"schema".equals(key) && (APP_RULE_FIELDS.contains(key) ? apps : global)) selected.put(key, all.get(key));
        }
        values.put(NotificationCloudRules.KEY, selected.toString());
    }

    static String read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw invalid("配置文件过大。");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    static Plan decode(String text) {
        return decode(text, ImportMode.REPLACE, ImportMode.REPLACE);
    }

    static Plan decode(String text, ImportMode navigationMode, ImportMode notificationMode) {
        return decode(text, KEYS.keySet(), navigationMode, notificationMode);
    }

    static Plan decode(String text, Set<String> scopes, ImportMode navigationMode, ImportMode notificationMode) {
        if (text == null || text.length() > MAX_BYTES || text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw invalid("配置文件过大。");
        try {
            var reader = new JSONTokener(text.startsWith("\ufeff") ? text.substring(1) : text);
            if (!(reader.nextValue() instanceof JSONObject root) || reader.nextClean() != 0)
                throw invalid("配置文件格式无效。");
            if (!FORMAT.equals(root.opt("format")) || !(root.opt("schema") instanceof Integer schema)
                    || schema < 1 || !(root.opt("settings") instanceof JSONObject settings))
                throw invalid("无法识别此配置文件。");
            // App version is informational. A newer envelope with the same settings map is still readable.
            var issues = new ArrayList<Issue>();
            var groups = new LinkedHashMap<String, Map<String, Object>>();
            var skippedIcons = new LinkedHashSet<String>();
            for (var names = settings.keys(); names.hasNext();) {
                String group = names.next();
                if (!KEYS.containsKey(group)) {
                    issues.add(new Issue(display(group), "当前版本不支持此设置组"));
                    continue;
                }
                if (!(settings.opt(group) instanceof JSONObject fields)) {
                    if (scopes.contains(group) || NAV.equals(group) && navigationMode != ImportMode.SKIP
                            || "cloud".equals(group) && notificationMode != ImportMode.SKIP)
                        issues.add(new Issue(display(group), "设置组的格式无效"));
                    continue;
                }
                for (var entries = fields.keys(); entries.hasNext();) {
                    String key = entries.next();
                    Object value = fields.get(key);
                    String destination = group;
                    if ("icons".equals(group) && scopes.contains(group) && IconStyles.KEY.equals(key)
                            && value instanceof String raw) {
                        try {
                            value = IconStyleBackup.checked(raw, skippedIcons);
                            JSONArray skipped = root.optJSONArray("skippedIcons");
                            if (skipped != null && skipped.length() > 518) throw new IllegalArgumentException();
                            if (skipped != null) for (int i = 0; i < skipped.length(); i++)
                                skippedIcons.add(IconStyleBackup.safeKey(skipped.optString(i)));
                            for (String part : skippedIcons)
                                issues.add(new Issue("状态栏图标 / " + part, "未导入，保留本机设置"));
                        } catch (IllegalArgumentException invalid) {
                            issues.add(new Issue("状态栏图标", "样式格式异常，已保留本机样式"));
                            continue;
                        }
                    }
                    if (ControlCenterConfig.GROUP.equals(group) && MOVED_HANDLE.equals(key)) {
                        if (contains(settings, NAV, MOVED_HANDLE)) continue;
                        destination = NAV;
                    } else if (UI.equals(group) && LEGACY_GLASS.equals(key)) {
                        if (fields.has(SettingsPresentation.NAVIGATION_STYLE)) continue;
                        key = SettingsPresentation.NAVIGATION_STYLE;
                        if (value instanceof Boolean glass) value = glass ? 2 : 0;
                    }
                    importEntry(groups, issues, destination, key, value, scopes.contains(destination),
                            navigationMode, notificationMode);
                }
            }
            groups.replaceAll((key, value) -> Collections.unmodifiableMap(value));
            return new Plan(Collections.unmodifiableMap(groups), List.copyOf(issues), navigationMode, notificationMode,
                    Set.copyOf(skippedIcons));
        } catch (JSONException | StackOverflowError malformed) { throw invalid("配置文件格式无效。"); }
    }

    private static void importEntry(Map<String, Map<String, Object>> groups, List<Issue> issues,
                                    String group, String key, Object value, boolean includeGlobal,
                                    ImportMode navigationMode, ImportMode notificationMode) {
        String path = display(group) + " / " + display(key);
        boolean notificationRules = "cloud".equals(group) && NotificationCloudRules.KEY.equals(key);
        if (NAV.equals(group) && NavigationInsetRules.KEY.equals(key)) {
            if (navigationMode == ImportMode.SKIP || navigationMode.merges() && value == JSONObject.NULL) return;
        } else if (!includeGlobal && (!notificationRules || notificationMode == ImportMode.SKIP)) return;
        if (!knownKey(group, key)) {
            issues.add(new Issue(path, "当前版本不支持此设置项"));
            return;
        }
        boolean rulePatch = notificationRules && (value instanceof String
                || (!includeGlobal || notificationMode != ImportMode.REPLACE) && value == JSONObject.NULL);
        if (value != JSONObject.NULL && !rulePatch && !validValue(group, key, value)) {
            issues.add(new Issue(path, "值无效或超出当前版本支持范围"));
            return;
        }
        Object normalized;
        try {
            if (rulePatch) {
                var source = value == JSONObject.NULL ? ruleJson(NotificationCloudRules.DEFAULT) : new JSONObject((String) value);
                if (!includeGlobal || notificationMode == ImportMode.SKIP) {
                    for (var fields = source.keys(); fields.hasNext();) {
                        String field = fields.next();
                        if (!"schema".equals(field) && (APP_RULE_FIELDS.contains(field)
                                ? notificationMode == ImportMode.SKIP : !includeGlobal)) fields.remove();
                    }
                    if (source.length() == 0 || source.length() == 1 && source.has("schema")) return;
                }
                var parsed = parseRules(source);
                if (parsed == null) throw new IllegalArgumentException();
                var canonical = ruleJson(parsed);
                if (inspectRules(source, canonical, path, issues)) return;
                var patch = new JSONObject();
                for (var keys = source.keys(); keys.hasNext();) {
                    String field = keys.next();
                    if (canonical.has(field)) patch.put(field, canonical.get(field));
                }
                normalized = patch.toString();
            } else normalized = value == JSONObject.NULL ? null : normalize(group, key, value);
        } catch (JSONException | IllegalArgumentException invalid) {
            issues.add(new Issue(path, "值无效或超出当前版本支持范围"));
            return;
        }
        groups.computeIfAbsent(group, unused -> new LinkedHashMap<>()).put(key, normalized);
    }

    private static boolean inspectRules(JSONObject input, JSONObject supported, String path, List<Issue> issues) {
        boolean invalid = false;
        for (var keys = input.keys(); keys.hasNext();) {
            String key = keys.next();
            Object raw = input.opt(key);
            Object expected = supported.opt(key);
            String field = path + " / " + display(key);
            if (expected == null) {
                // Optional defaults can be omitted when the existing rule serializer normalizes them.
                if (!("capsuleIcon".equals(key) && "AUTO".equals(raw)
                        || Set.of("capsuleIcon", "capsuleText", "floating", "mode").contains(key) && "".equals(raw)
                        || "appCapsule".equals(key) && raw instanceof JSONObject empty && empty.length() == 0))
                    issues.add(new Issue(field, "当前版本不支持此规则"));
            } else if (raw instanceof JSONObject object && expected instanceof JSONObject canonical) {
                invalid |= inspectRules(object, canonical, field, issues);
            } else if (!(raw instanceof JSONArray && expected instanceof JSONArray) && !expected.equals(raw)) {
                issues.add(new Issue(field, "规则值无效，已保留原通知规则"));
                invalid = true;
            }
        }
        return invalid;
    }

    static Result restore(EnhanceApplication app, Plan plan) {
        var issues = new ArrayList<>(plan.issues());
        int restored = 0;
        SettingsCoordinator coordinator = app.settings();
        synchronized (coordinator) {
            coordinator.refresh();
            for (var entry : plan.groups().entrySet()) {
                String group = entry.getKey();
                var changes = new LinkedHashMap<>(entry.getValue());
                if (SettingsCoordinator.knownGroup(group)) {
                    var state = coordinator.read(group);
                    if (state == null || !state.writable()) {
                        failed(group, changes.keySet(), issues, "配置服务不可用");
                        continue;
                    }
                    reconcile(group, state.values(), changes, issues,
                            NAV.equals(group) ? plan.navigationMode() : plan.notificationMode());
                    if ("icons".equals(group) && !plan.skippedIcons().isEmpty() && changes.get(IconStyles.KEY) instanceof String raw) {
                        try { changes.put(IconStyles.KEY, IconStyleBackup.restore(raw, state.values(), plan.skippedIcons())); }
                        catch (IllegalArgumentException invalid) {
                            changes.remove(IconStyles.KEY);
                            issues.add(new Issue("状态栏图标", "合并后超出限制，已保留本机样式"));
                        }
                    }
                    int accepted = changes.size();
                    if (changes.isEmpty()) continue;
                    if ("installer".equals(group)) restoreExplicitDefault(changes, InstallerPreferences.TARGET_KEY, "");
                    if (NAV.equals(group)) restoreExplicitDefault(changes, MOVED_HANDLE, false);
                    if (ControlCenterConfig.GROUP.equals(group))
                        restoreExplicitDefault(changes, FreeTileSnapshot.KEY, FreeTileSnapshot.EMPTY);
                    var defaults = new LinkedHashSet<String>();
                    var values = new LinkedHashMap<String, Object>();
                    changes.forEach((key, value) -> { if (value == null) defaults.add(key); else values.put(key, value); });
                    String status = coordinator.restoreGroup(group, state.revision(), values, defaults);
                    if ("ok".equals(status)) restored += accepted;
                    else failed(group, changes.keySet(), issues,
                            "uncertain".equals(status) ? "写入状态无法确认" : "未能保存");
                } else {
                    if (UI.equals(group)) restoreExplicitDefault(changes, SettingsPresentation.NAVIGATION_STYLE, 0);
                    if (trySaveLocal(app, group, changes)) restored += changes.size();
                    else failed(group, changes.keySet(), issues, "未能保存");
                }
            }
        }
        var updateChanges = plan.groups().getOrDefault(UPDATES, Map.of());
        if (restored != 0) app.backupSettingsChanged(updateChanges.containsKey(EnhanceApplication.PREFER_PRERELEASES),
                updateChanges.containsKey(EnhanceApplication.UPDATE_PROMPTS));
        return new Result(restored, List.copyOf(issues));
    }

    static void reconcile(String group, Map<String, Object> current, Map<String, Object> changes, List<Issue> issues) {
        reconcile(group, current, changes, issues, ImportMode.REPLACE);
    }

    static void reconcile(String group, Map<String, Object> current, Map<String, Object> changes,
                          List<Issue> issues, ImportMode mode) {
        if ("cloud".equals(group)) {
            if (changes.get(NotificationCloudRules.KEY) instanceof String rules) {
                try {
                    var merged = ruleJson(NotificationCloudRules.from(current));
                    var patch = new JSONObject(rules);
                    if (mode.merges()) mergeNotificationAppRules(merged, patch, mode == ImportMode.MERGE_FILE);
                    for (var keys = patch.keys(); keys.hasNext();) {
                        String key = keys.next();
                        merged.put(key, patch.get(key));
                    }
                    var valid = parseRules(merged);
                    if (valid == null) throw new IllegalArgumentException();
                    changes.put(NotificationCloudRules.KEY, valid.encode());
                } catch (JSONException | IllegalArgumentException invalid) {
                    changes.remove(NotificationCloudRules.KEY);
                    issues.add(new Issue("cloud / " + NotificationCloudRules.KEY, "合并后通知规则过多或无效"));
                }
            }
            String proportional = CapsuleSize.ENABLED, fixed = CapsuleSize.FIXED_ENABLED;
            if (Boolean.TRUE.equals(changes.get(proportional)) && Boolean.TRUE.equals(changes.get(fixed))) {
                rejectPair(group, changes, issues, proportional, fixed, "胶囊尺寸模式只能启用一个");
            } else if (Boolean.TRUE.equals(changes.get(proportional)) && Boolean.TRUE.equals(current.get(fixed))) {
                changes.put(fixed, false);
            } else if (Boolean.TRUE.equals(changes.get(fixed)) && Boolean.TRUE.equals(current.get(proportional))) {
                changes.put(proportional, false);
            }
        }
        if (NAV.equals(group)) {
            if (mode.merges() && changes.get(NavigationInsetRules.KEY) instanceof String rules) {
                var local = NavigationInsetRules.from(current.get(NavigationInsetRules.KEY));
                var incoming = NavigationInsetRules.parse(rules);
                var merged = NavigationInsetPreset.INSTANCE.merge(local, incoming, mode == ImportMode.MERGE_FILE, true).getRules();
                String encoded = merged.encode();
                if (NavigationInsetRules.parse(encoded) == null) {
                    changes.remove(NavigationInsetRules.KEY);
                    issues.add(new Issue(group + " / " + NavigationInsetRules.KEY, "合并后留白规则超出数量或大小限制"));
                } else if (merged.equals(local)) changes.remove(NavigationInsetRules.KEY);
                else changes.put(NavigationInsetRules.KEY, encoded);
            }
            var limits = NavigationTransitionMotion.DEFAULT;
            String openStart = NavigationTransitionMotion.OPEN_START, openEnd = NavigationTransitionMotion.OPEN_END;
            String closeStart = NavigationTransitionMotion.CLOSE_START, closeEnd = NavigationTransitionMotion.CLOSE_END;
            if (mergedNumber(current, changes, openStart, limits.openStart()) >= mergedNumber(current, changes, openEnd, limits.openEnd()))
                rejectPair(group, changes, issues, openStart, openEnd, "打开转场的起始宽度须小于结束宽度");
            if (mergedNumber(current, changes, closeStart, limits.closeStart()) <= mergedNumber(current, changes, closeEnd, limits.closeEnd()))
                rejectPair(group, changes, issues, closeStart, closeEnd, "退出转场的起始宽度须大于结束宽度");
        }
    }

    private static void mergeNotificationAppRules(JSONObject local, JSONObject patch, boolean preferFile) throws JSONException {
        var fileAllowed = packageSet(patch.optJSONArray("allowed"));
        var fileDenied = packageSet(patch.optJSONArray("denied"));
        if (!fileAllowed.isEmpty() || !fileDenied.isEmpty()) {
            var allowed = packageSet(local.optJSONArray("allowed"));
            var denied = packageSet(local.optJSONArray("denied"));
            var filePackages = new LinkedHashSet<>(fileAllowed);
            filePackages.addAll(fileDenied);
            for (String pkg : filePackages) {
                if (!preferFile && (allowed.contains(pkg) || denied.contains(pkg))) continue;
                if (patch.has("allowed")) setMembership(allowed, pkg, fileAllowed.contains(pkg));
                if (patch.has("denied")) setMembership(denied, pkg, fileDenied.contains(pkg));
            }
            if (patch.has("allowed")) patch.put("allowed", new JSONArray(allowed));
            if (patch.has("denied")) patch.put("denied", new JSONArray(denied));
        } else {
            // Empty membership lists add no entries in merge mode.
            patch.remove("allowed");
            patch.remove("denied");
        }
        for (String field : APP_RULE_FIELDS) {
            if (patch.opt(field) instanceof JSONObject provided && local.opt(field) instanceof JSONObject saved)
                patch.put(field, mergeRuleFields(saved, provided, preferFile));
        }
    }

    private static Set<String> packageSet(JSONArray values) throws JSONException {
        var packages = new LinkedHashSet<String>();
        if (values != null) for (int i = 0; i < values.length(); i++) packages.add(values.getString(i));
        return packages;
    }

    private static void setMembership(Set<String> packages, String pkg, boolean included) {
        if (included) packages.add(pkg);
        else packages.remove(pkg);
    }

    private static JSONObject mergeRuleFields(JSONObject saved, JSONObject provided, boolean preferFile) throws JSONException {
        for (var keys = provided.keys(); keys.hasNext();) {
            String key = keys.next();
            Object next = provided.get(key);
            if (next instanceof JSONObject supplied && saved.opt(key) instanceof JSONObject existing)
                mergeRuleFields(existing, supplied, preferFile);
            else if (preferFile || !saved.has(key)) saved.put(key, next);
        }
        return saved;
    }

    private static int mergedNumber(Map<String, Object> current, Map<String, Object> changes, String key, int fallback) {
        Object value = changes.containsKey(key) ? changes.get(key) : current.get(key);
        return value instanceof Integer number ? number : fallback;
    }

    private static void rejectPair(String group, Map<String, Object> changes, List<Issue> issues,
                                   String first, String second, String reason) {
        for (String key : List.of(first, second)) if (changes.containsKey(key)) {
            changes.remove(key);
            issues.add(new Issue(group + " / " + key, reason));
        }
    }

    private static void restoreExplicitDefault(Map<String, Object> changes, String key, Object defaultValue) {
        if (changes.containsKey(key) && changes.get(key) == null) changes.put(key, defaultValue);
    }

    private static boolean saveLocal(EnhanceApplication app, String group, Map<String, Object> changes) {
        if (MANAGEMENT.equals(group)) return app.setLauncherVisible(!Boolean.FALSE.equals(changes.get(LAUNCHER)));
        var prefs = preferences(app, group);
        var session = new PreferenceSession(new PreferenceSession.Store() {
            @Override public Map<String, ?> read() { return prefs.getAll(); }
            @Override public boolean replace(Map<String, Object> values) {
                // Only touch allowlisted user settings; private bookkeeping can change independently.
                var editor = prefs.edit();
                for (String key : changes.keySet()) {
                    Object value = values.get(key);
                    if (value instanceof Boolean flag) editor.putBoolean(key, flag);
                    else if (value instanceof Integer number) editor.putInt(key, number);
                    else if (value instanceof String text) editor.putString(key, text);
                    else editor.remove(key);
                }
                return editor.commit();
            }
        });
        var values = new LinkedHashMap<String, Object>();
        var defaults = new LinkedHashSet<String>();
        changes.forEach((key, value) -> { if (value == null) defaults.add(key); else values.put(key, value); });
        return session.patchAtRevision(session.revision(), values, defaults) == PreferenceSession.Change.SAVED;
    }
    private static boolean trySaveLocal(EnhanceApplication app, String group, Map<String, Object> changes) {
        try { return saveLocal(app, group, changes); }
        catch (RuntimeException unavailable) { return false; }
    }

    private static SharedPreferences preferences(EnhanceApplication app, String group) {
        return UPDATES.equals(group) ? app.updatePreferences() : app.getSharedPreferences(group, Context.MODE_PRIVATE);
    }

    private static void failed(String group, Set<String> keys, List<Issue> issues, String message) {
        for (String key : keys) issues.add(new Issue(display(group) + " / " + display(key), message));
    }

    private static boolean contains(JSONObject groups, String group, String key) {
        return groups.optJSONObject(group) != null && groups.optJSONObject(group).has(key);
    }

    private static boolean knownKey(String group, String key) {
        return KEYS.getOrDefault(group, Set.of()).contains(key)
                || StatusIconConfig.GROUP.equals(group) && StatusIconConfig.displayKey(key);
    }

    private static boolean validValue(String group, String key, Object value) {
        if (UI.equals(group)) return switch (key) {
            case SettingsPresentation.STYLE -> SettingsPresentation.MIUIX.equals(value) || SettingsPresentation.MATERIAL.equals(value);
            case SettingsPresentation.SYSTEM_ACCENT -> value instanceof Boolean;
            case SettingsPresentation.ACCENT -> value instanceof Integer index && index == SettingsPresentation.accentIndex(index);
            case SettingsPresentation.NAVIGATION_STYLE -> inRange(value, SettingsPresentation.NAVIGATION_STYLES.size());
            case SettingsPresentation.NAVIGATION_LABELS -> inRange(value, SettingsPresentation.NAVIGATION_LABEL_OPTIONS.size());
            case APPEARANCE -> inRange(value, 3);
            default -> false;
        };
        if (UPDATES.equals(group) || MANAGEMENT.equals(group)) return value instanceof Boolean;
        return SettingsCoordinator.validValue(group, key, value);
    }

    private static boolean inRange(Object value, int size) {
        return value instanceof Integer index && index >= 0 && index < size;
    }

    private static Object normalize(String group, String key, Object value) {
        if (SettingsCoordinator.isColor(group,key)) return NavigationAppearance.normalizeColor((String) value);
        if ("cloud".equals(group) && MediaWaveBands.countForKey(key) > 0) return MediaWaveBands.parse((String) value).encode();
        return value;
    }

    private static JSONObject ruleJson(NotificationCloudRules rules) throws JSONException {
        var json = new JSONObject(rules.encode()).put("capsuleIcon", rules.capsuleIcon().name())
                .put("systemNotifications", rules.systemNotifications());
        if (!json.has("appCapsule")) json.put("appCapsule", new JSONObject());
        return json;
    }

    private static NotificationCloudRules parseRules(JSONObject fields) throws JSONException {
        if (fields.toString().length() <= 16384) return NotificationCloudRules.parse(fields.toString());
        // The file spells out optional defaults so a selected scope can clear a saved override.
        var compact = new JSONObject(fields.toString());
        if (Boolean.FALSE.equals(compact.opt("systemNotifications"))) compact.remove("systemNotifications");
        if ("AUTO".equals(compact.opt("capsuleIcon"))) compact.remove("capsuleIcon");
        if (compact.opt("appCapsule") instanceof JSONObject apps && apps.length() == 0) compact.remove("appCapsule");
        return NotificationCloudRules.parse(compact.toString());
    }

    private static Map<String, Set<String>> settingKeys() {
        var groups = new LinkedHashMap<String, Set<String>>();
        groups.put("integration", Set.of("show_entry"));
        for (SettingsCatalog.Group group : SettingsCatalog.GROUPS) {
            var keys = new LinkedHashSet<String>();
            keys.add("enabled");
            for (var item : group.items()) {
                if (!item.valueOnly()) keys.add(item.key());
                if (item.adjustable()) keys.add(item.valueKey());
            }
            switch (group.key()) {
                case ControlCenterConfig.GROUP -> keys.add(FreeTileSnapshot.KEY);
                case StatusIconConfig.GROUP -> {
                    keys.addAll(dev.howard.colorosenhance.icons.MobileDisplay.KEYS);
                    keys.addAll(List.of("bluetooth_mode", "force_hd_home", "keyguard_follow",
                        dev.howard.colorosenhance.icons.LockCarrierPolicy.MODE, dev.howard.colorosenhance.icons.LockCarrierPolicy.PRIORITY,
                        "order_enabled", IconOrder.KEY, dev.howard.colorosenhance.icons.IconStyles.KEY,
                        StatusIconConfig.NOTIFICATION_OVERFLOW_COUNT, StatusIconConfig.KEYGUARD_ORDER,
                        StatusIconConfig.SHADE_ANIMATION, StatusIconConfig.WAKE_CONTRAST));
                }
                case "cloud" -> {
                    keys.add(NotificationCloudRules.KEY);
                    for (int count = MediaWaveBands.MIN_COLUMNS; count <= MediaWaveBands.MAX_COLUMNS; count++)
                        keys.add(MediaWaveBands.keyFor(count));
                }
                case NAV -> {
                    // Screen sharing consent must be given on this device.
                    keys.remove(dev.howard.colorosenhance.navigation.NavigationLongPress.GOOGLE_SCREEN);
                    NavigationAppearance.COLORS.forEach(option -> keys.add(option.key()));
                    keys.add(dev.howard.colorosenhance.navigation.NavigationInsetRules.KEY);
                }
                case "installer" -> {
                    keys.add(InstallerPreferences.TARGET_KEY);
                    keys.remove(InstallerPreferences.SKIP_ADB_CONFIRMATION);
                }
                case "dock" -> dev.howard.colorosenhance.dock.DockConfig.COLORS.forEach(option -> keys.add(option.key()));
            }
            groups.put(group.key(), Collections.unmodifiableSet(keys));
        }
        groups.put(UI, Set.of(APPEARANCE, SettingsPresentation.STYLE, SettingsPresentation.SYSTEM_ACCENT,
                SettingsPresentation.ACCENT, SettingsPresentation.NAVIGATION_STYLE, SettingsPresentation.NAVIGATION_LABELS));
        groups.put(UPDATES, Set.of(EnhanceApplication.UPDATE_PROMPTS, EnhanceApplication.PREFER_PRERELEASES));
        groups.put(MANAGEMENT, Set.of(LAUNCHER));
        return Collections.unmodifiableMap(groups);
    }

    private static String display(String key) {
        return key.replaceAll("[\\p{Cc}\\p{Cf}]", "").codePoints().limit(100).collect(
                StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static BackupException invalid(String message) { return new BackupException(message); }
    private SettingsBackup() {}
}
