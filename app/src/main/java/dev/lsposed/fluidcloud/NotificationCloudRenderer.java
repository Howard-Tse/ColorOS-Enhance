package dev.lsposed.fluidcloud;

import android.service.notification.StatusBarNotification;
import android.view.View;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

interface NotificationCloudRenderer {
    ClassLoader loader();
    void update(List<NotificationCloudStore.Entry<StatusBarNotification>> notifications, NotificationCloudRules rules,
                Set<String> autoExpand);
    default void update(List<NotificationCloudStore.Entry<StatusBarNotification>> notifications, NotificationCloudRules rules) {
        update(notifications, rules, Set.of());
    }
    boolean available();
    boolean hasShadeCard(String key);
    default boolean supportsGroupPager() { return false; }
    default NotificationShadePages.Page expandedPage(String key) { return null; }
    default boolean handlesExpandedSwipe(View row, int direction) { return false; }
    default void hideHistoricalPages() { }
    default void showShadePage(NotificationShadePages.Page page) throws ReflectiveOperationException {
        throw new UnsupportedOperationException("Native grouped media layout unavailable");
    }
    int capsuleWidthLimit(View view);
    boolean isConvertedCapsule(View view);
    default Function<View, String> returningCaption(String key, long revision) { return null; }
    default String ongoingCapsuleKey(View view) { return null; }
    boolean open(String key);
    default boolean open(String key, View anchor) { return open(key); }
    void closeCard(Runnable continuation);
    void close();
}
