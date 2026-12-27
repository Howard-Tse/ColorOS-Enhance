package dev.howard.colorosenhance.settings;

import static org.junit.Assert.*;

import android.app.Application;
import android.os.Bundle;
import android.preference.PreferenceGroup;
import dev.howard.colorosenhance.AppLanguage;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.SettingsLayout;
import dev.howard.colorosenhance.SettingsPresentation;
import java.util.Set;
import java.util.TreeSet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class, qualifiers = "zh-rCN")
public class EmbeddedLanguageTest {
    private final Set<String> leaks = new TreeSet<>();

    private void check(String key, CharSequence text) {
        if (text != null && !text.toString().equals("简体中文") && !text.toString().equals("简体中文 (Simplified Chinese)")
                && text.toString().codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN)) {
            leaks.add(key + " " + text);
        }
    }

    private void checkNative(PreferenceGroup parent) {
        for (int i = 0; i < parent.getPreferenceCount(); i++) {
            var row = parent.getPreference(i);
            check("native title", row.getTitle());
            check("native summary", row.getSummary());
            if (row instanceof PreferenceGroup group) checkNative(group);
        }
    }

    @Test public void englishOnChineseHostIncludesNativeFallbackChoicesAndCompactSummaries() throws Exception {
        AppLanguage previous = LocalizedText.bridgeLanguage();
        try {
            LocalizedText.useBridgeLanguage(AppLanguage.ENGLISH);
            int count = 0;
            for (String route : new TreeSet<>(SettingsLayout.routes())) {
                var fixture = new NativeSettingsPageTest.Fixture(route, true);
                var page = fixture.page;
                page.start();
                try {
                    fixture.backend.connected();
                    for (String group : fixture.backend.requestedGroups()) {
                        Bundle snapshot = NativeSettingsPageTest.config(1, true);
                        snapshot.putString("settings_style", SettingsPresentation.MATERIAL);
                        snapshot.putBoolean("settings_system_accent", false);
                        snapshot.putString(AppLanguage.KEY, "en");
                        Bundle values = snapshot.getBundle("values");
                        values.putBoolean("realtime_media_wave", true);
                        values.putBoolean("free_edit", true);
                        values.putInt("free_landscape_mode", 2);
                        fixture.backend.replyGroup(group, snapshot);
                    }
                    checkNative(fixture.host.screen);
                    for (int index = 0; index < Math.max(1, SettingsPresentation.tabs(route).size()); index++) {
                        page.selectTab(index);
                        for (var section : page.embeddedGroups()) {
                            check("section", section.getTitle());
                            for (var row : section.getRows()) {
                                count++;
                                check(row.getKey(), row.getTitle());
                                check(row.getKey(), row.getSummary());
                                check(row.getKey(), row.getTip());
                                if (row.getChoice() != null) {
                                    for (String label : row.getChoice().getOptions()) check(row.getKey(), label);
                                }
                            }
                        }
                    }
                    assertEquals("zh", fixture.host.context.getResources().getConfiguration().getLocales().get(0).getLanguage());
                } finally {
                    page.stop();
                    fixture.host.context.finish();
                }
            }
            assertTrue("Too few rows " + count, count > 200);
            assertTrue(String.join("\n", leaks), leaks.isEmpty());
        } finally {
            LocalizedText.useBridgeLanguage(previous);
        }
    }
}
