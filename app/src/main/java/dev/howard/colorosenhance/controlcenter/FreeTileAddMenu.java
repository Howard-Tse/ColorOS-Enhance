package dev.howard.colorosenhance.controlcenter;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/** Module-only choices stay out of the system's adapter and the system settings database. */
final class FreeTileAddMenu {
    private final View root;
    private PopupWindow popup;

    FreeTileAddMenu(View root) { this.root=root; }

    private int dp(float amount) { return Math.round(amount*root.getResources().getDisplayMetrics().density); }
    private GradientDrawable surface(int color,float radius) {
        var bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    boolean show(Runnable system,Runnable group,Runnable sliders,boolean horizontal,boolean hasPair) {
        if (popup!=null) return true;
        if (!root.isAttachedToWindow()) return false;
        var content=new LinearLayout(root.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16),dp(6),dp(16),dp(16));
        content.setBackground(surface(0xfa25262c,26));
        var title=new TextView(root.getContext());
        title.setText(dev.howard.colorosenhance.SettingsCatalog.displayLabel(root.getContext(), "添加磁贴"));
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0,dp(15),0,dp(12));
        content.addView(title);
        choice(content,"系统磁贴","普通磁贴、媒体控件和其他大卡",system);
        if (group!=null) choice(content,"组合磁贴  ·  2×2","在一张卡片中排列三个快捷开关",group);
        if (sliders!=null) choice(content,horizontal?"纵向亮度与音量  ·  2×2":"横向亮度与音量  ·  2×2",
                hasPair?"在原位置切换方向，编辑时也可轻点卡片":"选择系统亮度与音量卡，横向排列两条滑条",sliders);
        popup=new PopupWindow(content,Math.min(root.getWidth()-dp(32),dp(392)),ViewGroup.LayoutParams.WRAP_CONTENT,true);
        popup.setBackgroundDrawable(surface(Color.TRANSPARENT,0));
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(10));
        popup.setOnDismissListener(()->popup=null);
        try {
            popup.showAtLocation(root,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(44));
            return true;
        } catch (WindowManager.BadTokenException | IllegalStateException | SecurityException unavailable) {
            popup=null;
            return false;
        }
    }

    private void choice(LinearLayout parent,String name,String description,Runnable action) {
        var row=new LinearLayout(root.getContext());
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18),dp(12),dp(18),dp(12));
        row.setBackground(surface(0x19ffffff,17));
        row.setFocusable(true);
        row.setOnClickListener(v->{close();root.post(action);});
        for (int i=0;i<2;i++) {
            var text=new TextView(root.getContext());
            text.setText(dev.howard.colorosenhance.SettingsCatalog.displayLabel(root.getContext(), i==0?name:description));
            text.setTextSize(i==0?16:13);
            text.setTextColor(i==0?Color.WHITE:0xbcffffff);
            row.addView(text);
        }
        var params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin=dp(7);
        parent.addView(row,params);
    }

    void close() { if (popup!=null) popup.dismiss(); }
}
