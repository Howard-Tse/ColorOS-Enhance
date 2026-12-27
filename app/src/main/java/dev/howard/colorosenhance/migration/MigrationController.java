package dev.howard.colorosenhance.migration;

import dev.howard.colorosenhance.R;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import dev.howard.colorosenhance.EnhanceApplication;
import dev.howard.colorosenhance.LauncherVisibility;
import dev.howard.colorosenhance.MainActivity;
import dev.howard.colorosenhance.SettingsCoordinator;
import io.github.libxposed.service.XposedService;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Application-owned, one-time rename migration. No ADB, database edits or silent uninstall. */
public final class MigrationController {
    public enum Phase { IDLE, FRAMEWORK, READING, WAITING_OLD, CONFLICT, FAILED, COMPLETE }
    private final EnhanceApplication app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WeakReference<Activity> foreground=new WeakReference<>(null);
    private volatile Phase phase=Phase.IDLE;
    private volatile String message;
    private boolean busy, openingMigration;
    private final ActivationRecovery<XposedService> recovery;
    public MigrationController(EnhanceApplication app){
        this.app=app;
        recovery=new ActivationRecovery<>(main,task->new Thread(task,"coloros-activation").start(),
                app::frameworkService,this::reconcileActivation);
    }
    private SharedPreferences local(){return app.getSharedPreferences("package_migration_v1",Context.MODE_PRIVATE);}
    public Phase phase(){return phase;}
    public String message(){
        String current = message;
        return current == null ? app.getString(R.string.migration_checking) : current;
    }
    public boolean blocksEditing(){return !local().getBoolean("complete",false);}
    public boolean imported(){return local().getBoolean("imported",false);}
    public boolean pendingPin(){return local().getBoolean("pending_pin",false);}
    public void frameworkChanged(){
        main.post(()->{
            if(foreground.get()!=null)attempt(false);
            else if(!blocksEditing())recovery.request();
        });
    }
    void afterReplacement(Runnable finishBroadcast){recovery.afterReplacement(finishBroadcast);}
    private void reconcileActivation(XposedService service){
        PackageActivation.Change result;
        synchronized(app.settings()){
            result=PackageActivation.reconcile(local(),android.os.Process.myUid()/100000,
                    group->prefs(service,group),this::legacyInstalled);
            if(result!=PackageActivation.Change.NONE)app.migrationChanged();
        }
        if(result==PackageActivation.Change.RESTORED)main.post(()->{
            if(foreground.get()==null || service!=app.frameworkService())return;
            message=app.getString(R.string.migration_activation_restored);
            android.widget.Toast.makeText(app,message,android.widget.Toast.LENGTH_LONG).show();
        });
    }
    public void foreground(Activity activity){
        foreground=new WeakReference<>(activity);
        if(activity instanceof MigrationActivity)openingMigration=false;
        attempt(false);showIfNeeded();
    }
    public void background(Activity activity){if(foreground.get()==activity)foreground.clear();}
    public void retry(){attempt(true);}
    public boolean legacyInstalled(){
        try{app.getPackageManager().getApplicationInfo(MigrationProtocol.LEGACY,0);return true;}
        catch(PackageManager.NameNotFoundException absent){return false;}
    }
    private boolean trustedLegacy(){
        return legacyInstalled() && app.getPackageManager().checkSignatures(app.getPackageName(),MigrationProtocol.LEGACY)==PackageManager.SIGNATURE_MATCH;
    }
    private void change(Phase value,String text){phase=value;message=text;app.migrationChanged();showIfNeeded();}
    private void showIfNeeded(){
        Activity activity=foreground.get();
        if(activity instanceof MainActivity && !activity.isFinishing() && blocksEditing()
                && phase!=Phase.COMPLETE && phase!=Phase.IDLE && !openingMigration){
            openingMigration=true;
            try{activity.startActivity(new Intent(activity,MigrationActivity.class));}
            catch(RuntimeException failed){openingMigration=false;throw failed;}
        }
    }
    private void attempt(boolean explicit){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->attempt(explicit));return;}
        if(busy)return;
        XposedService service=app.frameworkService();
        if(local().getBoolean("complete",false)){
            phase=Phase.COMPLETE;message=completionText();
            recovery.request();
            return;
        }
        if(service==null){
            if(legacyInstalled())change(Phase.FRAMEWORK,app.getString(R.string.migration_framework));
            return;
        }
        if(android.os.Process.myUid()/100000!=0){change(Phase.FAILED,app.getString(R.string.migration_primary_user_only));return;}
        if(!legacyInstalled()){
            String saved=local().getString("snapshot",null);
            if(saved!=null){try{finishImport(MigrationProtocol.decode(saved),service);}catch(RuntimeException failure){fail();}return;}
            try{
                if(!PackageActivation.initialize(group->prefs(service,group)))throw new IllegalStateException();
                if(!local().edit().remove("attempted").putBoolean("complete",true).commit())throw new IllegalStateException();
                change(Phase.COMPLETE,app.getString(R.string.migration_no_legacy));
            }catch(RuntimeException failure){fail();}
            return;
        }
        if(!trustedLegacy()){change(Phase.FAILED,app.getString(R.string.migration_certificate_mismatch));return;}
        if(!explicit && (phase==Phase.FAILED || phase==Phase.CONFLICT || local().getBoolean("attempted",false) && !imported())){
            if(phase==Phase.IDLE)change(Phase.FAILED,app.getString(R.string.migration_read_incomplete));
            return;
        }
        if(foreground.get()==null)return;
        if(!local().edit().putBoolean("attempted",true).commit()){fail();return;}
        boolean overwrite=explicit && phase==Phase.CONFLICT;
        busy=true;change(Phase.READING,app.getString(R.string.migration_reading));
        new Thread(()->{
            RootMigrationClient.Result result=null;
            try{result=RootMigrationClient.read(app,false);}catch(RuntimeException ignored){}
            RootMigrationClient.Result completed=result;
            main.post(()->{busy=false;
                if(completed==null || !trustedLegacy() || service!=app.frameworkService()){fail();return;}
                try{accept(completed,service,overwrite);}catch(RuntimeException error){fail();}
            });
        },"coloros-package-migration").start();
    }
    private void accept(RootMigrationClient.Result read,XposedService service,boolean explicit){
        MigrationProtocol.Snapshot source=read.snapshot();
        if(source==null)throw new IllegalArgumentException();
        boolean visible=true;
        try{int state=app.getPackageManager().getComponentEnabledSetting(new ComponentName(MigrationProtocol.LEGACY,
                MainActivity.class.getPackageName()+".Launcher"));visible=state==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT||state==PackageManager.COMPONENT_ENABLED_STATE_ENABLED;}
        catch(RuntimeException ignored){}
        var snapshot=new MigrationProtocol.Snapshot(source.groups(),source.appearance(),source.glass(),visible,source.pendingPin());
        synchronized(app.settings()){
            var store=store(service);var before=MigrationTransaction.capture(store);
            if(!imported() && !explicit && hasUserSettings(before)){
                change(Phase.CONFLICT,app.getString(R.string.migration_conflict));return;
            }
            String encoded=MigrationProtocol.encode(snapshot);
            if(!local().edit().putString("snapshot",encoded).putBoolean("pending_pin",snapshot.pendingPin()).commit())throw new IllegalStateException();
            if(read.state()==RootMigrationReader.LegacyState.ENABLED){
                var target=activation(snapshot,false);
                if(!MigrationTransaction.apply(store,before,target).success())throw new IllegalStateException();
                if(!local().edit().putBoolean("imported",true).commit())throw new IllegalStateException();
                change(Phase.WAITING_OLD,app.getString(R.string.migration_waiting_old));
            }else if(read.state()==RootMigrationReader.LegacyState.DISABLED)finishImport(snapshot,service);
            else throw new IllegalStateException();
        }
    }
    static boolean hasUserSettings(Map<String,Map<String,Object>> groups){
        for(var group:groups.entrySet())for(var item:group.getValue().entrySet()){
            if(!SettingsCoordinator.validValue(group.getKey(),item.getKey(),item.getValue()))continue;
            if("installer".equals(group.getKey()) && "target_package".equals(item.getKey()) && "".equals(item.getValue()))continue;
            return true;
        }
        return false;
    }
    static Map<String,Map<String,Object>> activation(MigrationProtocol.Snapshot snapshot,boolean ready){
        var result=new LinkedHashMap<String,Map<String,Object>>();
        for(String group:MigrationProtocol.GROUPS){
            var values=new LinkedHashMap<String,Object>(snapshot.importGroups().get(group));
            if(!ready)values.put("integration".equals(group)?"show_entry":"enabled",false);
            result.put(group,Map.copyOf(values));
        }
        result.put(PackageActivation.GROUP,Map.of(PackageActivation.READY,ready));
        return Map.copyOf(result);
    }
    private void finishImport(MigrationProtocol.Snapshot snapshot,XposedService service){
        synchronized(app.settings()){
            var store=store(service);var outcome=MigrationTransaction.apply(store,MigrationTransaction.capture(store),activation(snapshot,true));
            if(!outcome.success())throw new IllegalStateException();
            if(!app.getSharedPreferences("ui_presentation",Context.MODE_PRIVATE).edit()
                    .putInt("appearance",snapshot.appearance()).putBoolean("liquid_navigation",snapshot.glass()).commit())throw new IllegalStateException();
            if(!local().edit().putBoolean("imported",true).putBoolean("pending_pin",snapshot.pendingPin()).putBoolean("complete",true).commit())throw new IllegalStateException();
            // Do not hide the new launcher while the handoff is still pending.
            boolean launcher=new LauncherVisibility(app).setVisible(snapshot.launcherVisible());
            change(Phase.COMPLETE,completionText()+(launcher?"":app.getString(R.string.migration_launcher_failed)));
        }
    }
    private String completionText(){
        if(!imported())return app.getString(R.string.migration_ready);
        return app.getString(R.string.migration_complete)
                +(pendingPin()?app.getString(R.string.migration_staged_pin):"");
    }
    private void fail(){change(Phase.FAILED,app.getString(R.string.migration_failed));}
    private SharedPreferences prefs(XposedService service,String group){
        if(service!=app.frameworkService())throw new IllegalStateException("Framework changed");
        return service.getRemotePreferences(group);
    }
    private MigrationTransaction.Store store(XposedService service){
        return new MigrationTransaction.Store(){
            public Map<String,Object> read(String group){
                var result=new LinkedHashMap<String,Object>();prefs(service,group).getAll().forEach((key,value)->result.put(key,value instanceof Set<?> set?Set.copyOf(set):value));return result;
            }
            public boolean replace(String group,Map<String,Object> values){
                var editor=prefs(service,group).edit().clear();values.forEach((key,value)->{
                    if(value instanceof Boolean v)editor.putBoolean(key,v);else if(value instanceof Integer v)editor.putInt(key,v);
                    else if(value instanceof Long v)editor.putLong(key,v);else if(value instanceof Float v)editor.putFloat(key,v);
                    else if(value instanceof String v)editor.putString(key,v);else if(value instanceof Set<?> v){
                        var strings=new java.util.HashSet<String>();for(Object item:v)if(item instanceof String s)strings.add(s);editor.putStringSet(key,strings);
                    }else throw new IllegalArgumentException();
                });return editor.commit();
            }
        };
    }
}
