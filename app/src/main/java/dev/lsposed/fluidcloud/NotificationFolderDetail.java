package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.LocalizedText;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.HashSet;

/** The classic card owns its background. The liquid label shares its contour with the column. */
@android.annotation.SuppressLint("ViewConstructor")
final class NotificationFolderDetail extends FrameLayout {
    private final TextView name, badge, counts;
    private final ImageView[] icons = new ImageView[3];
    private final String[] sources = new String[icons.length];
    private final HashSet<String> seen = new HashSet<>();
    private final View material;
    private final NotificationFolderSpring width=new NotificationFolderSpring(26,24);
    private float expanded;
    private int labelWidth;

    NotificationFolderDetail(Context context,boolean classic) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        material=classic ? NotificationFolderSurface.background(this,false) : null;
        name=label(classic?16:15);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        badge=label(13);
        counts=label(classic?13:12);
        for (int i=0;i<icons.length;i++) {
            icons[i]=new ImageView(context);
            icons[i].setVisibility(GONE);
            addView(icons[i],new LayoutParams(dp(21),dp(21)));
        }
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

    private TextView label(int sp) {
        TextView view=new TextView(getContext());
        view.setTextSize(sp);
        view.setSingleLine();
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextColor(NativeNotificationCollectionEntry.primaryText(getContext()));
        addView(view,new LayoutParams(-1,-1));
        return view;
    }

    void label(NotificationFolderIndex.Section section,int size) {
        name.setText(section==null ? NotificationFolderText.center(getContext()) : section.folder().displayName(getContext()));
        badge.setText(String.format(LocalizedText.locale(getContext()),"%d",section==null ? size : section.members().size()));
        labelWidth=Math.min(dp(150),Math.max(dp(100),
                Math.round(name.getPaint().measureText(name.getText().toString()))+dp(58)));
        if (getVisibility()!=VISIBLE || width.value()==0) width.reset(labelWidth);
        else width.aim(labelWidth);
    }

    void bind(NotificationFolderIndex.Section section,int size) {
        label(section,size);
        seen.clear();
        if (section==null) {
            hideFrom(0);
            counts.setText(LocalizedText.quantity(getContext(), R.plurals.folder_number, size, size + " 个收纳夹"));
            return;
        }
        int used=0;
        for (var item:section.members()) {
            String source=item.getUserId()+":"+item.getPackageName();
            if (!seen.add(source) || used>=icons.length) continue;
            try {
                if (!source.equals(sources[used])) {
                    icons[used].setImageDrawable(getContext().getPackageManager().getApplicationIcon(item.getPackageName()));
                    sources[used]=source;
                }
                icons[used++].setVisibility(VISIBLE);
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
        }
        hideFrom(used);
        counts.setText(LocalizedText.fromModule(getContext(), R.string.folder_counts, "%1$s · %2$s",
                NotificationFolderText.notifications(getContext(), section.members().size()),
                NotificationFolderText.count(getContext(), true, seen.size())));
    }

    private void hideFrom(int first) {
        for (int i=first;i<icons.length;i++) icons[i].setVisibility(GONE);
    }

    boolean expand(float amount,float dt,boolean animate) {
        if (!animate) width.reset(labelWidth);
        if (expanded==amount && !width.moving()) return false;
        expanded=amount;
        width.step(dt);
        position();
        return width.moving();
    }

    int surfaceWidth() { return Math.min(getWidth(),Math.round(width.value()+(getWidth()-width.value())*expanded)); }
    int surfaceHeight() { return Math.round(dp(38)+(getHeight()-dp(38))*expanded); }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) { position(); }

    // TextView computes its vertical offset and ellipsis from the measured size, not just layout().
    private static void line(TextView view,int left,int top,int right,int bottom) {
        int width=Math.max(0,right-left), height=bottom-top;
        if (view.getMeasuredWidth()!=width || view.getMeasuredHeight()!=height || view.isLayoutRequested()) {
            view.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
        view.layout(left,top,left+width,bottom);
    }

    private void position() {
        if (getWidth()==0 || getHeight()==0) return;
        if (material!=null) {
            int end=getWidth()-dp(16);
            material.layout(0,0,getWidth(),getHeight());
            for (int i=icons.length-1;i>=0;i--) {
                if (icons[i].getVisibility()!=VISIBLE) continue;
                int y=(getHeight()-dp(23))/2;
                icons[i].layout(end-dp(23),y,end,y+dp(23));
                end-=dp(26);
            }
            line(name,dp(16),dp(10),end,dp(40));
            line(counts,dp(16),dp(40),end,dp(66));
            counts.setAlpha(.85f);
            badge.setVisibility(GONE);
            return;
        }
        int w=surfaceWidth();
        int height=surfaceHeight();
        int y=(getHeight()-height)/2;
        int x=dp(12);
        int bh=Math.min(dp(30),height);
        int top=y+(height-bh)/2-Math.round(expanded*dp(19));
        int reserve=Math.round((1-expanded)*dp(32));
        line(name,x,top,w-x-reserve,top+bh);
        line(badge,w-dp(36),top,w-dp(4),top+bh);
        badge.setAlpha(Math.max(0,1-expanded*2));
        float alpha=Math.max(0,Math.min(1,(expanded-.56f)/.4f));
        line(counts,x,dp(32),w-x,dp(54));
        counts.setAlpha(.85f*alpha);
        for (int i=0;i<icons.length;i++) {
            int left=x+i*dp(24);
            icons[i].layout(left,dp(54),left+dp(21),dp(75));
            icons[i].setAlpha(alpha);
        }
    }
}
