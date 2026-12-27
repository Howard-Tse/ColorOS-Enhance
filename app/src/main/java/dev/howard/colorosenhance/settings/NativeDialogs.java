package dev.howard.colorosenhance.settings;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.*;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.navigation.NavigationAppearance;
import dev.howard.colorosenhance.ui.WaveBandAxisView;
import dev.lsposed.fluidcloud.MediaWaveBands;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.*;
final class NativeDialogs {
    private final Context context;
    private final HostReflection host;
    private final Consumer<String> error;
    private final List<EditText> inputs=new ArrayList<>();
    private Dialog active;
    NativeDialogs(Context context,HostReflection host,Consumer<String> error) {
        this.context=context; this.host=host; this.error=error;
    }
    void number(SettingsCatalog.Item item,int current,IntConsumer save) {
        number(item, SettingsCatalog.displayLabel(context, item.title()), current, save);
    }

    void number(SettingsCatalog.Item item, String title, int current, IntConsumer save) {
        clear();
        try {
            EditText input=input(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            input.setText(format(current,item.divisor())); input.selectAll();
            String range = format(item.min(), item.divisor()) + "–" + format(item.max(), item.divisor()) + " " + SettingsCatalog.displayLabel(context, item.unit());
            range = LocalizedText.fromModule(context, R.string.native_number_step, "%1$s，步长 %2$s",
                    range, format(item.step(), item.divisor()));
            show(title,range,container(input),()-> {
                Integer value=NativeNumberInput.parse(input.getText().toString(),item.min(),item.max(),item.step(),item.divisor());
                if(value==null) { input.setError(text(R.string.native_invalid_number, "请输入范围内且符合步长的数值")); return; }
                clear(); save.accept(value);
            });
        } catch(ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    void dockPreview(Map<String, ?> values) {
        clear();
        try {
            var preview = new dev.howard.colorosenhance.dock.DockPreview(context);
            preview.bind(values);
            LinearLayout content = container();
            content.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(132 * context.getResources().getDisplayMetrics().density)));
            show(SettingsCatalog.displayLabel(context, "桌面 Dock 栏"),
                SettingsCatalog.displayLabel(context, "点按示意图预览锁屏与解锁，长按预览最近任务转场。"), content, this::clear);
        } catch (ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    void handleColor(NavigationAppearance.ColorOption option, String current, Consumer<String> save) {
        clear();
        try {
            EditText input = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setHint("#RRGGBB");
            input.setText(current);
            input.selectAll();
            String hint=dev.howard.colorosenhance.dock.DockConfig.isColor(option.key())
                    ? SettingsCatalog.displayLabel(context, "输入六位十六进制色值，留空恢复默认颜色。")
                    : SettingsCatalog.displayLabel(context, NavigationAppearance.COLOR_HELP);
            show(SettingsCatalog.displayLabel(context, option.title()), hint, container(input), () -> {
                String color = NavigationAppearance.normalizeColor(input.getText().toString());
                if (color == null) { input.setError(text(R.string.native_invalid_hex, "请输入六位十六进制色值。")); return; }
                clear();
                save.accept(color);
            });
        } catch (ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    void waveBands(MediaWaveBands bands, Consumer<String> save) {
        clear();
        try {
            LinearLayout fields = container();
            TextView invalid = new TextView(context);
            invalid.setText(LocalizedText.fromModule(context, R.string.wave_bands_invalid, SettingsCatalog.WAVE_BANDS_ERROR));
            invalid.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            invalid.setVisibility(View.GONE);
            fields.addView(invalid);
            WaveBandAxisView axis = new WaveBandAxisView(context);
            axis.setBands(bands);
            fields.addView(axis, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            EditText[] boundaries = new EditText[bands.count() + 1];
            float density = context.getResources().getDisplayMetrics().density;
            for (int i = 0; i < boundaries.length; i++) {
                EditText boundary = input(InputType.TYPE_CLASS_NUMBER);
                boundary.setId(View.generateViewId());
                boundary.setSelectAllOnFocus(true);
                boundary.setText(Integer.toString(bands.edgeHz(i)));
                boundaries[i] = boundary;

                TextView label = new TextView(context);
                label.setText(SettingsCatalog.waveBandEdgeTitle(context, i, bands.count()));
                label.setLabelFor(boundary.getId());
                LinearLayout row = new LinearLayout(context);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(boundary, new LinearLayout.LayoutParams(Math.round(112 * density), ViewGroup.LayoutParams.WRAP_CONTENT));
                fields.addView(row);
            }
            boolean[] updatingFields = {false};
            TextWatcher draftWatcher = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable text) {
                    if (updatingFields[0]) return;
                    MediaWaveBands entered = readWaveBands(boundaries);
                    axis.setEnabled(entered != null);
                    if (entered != null) {
                        axis.setBands(entered);
                        invalid.setVisibility(View.GONE);
                    }
                }
            };
            for (EditText boundary : boundaries) boundary.addTextChangedListener(draftWatcher);
            axis.setOnBandsChanged(edited -> {
                // A drag replaces a valid draft. Update all of its fields before revalidating.
                updatingFields[0] = true;
                try {
                    for (int i = 0; i < boundaries.length; i++) {
                        EditText boundary = boundaries[i];
                        String value = Integer.toString(edited.edgeHz(i));
                        if (!value.contentEquals(boundary.getText())) boundary.setText(value);
                    }
                } finally {
                    updatingFields[0] = false;
                }
            });
            ScrollView scroll = new ScrollView(context);
            scroll.addView(fields);
            String title = LocalizedText.fromModule(context, R.string.wave_bands_title, SettingsCatalog.WAVE_BANDS_TITLE);
            String summary = LocalizedText.fromModule(context, R.string.wave_bands_help, SettingsCatalog.WAVE_BANDS_HELP);
            show(title, summary, scroll, () -> {
                MediaWaveBands entered = readWaveBands(boundaries);
                if (entered == null) {
                    invalid.setVisibility(View.VISIBLE);
                    scroll.smoothScrollTo(0, 0);
                    return;
                }
                clear();
                save.accept(entered.encode());
            }, () -> {
                clear();
                save.accept(MediaWaveBands.DEFAULTS.expandedTo(bands.count()).encode());
            });
        } catch (ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    private static MediaWaveBands readWaveBands(EditText[] boundaries) {
        StringJoiner encoded = new StringJoiner(",");
        for (EditText boundary : boundaries) encoded.add(boundary.getText());
        return MediaWaveBands.parse(encoded.toString());
    }
    void pin(int slot,String action,BiConsumer<String,String> save) {
        clear();
        try {
            int type=InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD;
            EditText pin=input(type),confirmation=input(type);
            pin.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
            confirmation.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
            pin.setHint(text(R.string.sim_pin_label, "SIM PIN（4–8 位数字）")); confirmation.setHint(text(R.string.sim_pin_confirm_label, "再次输入 PIN"));
            pin.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
            confirmation.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
            String title = LocalizedText.fromModule(context, R.string.sim_pin_dialog_title, "卡槽 %1$d · %2$s", slot + 1, action);
            show(title,text(R.string.native_sim_pin_prompt, "请输入此 SIM 卡当前使用的 PIN。"),container(pin,confirmation),()-> {
                String first=pin.getText().toString(),second=confirmation.getText().toString();
                if(!first.matches("[0-9]{4,8}")) { pin.setError(text(R.string.native_sim_pin_length, "请输入 4–8 位数字")); return; }
                if(!first.equals(second)) { confirmation.setError(text(R.string.native_sim_pins_differ, "两次输入不一致")); return; }
                clear(); save.accept(first,second);
            }, null, true);
        } catch(ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    void confirm(String title,String message,Runnable action) {
        clear();
        try { show(title,message,null,()-> { clear(); action.run(); }); }
        catch(ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    void choice(String title,CharSequence[] labels,int checked,IntConsumer selected) {
        clear();
        try {
            Object builder=host.create("com.coui.appcompat.dialog.COUIAlertDialogBuilder",context);
            host.call(builder,"setTitle",title);
            Context themed=(Context)host.call(builder,"getContext");
            host.call(builder,"setSingleChoiceItems",choiceAdapter(themed,labels),checked,(DialogInterface.OnClickListener)(dialog,which)->{
                clear();selected.accept(which);
            });
            host.call(builder,"setNegativeButton",text(R.string.cancel, "取消"),(DialogInterface.OnClickListener)(dialog,which)->clear());
            Dialog dialog=(Dialog)host.call(builder,"create");active=dialog;dialog.show();
        } catch(ReflectiveOperationException | RuntimeException failure) {failed();}
    }
    void iconOrder(dev.howard.colorosenhance.icons.IconOrder value,List<String> slots,Consumer<String> save){
        clear();
        try{
            var editor=new dev.howard.colorosenhance.icons.IconOrderEditor(context,value,slots);
            show(text(R.string.native_icon_order, "状态栏图标排序"),null,editor,()->{String encoded=editor.encodedValue();clear();save.accept(encoded);});
        }catch(ReflectiveOperationException|RuntimeException failure){failed();}
    }
    void notificationRules(dev.howard.colorosenhance.notifications.NotificationCloudRules value, Consumer<String> save) {
        clear();
        try {
            Object builder = host.create("com.coui.appcompat.dialog.COUIAlertDialogBuilder", context);
            Context themed = (Context) host.call(builder, "getContext");
            var editor = new dev.howard.colorosenhance.notifications.NotificationAppPicker(themed, value);
            String title = value.denylist() ? text(R.string.native_choose_denied_apps, "选择黑名单应用") : text(R.string.native_choose_allowed_apps, "选择白名单应用");
            show(title, null, editor, () -> saveNotificationRules(editor::encodedValue, save));
        } catch (ReflectiveOperationException | RuntimeException failure) { failed(); }
    }
    private void saveNotificationRules(Supplier<String> encode, Consumer<String> save) {
        try { String encoded = encode.get(); clear(); save.accept(encoded); }
        catch (IllegalArgumentException tooMany) { error.accept(text(R.string.native_too_many_app_rules, "规则过多，请减少所选应用或渠道例外后重试")); }
    }
    @android.annotation.SuppressLint("DiscouragedApi") // Use the host firmware's COUI palette and list style.
    private ListAdapter choiceAdapter(Context themed,CharSequence[] labels) {
        var resources=themed.getResources();
        int style=resources.getIdentifier("alertDialogStyle","attr","com.android.settings");
        int item=resources.getIdentifier("singleChoiceItemLayout","attr","com.android.settings");
        int layout=android.R.layout.simple_list_item_single_choice;
        if(style!=0 && item!=0) {
            TypedArray attributes=themed.obtainStyledAttributes(null,new int[]{item},style,0);
            try {layout=attributes.getResourceId(0,layout);} finally {attributes.recycle();}
        }
        int color=resources.getIdentifier("coui_bottom_alert_dialog_button_text_color_selector","color","com.android.settings");
        ColorStateList colors;
        if(color!=0) colors=themed.getColorStateList(color);
        else {
            TypedArray attributes=themed.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
            try {colors=attributes.getColorStateList(0);} finally {attributes.recycle();}
        }
        ColorStateList textColors=colors;
        return new ArrayAdapter<CharSequence>(themed,layout,android.R.id.text1,labels) {
            @Override public View getView(int position,View recycled,ViewGroup parent) {
                View row=super.getView(position,recycled,parent);
                TextView text=row.findViewById(android.R.id.text1);
                if(textColors!=null) text.setTextColor(textColors);
                return row;
            }
        };
    }
    private EditText input(int inputType) throws ReflectiveOperationException {
        EditText input=(EditText)host.create("com.coui.appcompat.edittext.COUIEditText",context);
        input.setInputType(inputType); input.setSingleLine(true);
        input.setSaveEnabled(false); input.setSaveFromParentEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        inputs.add(input); return input;
    }
    private LinearLayout container(EditText... fields) {
        LinearLayout box=new LinearLayout(context); box.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(24*context.getResources().getDisplayMetrics().density);
        box.setPadding(padding,0,padding,padding/2); box.setSaveEnabled(false);
        box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        for(EditText input:fields) box.addView(input,new LinearLayout.LayoutParams(-1,-2));
        return box;
    }
    private void show(String title,String message,View view,Runnable positive) throws ReflectiveOperationException {
        show(title, message, view, positive, null);
    }
    private void show(String title,String message,View view,Runnable positive,Runnable reset) throws ReflectiveOperationException {
        show(title, message, view, positive, reset, false);
    }
    private void show(String title,String message,View view,Runnable positive,Runnable reset,boolean secure) throws ReflectiveOperationException {
        Object builder=host.create("com.coui.appcompat.dialog.COUIAlertDialogBuilder",context);
        host.call(builder,"setTitle",title); host.call(builder,"setMessage",message);
        if(view!=null) host.call(builder,"setView",view);
        host.call(builder,"setNegativeButton",text(R.string.cancel, "取消"),(DialogInterface.OnClickListener)(dialog,which)->clear());
        host.call(builder,"setPositiveButton",text(R.string.settings_confirm, "确定"),(DialogInterface.OnClickListener)(dialog,which)->{});
        if(reset!=null)host.call(builder,"setNeutralButton",text(R.string.restore_defaults, "恢复默认"),(DialogInterface.OnClickListener)(dialog,which)->{});
        Dialog dialog=(Dialog)host.call(builder,"create"); active=dialog;
        if (secure) {
            var window = dialog.getWindow();
            if (window == null) throw new IllegalStateException("Missing PIN dialog window");
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        dialog.setOnDismissListener(ignored->{ if(active==dialog) { active=null; clearText(); } });
        dialog.show();
        Button button=(Button)host.call(dialog,"getButton",DialogInterface.BUTTON_POSITIVE);
        button.setOnClickListener(ignored->positive.run());
        if(reset!=null) {
            Button restore=(Button)host.call(dialog,"getButton",DialogInterface.BUTTON_NEUTRAL);
            restore.setOnClickListener(ignored->reset.run());
        }
    }
    void clear() {
        Dialog old=active; active=null; clearText();
        if(old!=null) old.dismiss();
    }
    private void clearText() { for(EditText input:inputs) input.setText(""); inputs.clear(); }
    private String text(int resource, String fallback) {
        return LocalizedText.fromModule(context, resource, fallback);
    }

    private void failed() { clear(); error.accept(text(R.string.native_dialog_unavailable, "无法打开编辑窗口，请使用独立应用。 ")); }
    static String format(int value,int divisor) {
        return BigDecimal.valueOf(value).divide(BigDecimal.valueOf(divisor)).stripTrailingZeros().toPlainString();
    }
}
