package dev.howard.colorosenhance.navigation;

import static org.junit.Assert.*;

import android.content.ComponentName;
import dev.howard.colorosenhance.SettingsCoordinator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationInsetRulesTest {
    private static final String APP = "com.example.reader";
    private static final String NAV = APP + ":id/bottom_bar";
    private static final String LIST = APP + ":id/list";

    @Test public void aVisibleMarkerOverridesOnlyItsOwnAppsDefault() {
        var profile = new NavigationInsetRules.Profile(0, List.of(new NavigationInsetRules.Rule(NAV, 12)));
        var rules = new NavigationInsetRules(Map.of(APP, profile));
        assertEquals(12, rules.resolve(APP, profile.match(Set.of(NAV, LIST)), 9));
        assertEquals(0, rules.resolve(APP, profile.match(Set.of(LIST)), 9));
        assertEquals(9, rules.resolve("com.example.other", NAV, 9));
        assertEquals(9, rules.resolve(null, NAV, 9));
    }

    @Test public void ruleOrderSurvivesBackupAndSupportsSystemFallback() {
        var profile = new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of(
                new NavigationInsetRules.Rule(NAV, NavigationInsetRules.SYSTEM),
                new NavigationInsetRules.Rule(LIST, 0)));
        var rules = new NavigationInsetRules(Map.of(APP, profile));
        assertTrue(SettingsCoordinator.validValue("navigation", NavigationInsetRules.KEY, rules.encode()));
        var restored = NavigationInsetRules.parse(rules.encode());
        assertEquals(rules, restored);
        assertEquals(NAV, restored.apps().get(APP).match(Set.of(LIST, NAV)));
        assertEquals(NavigationInsetRules.SYSTEM, restored.resolve(APP, NAV, 9));
        assertEquals(9, restored.resolve(APP, null, 9));
        assertEquals(9, restored.replace(APP, null).resolve(APP, NAV, 9));
    }

    @Test public void invalidAndDuplicateMarkersDoNotReplaceSavedRules() {
        for (var marker : List.of(new NavigationInsetRules.Rule(NAV, -2),
                new NavigationInsetRules.Rule(NAV, 49), new NavigationInsetRules.Rule("display text", 0))) {
            var bad = new NavigationInsetRules(Map.of(APP, new NavigationInsetRules.Profile(0, List.of(marker))));
            assertFalse(SettingsCoordinator.validValue("navigation", NavigationInsetRules.KEY, bad.encode()));
        }
        var marker = new NavigationInsetRules.Rule(NAV, 0);
        var duplicate = new NavigationInsetRules(Map.of(APP,
                new NavigationInsetRules.Profile(0, List.of(marker, marker))));
        assertNull(NavigationInsetRules.parse(duplicate.encode()));
    }

    @Test public void aControlWithoutAnIdCanMatchWithoutUsingItsTextOrScreenPosition() {
        var identity = new NavigationInsetControlMarker();
        String main = NavigationInsetControlMarker.path(null, -1, "android.widget.FrameLayout");
        String tabs = NavigationInsetControlMarker.path(main, 1, "android.widget.LinearLayout");
        String tab = NavigationInsetControlMarker.path(tabs, 0, "android.widget.Button");
        String otherTab = NavigationInsetControlMarker.path(tabs, 1, "android.widget.Button");
        String marker = identity.marker(tab, 1);
        var profile = new NavigationInsetRules.Profile(0, List.of(new NavigationInsetRules.Rule(marker, 12)));
        var restored = NavigationInsetRules.parse(new NavigationInsetRules(Map.of(APP, profile)).encode());
        assertTrue(NavigationInsetRules.isStructureMarker(marker));
        assertFalse(NavigationInsetRules.isStructureMarker("layout:raw page text"));
        assertNull(profile.match(Set.of(identity.marker(otherTab, 1), identity.marker(tab, 0))));
        assertEquals(12, restored.resolve(APP, profile.match(Set.of(
                new NavigationInsetControlMarker().marker(tab, 1))), 9));
    }

    @Test public void activityRulesMatchOnlyTheCurrentAppAndItsExactPage() {
        String home = APP + ".HomeActivity";
        String detail = APP + ".DetailActivity";
        var profile = new NavigationInsetRules.Profile(0, List.of(new NavigationInsetRules.Rule(NAV, 14)))
                .withActivity(home, 12).withActivity(detail, NavigationInsetRules.SYSTEM);
        var restored = NavigationInsetRules.parse(new NavigationInsetRules(Map.of(APP, profile)).encode());
        assertEquals(12, restored.resolve(APP, new ComponentName(APP, home), null, 8));
        assertEquals(14, restored.resolve(APP, new ComponentName(APP, home), NAV, 8));
        assertEquals(NavigationInsetRules.SYSTEM, restored.resolve(APP, new ComponentName(APP, detail), null, 8));
        assertEquals(0, restored.resolve(APP, new ComponentName("com.example.other", home), null, 8));
        assertEquals(0, restored.resolve(APP, null, null, 8));
        assertEquals(8, restored.resolve("com.example.other", new ComponentName(APP, home), NAV, 8));
        assertEquals(12, new NavigationInsetRules(Map.of(APP, profile.withRules(List.of()).withDefault(3)))
                .resolve(APP, new ComponentName(APP, home), null, 8));
    }

    @Test public void anActivityOnlyProfileCanBeRemovedAndOldControlRulesStillLoad() {
        String home = APP + ".HomeActivity";
        var base = new NavigationInsetRules(Map.of());
        var profile = new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of()).withActivity(home, 12);
        var configured = base.replace(APP, profile);
        assertTrue(configured.apps().containsKey(APP));
        assertEquals(base, configured.replace(APP, profile.withActivity(home, null)));
        assertNull(NavigationInsetRules.parse(base.replace(APP, profile.withActivity("page title", 0)).encode()));
        var legacy = NavigationInsetRules.parse("{\"com.example.reader\":{\"dp\":0,\"markers\":[{\"id\":\"tab\",\"dp\":12}]}}");
        assertTrue(legacy.apps().get(APP).activities().isEmpty());
        assertEquals(12, legacy.resolve(APP, new ComponentName(APP, home), "tab", 8));
        assertFalse(legacy.hasFooterFills());
    }

    @Test public void footerFillCanFollowTheAppInsetAndDoesNotAffectAnotherActivity() {
        var activity = new ComponentName(APP, APP + ".DetailActivity");
        var other = new ComponentName(APP, APP + ".HomeActivity");
        var profile = new NavigationInsetRules.Profile(14, List.of())
                .withActivity(activity.getClassName(), NavigationInsetRules.INHERIT, true);
        var original = new NavigationInsetRules(Map.of()).replace(APP, profile);
        var rules = NavigationInsetRules.parse(original.encode());
        assertEquals(original, rules);
        assertTrue(rules.fillsFooter(activity));
        assertFalse(rules.fillsFooter(other));
        assertEquals(14, rules.resolve(APP, activity, null, 9));
        assertEquals(Set.of(activity.getClassName()), profile.activityNames());
        assertEquals(14, profile.withActivity(activity.getClassName(), null).dp());
        assertFalse(profile.withActivity(activity.getClassName(), null).footerOverrides().containsKey(activity.getClassName()));
    }

    @Test public void changingEitherActivitySettingCanPreserveTheOther() {
        var activity = APP + ".DetailActivity";
        var profile = new NavigationInsetRules.Profile(14, List.of())
                .withActivity(activity, NavigationInsetRules.SYSTEM, true)
                .withActivity(activity, 8);
        assertEquals(Map.of(activity, true), profile.footerOverrides());
        assertEquals(Integer.valueOf(8), profile.withActivity(activity, 8, false).activities().get(activity));
    }

    @Test public void appDefaultCoversUnlistedActivitiesAndAllowsAnActivityToOptOut() {
        var home = new ComponentName(APP, APP + ".HomeActivity");
        var detail = new ComponentName(APP, APP + ".DetailActivity");
        var otherApp = new ComponentName("com.example.other", "com.example.other.MainActivity");
        var profile = new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of(
                new NavigationInsetRules.Rule(LIST, 0)))
                .withDefaultFooterFill(true).withActivity(detail.getClassName(), 16, false);
        var original = new NavigationInsetRules(Map.of()).replace(APP, profile);
        String encoded = original.encode();
        assertTrue(SettingsCoordinator.validValue("navigation", NavigationInsetRules.KEY, encoded));
        var rules = NavigationInsetRules.parse(encoded);
        assertEquals(original, rules);
        assertTrue(rules.hasFooterFills());
        assertTrue(rules.fillsFooter(home));
        assertFalse(rules.fillsFooter(detail));
        assertFalse(rules.fillsFooter(otherApp));
        assertEquals(9, rules.resolve(APP, home, null, 9));
        assertEquals(16, rules.resolve(APP, detail, null, 9));
        assertEquals(0, rules.resolve(APP, home, LIST, 9));
        assertTrue(rules.replace(APP, profile.withActivity(detail.getClassName(), 16, null)).fillsFooter(detail));
    }

    @Test public void fillOnlyAppRemainsInTheRulesUntilItsDefaultIsTurnedOff() {
        var empty = new NavigationInsetRules(Map.of());
        var profile = new NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, List.of()).withDefaultFooterFill(true);
        var rules = empty.replace(APP, profile);
        assertTrue(rules.usesWindowInsets());
        assertTrue(rules.hasFooterFills());
        assertEquals(empty, rules.replace(APP, profile.withDefaultFooterFill(false)));
    }

    @Test public void oldActivityOptInsRemainExplicitAndMatchWithAppDefaultOff() {
        String old = "{\"com.example.reader\":{\"dp\":-2,\"markers\":[],\"footerFills\":[\"com.example.reader.Page\"]}}";
        var rules = NavigationInsetRules.parse(old);
        var enabled = new ComponentName(APP, APP + ".Page");
        var unlisted = new ComponentName(APP, APP + ".Unlisted");
        var profile = rules.apps().get(APP);
        assertFalse(profile.defaultFooterFill());
        assertTrue(rules.fillsFooter(enabled));
        assertFalse(rules.fillsFooter(unlisted));
        var turnedOff = profile.withDefaultFooterFill(true).withDefaultFooterFill(false);
        assertTrue(rules.replace(APP, turnedOff).fillsFooter(enabled));
        assertNull(NavigationInsetRules.parse(old.replace("\"footerFills\"", "\"defaultFooterFill\"")));
        assertNull(NavigationInsetRules.parse(old.replace("\"markers\":[]",
                "\"markers\":[],\"footerFillExclusions\":[\"com.example.reader.Page\"]")));
    }
}
