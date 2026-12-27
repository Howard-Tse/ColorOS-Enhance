package dev.lsposed.fluidcloud;

import android.content.Context;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.notifications.NotificationFolders.Folder;

final class NotificationFolderText {
    private NotificationFolderText() {}

    static String center(Context context) {
        return LocalizedText.fromModule(context, R.string.runtime_detail_notification_panel, "通知中心");
    }

    static String back(Context context, Folder folder) {
        if (folder == null) return LocalizedText.fromModule(context, R.string.navigation_text_back_to_the_notification_panel, "返回通知中心");
        return LocalizedText.fromModule(context, R.string.folder_return, "%1$s，返回通知中心", folder.displayName(context));
    }

    static String notifications(Context context, int size) {
        return LocalizedText.quantity(context, R.plurals.folder_notifications, size, size + " 条通知");
    }

    static String count(Context context, boolean apps, int size) {
        return apps ? LocalizedText.quantity(context, R.plurals.folder_apps, size, size + " 个应用")
                : LocalizedText.quantity(context, R.plurals.folder_short_count, size, size + " 条");
    }
}
