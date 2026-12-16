package dev.howard.colorosenhance;

import android.graphics.Bitmap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import dev.howard.colorosenhance.icons.*;
import dev.howard.colorosenhance.navigation.NavigationInsetRules;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconBackupRecoveryTest {
    private static String svg(String shape) {
        String xml = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 15'>" + shape + "</svg>";
        return "svg:" + Base64.getEncoder().encodeToString(xml.getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] png() {
        var out = new ByteArrayOutputStream();
        var bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xffabcdef);
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        bitmap.recycle();
        return out.toByteArray();
    }
    private static IconStyles data() {
        return IconStyles.STOCK.preset(true).withGap(19)
            .withBluetooth(new IconStyles.Bluetooth(true, false, true, false, true, 110, 5, true))
            .withLettering(new IconStyles.Lettering(107,650,88,1,95,-1))
            .withStyle("wifi", new IconStyles.Style(true, 105, -.75f, 1.25f, 0))
            .withSpeed(new SpeedStyle(SpeedStyle.Layout.SINGLE, SpeedStyle.Units.MBPS, SpeedStyle.Suffix.CUSTOM,
                    "兆/秒|,M", 2, SpeedStyle.Font.MONO, 25, 14, 650, 550, 6))
            .withImage("battery","charging.fill", new IconStyles.Image(svg("<rect width='30' height='10'/>"), true))
            .withImage("bluetooth","arrows", new IconStyles.Image(Base64.getEncoder().encodeToString(png()), false));
    }
    private static String backup(String raw, List<SettingsBackup.Issue> issues) {
        return SettingsBackup.encode(Map.of("icons",Map.of(IconStyles.KEY,raw,"hidden.event.privacy_noise",true)),
                Set.of("icons"),List.of("wifi"),issues);
    }

    @Test public void currentImagesAndOptionsRoundTrip() {
        var s = data();
        var issues = new ArrayList<SettingsBackup.Issue>();
        var plan = SettingsBackup.decode(backup(s.encode(), issues));
        assertTrue(issues.toString(),issues.isEmpty());
        assertTrue(plan.issues().isEmpty());
        assertEquals(s,IconStyles.from(plan.groups().get("icons")));
        assertEquals(true,plan.groups().get("icons").get("hidden.event.privacy_noise"));
        assertTrue(plan.groups().get("icons").containsKey("hidden.stacked_mobile"));
    }

    @Test public void automaticAndManualNetworkWidthsSurviveExportAndRestore() {
        for (int width : new int[]{0, 150}) {
            var s = data().withLettering(new IconStyles.Lettering(107,650,width,1,95,-1,10));
            var issues = new ArrayList<SettingsBackup.Issue>();
            var plan = SettingsBackup.decode(backup(s.encode(), issues));
            assertTrue(issues.toString(), issues.isEmpty());
            assertTrue(plan.issues().isEmpty());
            assertEquals(s, IconStyles.from(plan.groups().get("icons")));
        }
    }

    @Test public void skipOnlyBrokenPartsAndPreserveThosePartsLocally() {
        var s = data();
        String truncated = Base64.getEncoder().encodeToString(Arrays.copyOf(png(),45));
        String broken = s.encode().replaceAll("@speed,[^|]*","@speed,invalid")
                + "|wifi/3,1," + truncated + "|wifi/2,1," + svg("<path d='M0,0'/>");
        var issues = new ArrayList<SettingsBackup.Issue>();
        var file = backup(broken,issues);
        assertEquals(3,issues.size());
        assertFalse(file.contains("wifi/3,1," + truncated));
        var plan = SettingsBackup.decode(file);
        assertEquals(Set.of("@speed","wifi/3","wifi/2"),plan.skippedIcons());
        var local = IconStyles.STOCK.withSpeed(s.speed()).withImage("wifi","3",s.image("bluetooth","arrows"));
        var restored = IconStyleBackup.restore((String)plan.groups().get("icons").get(IconStyles.KEY),
                Map.of(IconStyles.KEY,local.encode()),plan.skippedIcons());
        assertEquals(s.withImage("wifi","3",local.image("wifi","3")),IconStyles.from(Map.of(IconStyles.KEY,restored)));
    }

    @Test public void importedInvalidEntryDoesNotDiscardOtherAssets() throws Exception {
        var s = data();
        var file = new JSONObject(backup(s.encode(),new ArrayList<>()));
        file.getJSONObject("settings").getJSONObject("icons").put(IconStyles.KEY,
            s.encode()+"|wifi/invalid,1,AA==|wifi/1,0,"+svg("<path d='M0,0'/>"));
        var plan = SettingsBackup.decode(file.toString());
        assertEquals(2,plan.issues().size());
        assertEquals(s,IconStyles.from(plan.groups().get("icons")));
    }

    @Test public void invalidCloudAndNavigationRulesAlsoReported() {
        var issues = new ArrayList<SettingsBackup.Issue>();
        SettingsBackup.encode(Map.of("cloud",Map.of(NotificationCloudRules.KEY,"{"),"navigation",Map.of(NavigationInsetRules.KEY,"{")),
                Set.of("cloud",SettingsBackup.NAVIGATION_INSET_APPS),List.of(),issues);
        assertEquals(2,issues.size());
    }
}
