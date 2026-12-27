package dev.howard.colorosenhance.migration;

import dev.howard.colorosenhance.R;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import dev.howard.colorosenhance.EnhanceApplication;
import dev.howard.colorosenhance.MainActivity;
import dev.howard.colorosenhance.SettingsPageHost;

/** The migration surface is private to the new app; uninstall always uses system confirmation. */
public final class MigrationActivity extends AppCompatActivity {
    private EnhanceApplication app;private LinearLayout content;
    private final Runnable redraw=this::render;
    @Override public void onCreate(Bundle state){
        SettingsPageHost.applyAppearance(this);
        super.onCreate(state);app=(EnhanceApplication)getApplication();
        var scroll=new android.widget.ScrollView(this);content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(24*getResources().getDisplayMetrics().density);content.setPadding(pad,pad,pad,pad*2);
        scroll.setFillViewport(true);scroll.addView(content);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){
                if(app.migration().blocksEditing())finishAffinity();else finish();
            }
        });
        SettingsPageHost.install(this,getString(R.string.settings_migrate_settings),scroll,()->getOnBackPressedDispatcher().onBackPressed());
        render();
    }
    @Override public void onStart(){super.onStart();app.observe(redraw);app.migration().foreground(this);render();}
    @Override public void onStop(){app.migration().background(this);app.removeObserver(redraw);super.onStop();}
    private void text(String value,int size){var view=new TextView(this);view.setText(value);view.setTextSize(size);view.setPadding(0,12,0,20);content.addView(view);}
    private void button(String title,Runnable action){var view=new Button(this);view.setText(title);view.setOnClickListener(v->action.run());content.addView(view);}
    private void render(){
        if(content==null)return;content.removeAllViews();var migration=app.migration();
        text(migration.message(),16);
        text(getString(R.string.migration_packages, MigrationProtocol.LEGACY, MigrationProtocol.CURRENT),12);
        if(migration.phase()==MigrationController.Phase.READING){content.addView(new ProgressBar(this));return;}
        if(migration.phase()==MigrationController.Phase.COMPLETE){
            button(getString(R.string.migration_open_new),()->{startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));finish();});
            if(migration.imported() && migration.legacyInstalled())button(getString(R.string.migration_uninstall_old),()->{
                try{startActivity(new Intent(Intent.ACTION_DELETE,Uri.parse("package:"+MigrationProtocol.LEGACY)));}
                catch(RuntimeException missing){text(getString(R.string.migration_uninstall_fallback),14);}
            });
        }else{
            button(migration.phase()==MigrationController.Phase.CONFLICT?getString(R.string.migration_accept_conflict):getString(R.string.migration_retry),migration::retry);
            text(getString(R.string.migration_instructions),14);
            button(getString(R.string.migration_legacy_app_info),()->{try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+MigrationProtocol.LEGACY)));}catch(RuntimeException ignored){}});
        }
    }
}
