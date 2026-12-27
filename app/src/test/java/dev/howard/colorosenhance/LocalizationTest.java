package dev.howard.colorosenhance;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.LocaleManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.LocaleList;
import dev.lsposed.fluidcloud.MediaWaveBands;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import dev.lsposed.fluidcloud.CardSpacing;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.w3c.dom.Element;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class LocalizationTest {
    private static final Path RESOURCES = Path.of("src/main/res");
    private static final Pattern ARGUMENT = Pattern.compile("%\\d+\\$[ds]");
    private static final Map<String, Integer> RESOURCE_FILES = Map.of(
            "strings.xml", 2,
            "sim_strings.xml", 16,
            "navigation_inset.xml", 2,
            "localization_pilot.xml", 27,
            "language.xml", 5,
            "fluid_cloud_positions.xml", 12);

    @Test public void englishAndChineseDeclareTheSameStringIds() throws Exception {
        for (var file : RESOURCE_FILES.entrySet()) {
            var english = strings("values", file.getKey());
            var chinese = strings("values-zh", file.getKey());
            assertEquals(file.getKey(), file.getValue().intValue(), english.size());
            assertEquals(file.getKey(), english.keySet(), chinese.keySet());
        }
    }

    @Test public void translationsPreserveFormatArgumentsAndMultilineEscaping() throws Exception {
        for (String file : RESOURCE_FILES.keySet()) {
            var english = strings("values", file);
            var chinese = strings("values-zh", file);
            for (String name : english.keySet()) {
                assertEquals(name, arguments(english.get(name)), arguments(chinese.get(name)));
            }
        }
        for (String tag : List.of("en", "zh-Hans", "el-GR")) {
            Context context = localized(tag);
            assertTrue(context.getString(R.string.sim_slot_title, 2).contains("2"));
            assertTrue(context.getString(R.string.sim_slot_toggle_description, 2).contains("2"));
            assertTrue(context.getString(R.string.sim_error_clear_all_phone_after_local, "example")
                    .endsWith("example"));
            assertTrue(context.getString(R.string.search_result_count, 4).endsWith("4"));
            assertEquals(4, context.getString(R.string.sim_warnings_body).lines().count());
        }
    }

    @Test public void englishUsesTheDefaultResources() {
        Context context = localized("en-US");
        assertEquals("ColorOS++", context.getString(R.string.app_name));
        assertEquals("SIM slot 2", context.getString(R.string.sim_slot_title, 2));
        assertEquals("Search results · 4", context.getString(R.string.search_result_count, 4));
        assertEquals("Dark", context.getString(R.string.appearance_dark));
    }

    @Test public void simplifiedChineseRetainsOriginalText() {
        for (String tag : List.of("zh-Hans", "zh-CN")) {
            Context context = localized(tag);
            assertEquals("ColorOS++", context.getString(R.string.app_name));
            assertEquals("卡槽 2", context.getString(R.string.sim_slot_title, 2));
            assertEquals("搜索结果 · 4", context.getString(R.string.search_result_count, 4));
            assertEquals("深色", context.getString(R.string.appearance_dark));
        }
    }

    @Test public void greekFallsBackToEnglish() {
        Context context = localized("el-GR");
        assertEquals("ColorOS++", context.getString(R.string.app_name));
        assertEquals("SIM slot 2", context.getString(R.string.sim_slot_title, 2));
        assertEquals("Frequency bands per bar", context.getString(R.string.wave_bands_title));
    }

    @Test public void languageChoicesRoundTripThroughAndroidLocaleManager() {
        Context context = RuntimeEnvironment.getApplication();
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        LocaleList previous = manager.getApplicationLocales();
        try {
            AppLanguage.ENGLISH.apply(context);
            assertEquals("en", manager.getApplicationLocales().toLanguageTags());
            assertEquals(AppLanguage.ENGLISH, AppLanguage.current(context));
            AppLanguage.SIMPLIFIED_CHINESE.apply(context);
            assertEquals("zh-Hans", manager.getApplicationLocales().toLanguageTags());
            assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.current(context));
            AppLanguage.SYSTEM_DEFAULT.apply(context);
            assertTrue(manager.getApplicationLocales().isEmpty());
            assertEquals(AppLanguage.SYSTEM_DEFAULT, AppLanguage.current(context));
        } finally {
            manager.setApplicationLocales(previous);
        }
    }

    @Test @Config(qualifiers = "zh-rCN")
    public void nativeHostUsesModuleResourcesWithItsOwnLocale() {
        Context module = localized("en");
        Context host = new ContextWrapper(localized("zh-CN")) {
            @Override public String getPackageName() { return "com.android.settings"; }
            @Override public Context createPackageContext(String packageName, int flags)
                    throws PackageManager.NameNotFoundException {
                if (!BuildConfig.APPLICATION_ID.equals(packageName)) {
                    throw new PackageManager.NameNotFoundException(packageName);
                }
                return module;
            }
        };
        assertEquals("逐柱频段设置", LocalizedText.fromModule(host, R.string.wave_bands_title, "fallback"));
        assertEquals("Frequency bands per bar", module.getString(R.string.wave_bands_title));
        assertEquals("zh", host.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    @Test public void manualLanguageOverridesThePhoneAndReopeningDoesNotResetIt() {
        Context base = RuntimeEnvironment.getApplication();
        LocaleManager manager = base.getSystemService(LocaleManager.class);
        LocaleList previous = manager.getApplicationLocales();
        try {
            AppLanguage.SIMPLIFIED_CHINESE.apply(base);
            assertEquals("通知收纳", AppLanguage.forModule(base).getString(R.string.page_folders));
            assertEquals("通知收纳", AppLanguage.forModule(localized("en-US")).getString(R.string.page_folders));
            AppLanguage.ENGLISH.apply(base);
            assertEquals("Notification folders", AppLanguage.forModule(localized("zh-CN")).getString(R.string.page_folders));
            assertEquals("en", manager.getApplicationLocales().toLanguageTags());
            AppLanguage.SYSTEM_DEFAULT.apply(base);
            AppLanguage.forModule(base);
            assertTrue(manager.getApplicationLocales().isEmpty());
        } finally {
            manager.setApplicationLocales(previous);
        }
    }

    @Test public void upgradeUsesOnlyPrimaryLanguageAndRespectsExplicitChoices() {
        for (String tags : List.of("zh-Hans-CN", "zh-Hant-TW,en", "zh-HK", "zh")) {
            var phone = LocaleList.forLanguageTags(tags);
            assertEquals("zh-Hans", AppLanguage.SYSTEM_DEFAULT.override(phone).toLanguageTags());
            assertEquals("en", AppLanguage.ENGLISH.override(phone).toLanguageTags());
        }
        for (String tags : List.of("", "en", "el-GR,zh-CN", "fr-FR,zh-Hant-TW", "ja-JP")) {
            var phone = LocaleList.forLanguageTags(tags);
            assertEquals("en", AppLanguage.SYSTEM_DEFAULT.override(phone).toLanguageTags());
            assertEquals("zh-Hans", AppLanguage.SIMPLIFIED_CHINESE.override(phone).toLanguageTags());
        }
    }

    @Test public void androidLocaleVariantsAreNormalizedBeforeCrossingAProcessBoundary() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromAndroid(LocaleList.forLanguageTags("en-GB")));
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromAndroid(LocaleList.forLanguageTags("zh-CN")));
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromAndroid(LocaleList.forLanguageTags("zh-Hant-TW")));
        assertEquals(AppLanguage.SYSTEM_DEFAULT, AppLanguage.fromAndroid(LocaleList.forLanguageTags("el-GR")));
        assertNull(AppLanguage.validated(null));
        assertNull(AppLanguage.validated("en-US"));
        assertNull(AppLanguage.validated("en,zh-Hans"));
        assertNull(AppLanguage.validated(1));
    }

    @Test public void systemUiUsesOnlyValidatedRemoteLocaleAndKeepsHostResources() {
        Context module = localized("en-US");
        Context host = new ContextWrapper(localized("en-US")) {
            @Override public String getPackageName() { return "com.android.systemui"; }
            @Override public Context createPackageContext(String packageName, int flags) {
                assertEquals(BuildConfig.APPLICATION_ID, packageName);
                return module;
            }
        };
        var remote = module.getSharedPreferences("test_module_locale", Context.MODE_PRIVATE);
        remote.edit().putString("unrelated", "preserved").commit();
        try {
            LocalizedText.useRemoteLanguage(() -> remote);
            assertEquals("Frequency bands per bar", LocalizedText.fromModule(host, R.string.wave_bands_title, "fallback"));
            assertTrue(AppLanguage.publish(AppLanguage.SIMPLIFIED_CHINESE, remote));
            assertEquals("逐柱频段设置", LocalizedText.fromModule(host, R.string.wave_bands_title, "fallback"));
            assertEquals("en-US", host.getResources().getConfiguration().getLocales().toLanguageTags());
            assertEquals("preserved", remote.getString("unrelated", ""));
            remote.edit().putInt(AppLanguage.KEY, 1).commit();
            assertEquals("Frequency bands per bar", LocalizedText.fromModule(host, R.string.wave_bands_title, "fallback"));
            assertTrue(AppLanguage.publish(AppLanguage.SYSTEM_DEFAULT, remote));
            assertEquals("", remote.getString(AppLanguage.KEY, null));
            LocalizedText.useRemoteLanguage(() -> { throw new IllegalStateException("Disconnected"); });
            assertEquals("Frequency bands per bar", LocalizedText.fromModule(host, R.string.wave_bands_title, "fallback"));
        } finally {
            LocalizedText.useRemoteLanguage(null);
        }
    }

    @Test public void translatedSearchTitleKeepsItsAliasRouteTabAndSavedKey() {
        Context english = localized("en");
        Context chinese = localized("zh-CN");
        var matches = SettingsSearch.search(english, "六频段设置");
        assertEquals(matches, SettingsSearch.search(chinese, "六频段设置"));
        var result = matches.stream()
                .filter(row -> SettingsCatalog.WAVE_BANDS_TITLE.equals(row.title()))
                .findFirst().orElseThrow();
        assertEquals("逐柱频段设置", result.title());
        assertEquals("逐柱频段设置", result.displayTitle(chinese));
        assertEquals(result.summary(), result.displaySummary(chinese));
        assertEquals("Frequency bands per bar", result.displayTitle(english));
        assertTrue(result.displaySummary(english).startsWith("Audio visualizer"));
        assertEquals("cloud_media", result.route());
        assertEquals(1, result.tab());
        assertEquals("cloud", SettingsLayout.page(result.route()).group());
        assertEquals("wave_band_edges", MediaWaveBands.keyFor(MediaWaveBands.MIN_COLUMNS));
        assertEquals("20,81,170,527,1500,4500,10000", MediaWaveBands.DEFAULTS.encode());
    }

    @Test public void localizedPageTitlesAndSearchKeepTheOriginalRouteAndGroup() {
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        Context greek = localized("el-GR");
        assertTrue(SettingsLayout.routes().containsAll(List.of("dock", "desktop_glass", SettingsLayout.DOCK_ADVANCED)));
        for (String route : SettingsLayout.routes()) {
            if (route.equals("home")) continue;
            var page = SettingsLayout.page(route);
            assertEquals(route, page.route());
            assertEquals(page.title(), page.displayTitle(chinese));
            assertEquals(page.summary(), page.displaySummary(chinese));
            assertEquals(page.displayTitle(english), page.displayTitle(greek));
            assertEquals(page.displaySummary(english), page.displaySummary(greek));
        }
        var matches = SettingsSearch.search(english, "control center");
        var result = matches.stream().filter(row -> row.route().equals("control_center")).findFirst().orElseThrow();
        assertEquals("Control Center", result.displayTitle(english));
        assertEquals("控制中心", result.displayTitle(chinese));
        assertEquals("control_center", SettingsLayout.group(result.route()));
        assertEquals(0, result.tab());
        assertTrue(SettingsSearch.search(chinese, "控制中心").contains(result));
    }

    @Test public void optionLabelsKeepTheirIndicesAndCountsUseLocaleRules() {
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        assertEquals(SettingsPresentation.ACCENTS, List.of(chinese.getResources().getStringArray(R.array.settings_preference_accents)));
        assertEquals(SettingsPresentation.NAVIGATION_STYLES, List.of(chinese.getResources().getStringArray(R.array.settings_preference_navigation_styles)));
        assertEquals(SettingsPresentation.NAVIGATION_LABEL_OPTIONS, List.of(chinese.getResources().getStringArray(R.array.settings_preference_navigation_labels)));
        String[] englishAccents = english.getResources().getStringArray(R.array.settings_preference_accents);
        assertEquals(SettingsPresentation.ACCENTS.size(), englishAccents.length);
        assertEquals("No accent color", englishAccents[SettingsPresentation.NEUTRAL_ACCENT]);
        assertEquals("Allowlist · 1 app", english.getResources().getQuantityString(R.plurals.settings_allowlisted_apps, 1, 1));
        assertEquals("Allowlist · 2 apps", english.getResources().getQuantityString(R.plurals.settings_allowlisted_apps, 2, 2));
        assertEquals("白名单 · 2 个应用", chinese.getResources().getQuantityString(R.plurals.settings_allowlisted_apps, 2, 2));
    }

    @Test public void simDialogKeepsTheSlotNumberAndLocalizesThePinAction() {
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        Context greek = localized("el-GR");
        int action = com.howard.simpinautounlock.ui.SlotPresentation.pinActionTitleResource(true);
        assertEquals("SIM slot 2 · Change PIN", english.getString(R.string.sim_pin_dialog_title, 2, english.getString(action)));
        assertEquals("卡槽 2 · 修改 PIN", chinese.getString(R.string.sim_pin_dialog_title, 2, chinese.getString(action)));
        assertEquals("SIM slot 2 · Change PIN", greek.getString(R.string.sim_pin_dialog_title, 2, greek.getString(action)));
    }

    @Test public void catalogLocalizesTheLabelWithoutChangingTheSetting() {
        var group = SettingsCatalog.find("control_center");
        var item = group.items().stream().filter(candidate -> candidate.key().equals("vertical_portrait")).findFirst().orElseThrow();
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        assertEquals("Expand portrait tiles vertically", SettingsCatalog.displayTitle(english, group.key(), item));
        assertEquals(item.title(), SettingsCatalog.displayTitle(chinese, group.key(), item));
        assertEquals(item.description(), SettingsCatalog.displayDescription(chinese, group.key(), item, item.description()));
        assertEquals("Scrolling & paging", SettingsCatalog.displaySection(english, item.section()));
        assertEquals("vertical_portrait", item.key());
        assertFalse(item.defaultFlag());
    }

    @Test public void simStagingStatusUsesDefaultResourcesWithoutExposingSlotIdentifiers() {
        var availability = com.howard.simpinautounlock.ui.SaveRoutingPolicy.Availability.UNAVAILABLE;
        var state = com.howard.simpinautounlock.pending.PendingPinState.STAGED;
        var pending = new com.howard.simpinautounlock.pending.PendingPinStatus(1, state);
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        Context greek = localized("el-GR");
        String text = com.howard.simpinautounlock.ui.UiTextFormatter.mergedStatus(english, availability, null, pending);
        assertTrue(text.startsWith("The PIN is encrypted and saved."));
        assertFalse(text.contains("••••"));
        assertEquals(text, com.howard.simpinautounlock.ui.UiTextFormatter.mergedStatus(greek, availability, null, pending));
        assertTrue(com.howard.simpinautounlock.ui.UiTextFormatter.mergedStatus(chinese, availability, null, pending)
                .startsWith("PIN 已加密保存"));
    }

    @Test public void visualizerAndNotificationOptionsLocalizeWithoutChangingStoredValues() {
        Context english = localized("en-US");
        Context chinese = localized("zh-CN");
        Context greek = localized("el-GR");
        assertEquals("Bar boundary 2–3 (Hz)", SettingsCatalog.waveBandEdgeTitle(english, 2, 6));
        assertEquals("第 2／3 柱分界（Hz）", SettingsCatalog.waveBandEdgeTitle(chinese, 2, 6));
        assertEquals(SettingsCatalog.waveBandEdgeTitle(english, 2, 6), SettingsCatalog.waveBandEdgeTitle(greek, 2, 6));
        var option = dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL.stream()
                .filter(row -> row.key().equals("ordinary")).findFirst().orElseThrow();
        assertEquals("Standard notifications", SettingsCatalog.displayLabel(english, option.title()));
        assertEquals(List.of("Do not convert", "Capsule only", "Capsule and automatic expansion"),
                SettingsCatalog.displayLabels(english, option.labels()));
        assertEquals(option.labels(), SettingsCatalog.displayLabels(chinese, option.labels()));
        assertEquals("Mail · 1 notification", english.getResources().getQuantityString(R.plurals.cloud_group_title, 1, "Mail", 1));
        assertEquals("Mail · 2 notifications", greek.getResources().getQuantityString(R.plurals.cloud_group_title, 2, "Mail", 2));
        assertEquals("Mail · 2 条", chinese.getResources().getQuantityString(R.plurals.cloud_group_title, 2, "Mail", 2));
        assertEquals("ordinary", option.key());
    }

    @Test public void iconSearchMatchesTranslatedLabelsAndOriginalKeywords() {
        Context english = localized("en-US");
        assertTrue(dev.howard.colorosenhance.icons.IconStyleCatalog.matches(english, "wifi", "no internet"));
        assertTrue(dev.howard.colorosenhance.icons.IconStyleCatalog.matches(english, "wifi", "感叹号"));
        assertEquals("Wi-Fi", dev.howard.colorosenhance.icons.StatusIconCatalog.label(english, "wifi"));
        assertEquals("System icon (opaque_slot)", dev.howard.colorosenhance.icons.StatusIconCatalog.label(english, "opaque_slot"));
    }

    @Test public void capsulePositionAndAvoidanceLabelsCoverBothOrientationsAndHiddenOptions() {
        Context en = localized("en-US");
        Context zh = localized("zh-Hans");
        var expected = Map.ofEntries(
                Map.entry("capsule_offset_x_dp", "Portrait horizontal position"),
                Map.entry("capsule_offset_y_dp", "Portrait vertical position"),
                Map.entry("capsule_landscape_offset_x_dp", "Landscape horizontal position"),
                Map.entry("capsule_landscape_offset_y_dp", "Landscape vertical position"),
                Map.entry(CapsuleAvoidance.PREFIX + "sync", "Synchronize left and right spacing in portrait"),
                Map.entry(CapsuleAvoidance.PREFIX + "left", "Portrait left spacing"),
                Map.entry(CapsuleAvoidance.PREFIX + "right", "Portrait right spacing"),
                Map.entry(CapsuleAvoidance.PREFIX + "vertical", "Portrait vertical spacing"),
                Map.entry(CapsuleAvoidance.LAND + "sync", "Synchronize left and right spacing in landscape"),
                Map.entry(CapsuleAvoidance.LAND + "left", "Landscape left spacing"),
                Map.entry(CapsuleAvoidance.LAND + "right", "Landscape right spacing"),
                Map.entry(CapsuleAvoidance.LAND + "vertical", "Landscape vertical spacing"));
        var independent = Map.of(CapsuleAvoidance.MODE, CapsuleAvoidance.SMART,
                CapsuleAvoidance.FOLLOW, false, CapsuleAvoidance.PREFIX + "sync", false,
                CapsuleAvoidance.LAND + "sync", false);
        for (var entry : expected.entrySet()) {
            var item = cloudItem(en, "cloud_capsule", entry.getKey());
            assertEquals(entry.getValue(), SettingsCatalog.displayTitle(en, "cloud", item));
            assertEquals(item.title(), SettingsCatalog.displayTitle(zh, "cloud", item));
            String description = SettingsCatalog.displayDescription(en, "cloud", item, item.description());
            assertFalse(item.key(), Pattern.compile("\\p{IsHan}").matcher(description).find());
            assertEquals(item.description(), SettingsCatalog.displayDescription(zh, "cloud", item, item.description()));
            assertTrue(item.key(), item.visible(independent));
            assertTrue(SettingsSearch.search(en, entry.getValue()).stream().anyMatch(result ->
                    result.route().equals("cloud_capsule") && entry.getValue().equals(result.displayTitle(en))));
        }
        assertFalse(cloudItem(en, "cloud_capsule", CapsuleAvoidance.LAND + "left")
                .visible(Map.of(CapsuleAvoidance.MODE, CapsuleAvoidance.SMART)));
        assertFalse(cloudItem(en, "cloud_capsule", CapsuleAvoidance.PREFIX + "right")
                .visible(Map.of(CapsuleAvoidance.MODE, CapsuleAvoidance.SMART)));
    }

    @Test public void expandedCardInformationAndSearchLocalizeTheFullDescription() {
        Context en = localized("en-US");
        Context zh = localized("zh-Hans");
        var descriptionStarts = Map.of(
                CardSpacing.SIDE, "Adjust the distance between either side of the card and the screen edge.",
                CardSpacing.GAP, "Adjust the gap between each card and the one above it, starting with the second card.",
                CardSpacing.HORIZONTAL, "Adjust the space at either side of the card content. The template determines how far it can be reduced.",
                CardSpacing.VERTICAL, "Adjust the space above and below the card content. The first card still avoids the camera cutout.");
        for (var entry : descriptionStarts.entrySet()) {
            var item = cloudItem(en, "cloud_cards", entry.getKey());
            String display = CardSpacing.HORIZONTAL.equals(item.key())
                    ? SettingsPresentation.help(item.key(), item.description())
                    : SettingsPresentation.summary(item.key(), item.description());
            assertNotNull(item.key(), display);
            String expected = entry.getValue()
                    + " Positive values increase it, negative values reduce it, and 0 dp restores the system default.";
            assertEquals(expected, SettingsCatalog.displayDescription(en, "cloud", item, display));
            assertEquals(item.description(), SettingsCatalog.displayDescription(zh, "cloud", item, display));
            assertTrue(SettingsSearch.search(en, entry.getValue()).stream().anyMatch(result ->
                    result.route().equals("cloud_cards") && result.displaySummary(en).endsWith(expected)));
        }
    }

    @Test public void notificationConversionUsesThePageTitleInTheCatalogAndSearch() {
        Context en = localized("en-US");
        Context zh = localized("zh-Hans");
        var item = cloudItem(en, "cloud_notifications", NotificationCloudRules.ENABLED);
        String title = "Convert notifications to Fluid Cloud";
        assertEquals(title, SettingsLayout.page("cloud_notifications").displayTitle(en));
        assertEquals(title, SettingsCatalog.displayTitle(en, "cloud", item));
        assertEquals("通知转流体云", SettingsCatalog.displayTitle(zh, "cloud", item));
        assertTrue(SettingsSearch.search(en, title).stream().anyMatch(result ->
                result.route().equals("cloud_notifications") && title.equals(result.displayTitle(en))));
    }

    private static SettingsCatalog.Item cloudItem(Context context, String route, String key) {
        return SettingsLayout.items(context, route).stream().filter(item -> item.key().equals(key)).findFirst().orElseThrow();
    }

    @Test public void upstreamDockAndResetKeepTheirOriginalRoutesAndChineseLabels() {
        Context en = localized("en-US");
        Context zh = localized("zh-Hans");
        var dock = SettingsLayout.page(SettingsLayout.DOCK_ADVANCED);
        assertEquals("Advanced settings", dock.displayTitle(en));
        assertEquals(dock.title(), dock.displayTitle(zh));
        assertEquals("dock", dock.group());
        assertTrue(SettingsSearch.search(en, "home screen dock").stream().anyMatch(row -> row.route().equals("dock")));
        assertEquals("Restore all default settings", SettingsCatalog.displayLabel(en, "恢复全部默认设置"));
        assertEquals("ColorOS++", en.getString(R.string.app_name));
    }

    @Test public void everyResourceFileKeepsBothLanguagesAndAllFormatArguments() throws Exception {
        var files = new java.util.TreeSet<String>();
        for (String dir : List.of("values", "values-zh")) {
            try (var paths = java.nio.file.Files.list(RESOURCES.resolve(dir))) {
                paths.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".xml")).forEach(files::add);
            }
        }
        for (String name : files) {
            var en = messages("values", name);
            var zh = messages("values-zh", name);
            assertEquals(name, en.keySet(), zh.keySet());
            en.forEach((id, args) -> assertEquals(name + " " + id, args, zh.get(id)));
        }
    }

    private static Map<String, List<String>> messages(String dir, String file) throws Exception {
        var result = new LinkedHashMap<String, List<String>>();
        Path path = RESOURCES.resolve(dir).resolve(file);
        if (!java.nio.file.Files.exists(path)) return result;
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
        var nodes = doc.getDocumentElement().getChildNodes();
        for (int n = 0; n < nodes.getLength(); n++) {
            if (!(nodes.item(n) instanceof Element e) || "false".equals(e.getAttribute("translatable"))) continue;
            String key = e.getTagName() + "/" + e.getAttribute("name");
            if ("values".equals(dir) && !"string/language_simplified_chinese".equals(key)
                    && List.of("string", "plurals", "string-array").contains(e.getTagName())) {
                assertFalse(file + " " + key, e.getTextContent().codePoints().anyMatch(
                        cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN));
            }
            if ("string".equals(e.getTagName())) {
                assertNull(key, result.put(key, arguments(e.getTextContent())));
            } else if ("plurals".equals(e.getTagName())) {
                var items = e.getElementsByTagName("item");
                for (int i = 0; i < items.getLength(); i++) {
                    var item = (Element) items.item(i);
                    if ("other".equals(item.getAttribute("quantity")))
                        assertNull(key, result.put(key, arguments(item.getTextContent())));
                }
                assertTrue(key, result.containsKey(key));
            } else if ("string-array".equals(e.getTagName())) {
                var items = e.getElementsByTagName("item");
                for (int i = 0; i < items.getLength(); i++)
                    assertNull(key, result.put(key + "/" + i, arguments(items.item(i).getTextContent())));
            }
        }
        return result;
    }

    @Test public void catalogAndPagesHaveEnglishLabels() {
        var english = localized("en");
        var untranslated = new java.util.TreeSet<String>();
        java.util.function.Consumer<String> check = value -> {
            if (value != null && value.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN))
                untranslated.add(value);
        };
        for (String route : SettingsLayout.routes()) {
            var page = SettingsLayout.page(route);
            if (page == null) continue;
            check.accept(page.displayTitle(english));
            check.accept(page.displaySummary(english));
        }
        for (var group : SettingsCatalog.GROUPS) {
            for (var item : group.items()) {
                check.accept(SettingsCatalog.displayTitle(english, group.key(), item));
                check.accept(SettingsCatalog.displaySection(english, item.section()));
                check.accept(SettingsCatalog.displayDescription(english, group.key(), item, item.description()));
                SettingsCatalog.displayLabels(english, item.options()).forEach(check);
            }
        }
        assertTrue(String.join("\n", untranslated), untranslated.isEmpty());
    }

    @Test public void localPagesSearchAndNamesFollowLanguageWithoutChangingRules() {
        var en = localized("en");
        var zh = localized("zh-CN");
        assertEquals("Notification folders", SettingsLayout.page(SettingsLayout.FOLDERS).displayTitle(en));
        assertEquals("通知收纳", SettingsLayout.page(SettingsLayout.FOLDERS).displayTitle(zh));
        assertEquals("Tile icons", SettingsLayout.page(SettingsLayout.TILE_ICONS).displayTitle(en));
        assertTrue(SettingsSearch.search(en, "Tile icons").stream().anyMatch(row -> SettingsLayout.TILE_ICONS.equals(row.route())));
        assertTrue(SettingsSearch.search(en, "Notification folders").stream().anyMatch(row -> SettingsLayout.FOLDERS.equals(row.route())));
        var folder = dev.howard.colorosenhance.notifications.NotificationFolders.BUILTIN;
        assertEquals("Converted to Fluid Cloud", folder.displayName(en));
        assertEquals("已转为流体云", folder.displayName(zh));
        var named = new dev.howard.colorosenhance.notifications.NotificationFolders.Folder(
                folder.id(), "动态 100%", folder.glyph(), true, folder.summary(), folder.rule());
        var config = new dev.howard.colorosenhance.notifications.NotificationFolders(true, java.util.List.of(named), folder.rule());
        for (var context : java.util.List.of(en, zh)) {
            assertEquals("动态 100%", named.displayName(context));
            assertEquals(context.getString(R.string.folder_converted, named.name()), config.hint(context));
        }
        var custom = new dev.howard.colorosenhance.notifications.NotificationFolders.Folder(
                "user", folder.name(), "", true, folder.summary(), folder.rule());
        assertEquals(folder.name(), custom.displayName(en));
        for (var glyph : dev.howard.colorosenhance.controlcenter.TileGlyph.values()) {
            assertEquals(glyph.title, glyph.displayTitle(zh));
            assertFalse(glyph.displayTitle(en).matches(".*[一-龥].*"));
        }
    }

    @Test public void allEnglishSearchResultsAndSettingExplanationsAreTranslated() {
        Context en = localized("en");
        var missing = new java.util.TreeSet<String>();
        java.util.function.Consumer<String> check = value -> {
            if (value != null && value.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN))
                missing.add(value);
        };
        Context zh = localized("zh-CN");
        for (var action : dev.howard.colorosenhance.controlcenter.FreeTileProfiles.Action.values()) {
            check.accept(SettingsCatalog.displayLabel(en, action.title));
            check.accept(SettingsCatalog.displayLabel(en, action.message));
            assertEquals(action.title, SettingsCatalog.displayLabel(zh, action.title));
            assertEquals(action.message, SettingsCatalog.displayLabel(zh, action.message));
        }
        var results = SettingsSearch.matches(en, "");
        assertTrue(results.size() > 200);
        for (var result : results) {
            check.accept(result.displayTitle(en));
            check.accept(result.displaySummary(en));
        }
        for (var group : SettingsCatalog.GROUPS) {
            check.accept(SettingsCatalog.displayMasterTitle(en, group));
            check.accept(SettingsLayout.displayMasterSummary(en, group));
            for (var item : group.items()) {
                check.accept(SettingsCatalog.displayLabel(en, item.unit()));
                check.accept(SettingsCatalog.displayDescription(en, group.key(), item,
                        SettingsPresentation.summary(item.key(), item.description())));
                check.accept(SettingsCatalog.displayDescription(en, group.key(), item,
                        SettingsPresentation.help(item.key(), item.description())));
            }
        }
        for (var option : dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL) {
            check.accept(SettingsCatalog.displayLabel(en, SettingsPresentation.summary(option.key(), option.summary())));
            SettingsCatalog.displayLabels(en, option.labels()).forEach(check);
        }
        assertTrue(String.join("\n", missing), missing.isEmpty());
    }

    private static Context localized(String tag) {
        Configuration override = new Configuration();
        override.setLocales(LocaleList.forLanguageTags(tag));
        return RuntimeEnvironment.getApplication().createConfigurationContext(override);
    }

    private static Map<String, String> strings(String qualifier, String file) throws Exception {
        var xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(RESOURCES.resolve(qualifier).resolve(file).toFile());
        var elements = xml.getDocumentElement().getElementsByTagName("string");
        Map<String, String> strings = new LinkedHashMap<>();
        for (int i = 0; i < elements.getLength(); i++) {
            Element entry = (Element) elements.item(i);
            assertNull("Duplicate string " + entry.getAttribute("name"),
                    strings.put(entry.getAttribute("name"), entry.getTextContent()));
        }
        return strings;
    }

    private static List<String> arguments(String value) {
        return ARGUMENT.matcher(value).results().map(MatchResult::group).sorted().toList();
    }
}
