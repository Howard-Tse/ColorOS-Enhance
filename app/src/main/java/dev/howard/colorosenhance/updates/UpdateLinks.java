package dev.howard.colorosenhance.updates;

import dev.howard.colorosenhance.SettingsCatalog;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import dev.howard.colorosenhance.BuildConfig;

/** The Settings host opens the module Activity, so networking never runs in the host process. */
public final class UpdateLinks {
    private static final String COOLAPK_FEEDBACK =
            "https://www.coolapk.com/feed/75414856?s=NDMxNjM3ZDNkMzUzMWc2YjExYTc5Y3oa1674";
    private static final String QQ_GROUP = "https://qm.qq.com/q/I75BAhu9ak";
    private UpdateLinks() { }
    public static void check(Context context) {
        launch(context, new Intent().setComponent(new ComponentName(BuildConfig.PUBLIC_APPLICATION_ID,
                "dev.howard.colorosenhance.updates.UpdateActivity")));
    }
    public static void repository(Context context) { browser(context, ReleaseInfo.SOURCE_URL); }
    public static void coolapkFeedback(Context context) { browser(context, COOLAPK_FEEDBACK); }
    public static void joinQqGroup(Context context) { browser(context, QQ_GROUP); }
    static void browser(Context context, String url) {
        launch(context, new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
    }
    private static void launch(Context context, Intent intent) {
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch (RuntimeException unavailable) { Toast.makeText(context, SettingsCatalog.displayLabel(context, "暂时无法打开，请确认模块和浏览器已安装并启用。"), Toast.LENGTH_LONG).show(); }
    }
}
