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
    @Override public void onCreate(Bundle state) {
        SettingsPageHost.applyAppearance(this);
        super.onCreate(state);
        var body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density); body.setPadding(padding, padding, padding, padding);
        TextView label = new TextView(this);
        label.setText(getString(R.string.notification_test_instructions, getString(R.string.app_name),
                getIntent().getIntExtra("notification_id", -1)));
        body.addView(label);
        button(body, "发送进度通知", () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID, 35, false, true));
        button(body, "发送普通通知", () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 1, 0, false, false));
        button(body, "发送静默通知", () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 2, 0, true, false));
        button(body, "更新同一通知", () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID, 75, false, true));
        button(body, "发送六条普通通知", () -> { for (int i = 4; i < 10; i++) NotificationTestReceiver.post(this, NotificationTestReceiver.ID + i, 0, false, false); });
        button(body, "清除本轮测试通知", () -> NotificationTestReceiver.clear(this));
        button(body, "发送 30 条通知（容量测试）", () -> { for (int i = 4; i < 34; i++) NotificationTestReceiver.post(this, NotificationTestReceiver.ID + i, 0, false, false); });
        button(body, "发送高优先级测试通知", () -> NotificationTestReceiver.post(this, NotificationTestReceiver.ID + 3, 0, false, false, true));
        button(body, "退出自测页并交替更新两条长短通知", () -> {
            NotificationTestReceiver.testWidths(getApplicationContext());
            finish();
        });
        button(body, "发送两条不同高度的分组通知", () -> NotificationTestReceiver.testPages(this));
        var scroll = new android.widget.ScrollView(this);
        scroll.addView(body);
        SettingsPageHost.install(this, "通知转流体云自测", scroll, this::finish);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
    }
    private void button(LinearLayout body, String title, Runnable action) { Button button = new Button(this); button.setText(title); button.setOnClickListener(view -> action.run()); body.addView(button); }
}
