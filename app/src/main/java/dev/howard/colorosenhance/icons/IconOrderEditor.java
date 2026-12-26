package dev.howard.colorosenhance.icons;

import android.content.Context;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsCatalog;
import android.content.ClipData;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.DragEvent;
import android.view.View;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;

/** Framework-only editor: uses the caller's Material or COUI dialog theme in both hosts. */
@android.annotation.SuppressLint({"ViewConstructor","SetTextI18n"}) // Programmatic editor with required state; shared Chinese labels also run inside Settings' resource context.
public final class IconOrderEditor extends LinearLayout {
    public static final String HELP="长按拖动图标可调整顺序。通知图标仅可在左侧排序，时钟和电池位置固定。";
    private static final int UP=View.generateViewId(),DOWN=View.generateViewId(),OTHER=View.generateViewId();
    private final Set<String> available;
    private final IconOrder defaults;
    private final LinearLayout left,right;
    private IconOrder value;
    private boolean restored;
    private final String dragToken=UUID.randomUUID().toString();
    public IconOrderEditor(Context context,IconOrder current,List<String> slots){
        super(context);available=Set.copyOf(slots);
        defaults=IconOrder.EMPTY.forEditor(slots);
        value=current.forEditor(slots);
        setOrientation(VERTICAL);setPadding(dp(16),dp(8),dp(16),dp(4));
        TextView hint=new TextView(context);hint.setText(SettingsCatalog.displayLabel(context, HELP));hint.setTextSize(14);hint.setPadding(0,0,0,dp(12));addView(hint);
        LinearLayout columns=new LinearLayout(context);columns.setOrientation(HORIZONTAL);
        addView(columns,new LayoutParams(-1,0,1));
        left=column(columns,SettingsCatalog.displayLabel(context, "左侧"),true);right=column(columns,SettingsCatalog.displayLabel(context, "右侧"),false);
        Button reset=new Button(context);reset.setText(SettingsCatalog.displayLabel(context, "恢复原厂顺序"));reset.setOnClickListener(v->{value=defaults;restored=true;render();});
        addView(reset,new LayoutParams(-1,-2));render();
    }
    public IconOrder value(){return value;}
    public String encodedValue(){return restored?"":value.encode();}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        // A long-clickable row owns DOWN, so a listener on ScrollView itself never sees it.
        // Reserve the gesture here before COUI's outer dialog scroller can intercept MOVE.
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        try{return super.dispatchTouchEvent(event);}
        finally{if((action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);}
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int desired=Math.min(dp(520),Math.round(getResources().getDisplayMetrics().heightPixels*.62f));
        int limit=MeasureSpec.getMode(heightSpec)==MeasureSpec.UNSPECIFIED?desired:MeasureSpec.getSize(heightSpec);
        super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(Math.min(desired,limit),MeasureSpec.EXACTLY));
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(LinearLayout columns,String title,boolean toLeft){
        LinearLayout column=new LinearLayout(getContext());column.setOrientation(VERTICAL);
        LayoutParams space=new LayoutParams(0,-1,1);space.setMargins(dp(3),0,dp(3),0);columns.addView(column,space);
        TextView heading=new TextView(getContext());heading.setText(title+SettingsCatalog.displayLabel(getContext(), " · 从左到右"));heading.setTextSize(15);heading.setPadding(dp(8),dp(8),dp(8),dp(8));column.addView(heading);
        ScrollView scroll=new ScrollView(getContext());scroll.setFillViewport(true);column.addView(scroll,new LayoutParams(-1,0,1));
        LinearLayout list=new LinearLayout(getContext());list.setOrientation(VERTICAL);list.setMinimumHeight(dp(96));scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        scroll.setOnDragListener((v,event)->{
            boolean ours=event.getLocalState() instanceof Drag drag && drag.token.equals(dragToken)
                    && IconOrder.canMove(drag.slot,toLeft);
            if(!ours)return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_ENTERED -> scroll.setBackgroundColor(0x182080ff);
                case DragEvent.ACTION_DRAG_LOCATION -> {
                    if(event.getY()<dp(48))scroll.smoothScrollBy(0,-dp(20));
                    else if(event.getY()>scroll.getHeight()-dp(48))scroll.smoothScrollBy(0,dp(20));
                }
                case DragEvent.ACTION_DROP -> {
                    Drag drag=(Drag)event.getLocalState();
                    int index=dropIndex(list,event.getY()+scroll.getScrollY(),drag.slot);
                    move(drag.slot,toLeft,index);scroll.setBackgroundColor(Color.TRANSPARENT);
                }
                case DragEvent.ACTION_DRAG_EXITED,DragEvent.ACTION_DRAG_ENDED -> scroll.setBackgroundColor(Color.TRANSPARENT);
                default -> { }
            }
            return true;
        });
        return list;
    }
    private record Drag(String token,String slot){}
    private int dropIndex(LinearLayout list,float y,String moving){
        int index=0;
        for(int i=0;i<list.getChildCount();i++){
            View row=list.getChildAt(i);if(Objects.equals(row.getTag(),moving))continue;
            if(y<row.getTop()+row.getHeight()/2f)break;index++;
        }
        return index;
    }
    private boolean move(String slot,boolean onLeft,int index){
        IconOrder next=value.moveVisible(slot,onLeft,index,available);
        if(next.equals(value))return false;
        value=next;restored=false;render();return true;
    }
    private void render(){render(left,value.editorRows(true,available),true);render(right,value.editorRows(false,available),false);}
    private void render(LinearLayout list,List<String> slots,boolean onLeft){
        list.removeAllViews();
        for(int index=0;index<slots.size();index++){
            String slot=slots.get(index);
            int position=index;
            boolean sortable=IconOrder.sortable(slot);
            TextView row=new TextView(getContext());row.setText(sortable?"☰  "+StatusIconCatalog.label(getContext(), slot):
                    LocalizedText.fromModule(getContext(), R.string.icon_display_fixed, "%1$s（固定）",
                            StatusIconCatalog.label(getContext(), slot)));row.setTextSize(14);
            row.setTag(slot);row.setPadding(dp(10),dp(14),dp(8),dp(14));row.setMinHeight(dp(54));row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            GradientDrawable background=new GradientDrawable();background.setCornerRadius(dp(12));background.setColor(0x10808080);row.setBackground(background);
            LayoutParams params=new LayoutParams(-1,-2);params.bottomMargin=dp(6);list.addView(row,params);
            if(!sortable)continue;
            row.setOnLongClickListener(v->v.startDragAndDrop(ClipData.newPlainText("icon-order",""),new View.DragShadowBuilder(v),new Drag(dragToken,slot),0));
            row.setFocusable(true);row.setContentDescription(LocalizedText.fromModule(getContext(), R.string.icon_display_reorder, "%1$s，%2$s，长按拖动排序",
                    StatusIconCatalog.label(getContext(), slot), SettingsCatalog.displayLabel(getContext(), onLeft ? "左侧" : "右侧")));
            row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    if(position>(onLeft?1:0))info.addAction(new AccessibilityNodeInfo.AccessibilityAction(UP,SettingsCatalog.displayLabel(getContext(), "向前移动")));
                    if(position<slots.size()-(onLeft?1:2))info.addAction(new AccessibilityNodeInfo.AccessibilityAction(DOWN,SettingsCatalog.displayLabel(getContext(), "向后移动")));
                    if(IconOrder.canMove(slot,!onLeft))info.addAction(new AccessibilityNodeInfo.AccessibilityAction(OTHER,onLeft?SettingsCatalog.displayLabel(getContext(), "移到右侧"):SettingsCatalog.displayLabel(getContext(), "移到左侧")));
                }
                @Override public boolean performAccessibilityAction(View host,int action,android.os.Bundle args){
                    if(action==UP || action==DOWN)return move(slot,onLeft,position+(action==UP?-1:1));
                    if(action==OTHER)return move(slot,!onLeft,0);
                    return super.performAccessibilityAction(host,action,args);
                }
            });
        }
    }
}
