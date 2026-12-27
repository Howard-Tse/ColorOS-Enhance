package dev.howard.colorosenhance.notifications;

import android.Manifest;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsPageHost;

public final class NotificationTestActivity extends AppCompatActivity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(dev.howard.colorosenhance.AppLanguage.forModule(base));
    }

    @Override public void onCreate(Bundle state) {
        SettingsPageHost.applyAppearance(this);
        super.onCreate(state);
        var body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density); body.setPadding(padding, padding, padding, padding);
        TextView label = new TextView(this);
        label.setText(getString(R.string.notification_test_instructions, getString(R.string.app_name),
                getIntent().getIntExtra("notification_id", -1)));
        body.addView(label);
        button(body, getString(R.string.notification_test_progress), () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID, 35, false, true));
        button(body, getString(R.string.notification_test_standard), () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 1, 0, false, false));
        button(body, getString(R.string.notification_test_quiet), () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 2, 0, true, false));
        button(body, getString(R.string.notification_test_update_same), () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID, 75, false, true));
        button(body, getString(R.string.notification_test_send_six), () -> { for (int i = 4; i < 10; i++) NotificationTestReceiver.post(this, NotificationTestReceiver.ID + i, 0, false, false); });
        button(body, getString(R.string.notification_test_clear), () -> NotificationTestReceiver.clear(this));
        button(body, getString(R.string.notification_test_capacity), () -> { for (int i = 4; i < 34; i++) NotificationTestReceiver.post(this, NotificationTestReceiver.ID + i, 0, false, false); });
        button(body, getString(R.string.notification_test_high_priority), () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 3, 0, false, false, true));
        button(body, getString(R.string.notification_test_alternating), () -> {
            NotificationTestReceiver.testWidths(getApplicationContext());
            finish();
        });
        button(body, getString(R.string.notification_test_two_pages), () -> NotificationTestReceiver.testPages(this));
        var scroll = new android.widget.ScrollView(this);
        scroll.addView(body);
        SettingsPageHost.install(this, getString(R.string.notification_test_title), scroll, this::finish);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
    }
    private void button(LinearLayout body, String title, Runnable action) { Button button = new Button(this); button.setText(title); button.setOnClickListener(view -> action.run()); body.addView(button); }
}
