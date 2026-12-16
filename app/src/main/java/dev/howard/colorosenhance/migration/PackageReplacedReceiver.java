package dev.howard.colorosenhance.migration;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import dev.howard.colorosenhance.EnhanceApplication;

/** Give an already initialized installation time to reconnect after an in-place update. */
public final class PackageReplacedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        if (!(context.getApplicationContext() instanceof EnhanceApplication app)) return;
        if (android.os.Process.myUid() / 100000 != 0 || app.migration().blocksEditing()) return;
        PendingResult pending = goAsync();
        app.migration().afterReplacement(pending::finish);
    }
}
