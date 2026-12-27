package dev.howard.colorosenhance.notifications;

import dev.howard.colorosenhance.SettingsCatalog;

import android.content.Context;
import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;

public final class NotificationAppPicker extends LinearLayout {
    private final NotificationCloudRules original;
    private final Set<String> selected;
    private final Set<String> savedSelection;
    private final Map<String, String> apps = new LinkedHashMap<>();
    private final android.widget.ListView rows;
    private final java.util.List<String> visible = new java.util.ArrayList<>();
    private final android.widget.BaseAdapter adapter;
    private final EditText search;
    private final ProgressBar progress;
    private final TextView empty;
    private final LinearLayout appList;
    private final int textColor;
    private boolean loaded;
    private int loadGeneration;
    public NotificationAppPicker(Context context, NotificationCloudRules rules) {
        super(context); original = rules;
        savedSelection = rules.denylist() ? rules.denied() : rules.allowed();
        selected = new LinkedHashSet<>(savedSelection);
        textColor = textColor(context);
        setOrientation(VERTICAL); int padding = Math.round(12 * getResources().getDisplayMetrics().density); setPadding(padding, padding, padding, padding);
        appList = new LinearLayout(context);
        appList.setOrientation(VERTICAL);
        addView(appList, new LayoutParams(-1, -2));
        search = new EditText(context); search.setSingleLine(true); search.setHint(SettingsCatalog.displayLabel(context, "搜索应用名称或包名"));
        search.setTextColor(textColor); search.setHintTextColor(0x99000000 | (textColor & 0x00ffffff)); appList.addView(search);
        FrameLayout listArea = new FrameLayout(context);
        float available = getResources().getConfiguration().screenHeightDp * .52f;
        int listHeight = Math.round(Math.min(available, 372f) * getResources().getDisplayMetrics().density);
        appList.addView(listArea, new LayoutParams(-1, listHeight));
        progress = new ProgressBar(context);
        listArea.addView(progress, new FrameLayout.LayoutParams(padding * 3, padding * 3, android.view.Gravity.CENTER));
        empty = new TextView(context);
        empty.setTextColor(textColor);
        empty.setVisibility(GONE);
        rows = new android.widget.ListView(context);
        adapter = new android.widget.BaseAdapter() {
            public int getCount() { return visible.size(); }
            public Object getItem(int position) { return visible.get(position); }
            public long getItemId(int position) { return visible.get(position).hashCode(); }
            @Override public android.view.View getView(int position, android.view.View recycled, android.view.ViewGroup parent) {
                String pkg = visible.get(position);
                TextView label = recycled instanceof CheckBox existing ? existing : new CheckBox(context);
                label.setText(apps.get(pkg)); label.setTextSize(14); label.setTextColor(textColor);
                label.setGravity(android.view.Gravity.CENTER_VERTICAL);
                label.setMinHeight(Math.round(52 * getResources().getDisplayMetrics().density));
                CheckBox box = (CheckBox) label;
                box.setOnCheckedChangeListener(null);
                box.setChecked(selected.contains(pkg));
                box.setOnCheckedChangeListener((ignored, checked) -> { if (checked) selected.add(pkg); else selected.remove(pkg); });
                return box;
            }
        };
        rows.setAdapter(adapter);
        rows.setVisibility(GONE);
        listArea.addView(rows, new FrameLayout.LayoutParams(-1, -1));
        listArea.addView(empty, new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            public void onTextChanged(CharSequence s,int start,int before,int count) { render(s.toString()); }
            public void afterTextChanged(Editable value) { }
        });
    }
    static int textColor(Context context) {
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return dark ? 0xffeeeeee : 0xff202124;
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (loaded) return;
        int generation = ++loadGeneration;
        Context context = getContext().getApplicationContext();
        if (context == null) context = getContext();
        Context lookup = context;
        new Thread(() -> {
            var found = new java.util.TreeMap<String, String>(java.text.Collator.getInstance());
            boolean failed = false;
            try {
                var manager = lookup.getPackageManager();
                for (var item : manager.getInstalledApplications(0)) {
                    String pkg = item.packageName;
                    if (NotificationCloudRules.validPackage(pkg))
                        found.put(manager.getApplicationLabel(item) + " · " + pkg, pkg);
                }
            } catch (RuntimeException unavailable) { failed = true; }
            boolean queryFailed = failed;
            post(() -> {
                if (generation != loadGeneration || !isAttachedToWindow()) return;
                found.forEach((label, pkg) -> apps.put(pkg, label));
                for (String pkg : original.allowed()) apps.putIfAbsent(pkg, pkg);
                for (String pkg : original.denied()) apps.putIfAbsent(pkg, pkg);
                for (String key : original.overrides().keySet()) {
                    String pkg = key.split("/", 2)[0];
                    apps.putIfAbsent(pkg, pkg);
                }
                for (String pkg : original.appFloating().keySet()) apps.putIfAbsent(pkg, pkg);
                loaded = true;
                progress.setVisibility(GONE);
                rows.setVisibility(VISIBLE);
                if (queryFailed && apps.isEmpty()) empty.setText(SettingsCatalog.displayLabel(getContext(), "暂时无法读取应用列表，请检查系统的应用列表访问权限"));
                else empty.setText(SettingsCatalog.displayLabel(getContext(), "没有匹配的应用"));
                render(search.getText().toString());
            });
        }, "coloros-notification-apps").start();
    }
    @Override protected void onDetachedFromWindow() {
        loadGeneration++;
        super.onDetachedFromWindow();
    }
    private void render(String query) {
        visible.clear(); String filter = query.toLowerCase(java.util.Locale.ROOT);
        apps.forEach((pkg, label) -> {
            if (!label.toLowerCase(java.util.Locale.ROOT).contains(filter)) return;
            visible.add(pkg);
        });
        visible.sort(java.util.Comparator.comparing(pkg -> !savedSelection.contains(pkg)));
        adapter.notifyDataSetChanged();
        empty.setVisibility(loaded && visible.isEmpty() ? VISIBLE : GONE);
    }
    public String encodedValue() {
        return original.with(original.denylist() ? "denied" : "allowed", new JSONArray(selected.stream().sorted().toList())).encode();
    }
}
