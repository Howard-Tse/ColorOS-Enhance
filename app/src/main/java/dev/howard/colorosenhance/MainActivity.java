package dev.howard.colorosenhance;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;

/** Activity boundaries retain the platform's predictive back and each page's saved scroll state. */
public final class MainActivity extends AppCompatActivity {
    public static final String NOTIFICATION_APP = "notification_app";
    static final String ICON_SLOT = "icon_slot";
    private static final String ROUNDED_PAGE_ENTER = "rounded_page_enter";
    private EnhanceApplication app;
    private String selected;
    private Runnable redraw=()->{};
    private boolean resumed;
    private int initialTab;
    private String notificationApp;
    private RoundedPageEnter pageEnter;
    void openIconStyle(String slot) {
        startActivity(new Intent(this, MainActivity.class).putExtra("group", "icons_styles")
                .putExtra(ICON_SLOT, slot).putExtra(ROUNDED_PAGE_ENTER, true));
    }
    void openPage(String route, int tab, String notificationPackage) {
        startActivity(new Intent(this, MainActivity.class).putExtra("group", route)
                .putExtra("feature_tab", tab).putExtra(NOTIFICATION_APP, notificationPackage)
                .putExtra(ROUNDED_PAGE_ENTER, true));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        app=(EnhanceApplication)getApplication();
        selected=state==null?getIntent().getStringExtra("group"):state.getString("group");
        initialTab=state==null?getIntent().getIntExtra("feature_tab",0):state.getInt("feature_tab");
        if ("icons_visibility".equals(selected)) initialTab=dev.howard.colorosenhance.icons.IconStyleCatalog.SHADE_TAB;
        selected=normalizeRoute(selected);
        String pkg=state==null?getIntent().getStringExtra(NOTIFICATION_APP):state.getString(NOTIFICATION_APP);
        if (!"cloud_notification_apps".equals(selected)
                || !dev.howard.colorosenhance.notifications.NotificationCloudRules.validPackage(pkg)) pkg=null;
        notificationApp=pkg;
        Runnable render=MiuixSettings.install(this,selected,initialTab,notificationApp);
        if (state == null && !"home".equals(selected) && getIntent().getBooleanExtra(ROUNDED_PAGE_ENTER, false))
            pageEnter = RoundedPageEnter.begin(this);
        redraw=()->{if(canShowUpdatePrompt())app.launchUpdates().check();render.run();};
    }
    @Override public void onStart(){super.onStart();app.observe(redraw);app.migration().foreground(this);app.settings().refresh();redraw.run();}
    @Override protected void onResume(){super.onResume();app.syncLanguage();resumed=true;redraw.run();}
    @Override protected void onPause(){resumed=false;redraw.run();super.onPause();}
    @Override public void onStop(){finishPageEnter();app.migration().background(this);app.removeObserver(redraw);super.onStop();}
    @Override public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        finishPageEnter();
    }
    private void finishPageEnter() {
        if (pageEnter != null) {
            pageEnter.finish();
            pageEnter = null;
        }
    }
    public boolean canShowUpdatePrompt(){
        var phase=app.migration().phase();
        return resumed && !isFinishing() && (phase==dev.howard.colorosenhance.migration.MigrationController.Phase.IDLE
                || phase==dev.howard.colorosenhance.migration.MigrationController.Phase.COMPLETE);
    }
    @Override protected void onSaveInstanceState(Bundle state){state.putString("group",selected);state.putInt("feature_tab",initialTab);state.putString(NOTIFICATION_APP,notificationApp);super.onSaveInstanceState(state);}
    public static String normalizeRoute(String route){
        String target=SettingsLayout.canonicalRoute(route);
        return SettingsLayout.known(target)?target:"home";
    }
}
