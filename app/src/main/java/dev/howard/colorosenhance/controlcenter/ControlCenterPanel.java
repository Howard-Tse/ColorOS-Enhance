package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

/** Height lease only: native parent, LayoutParams identity and attach lifecycle stay intact. */
final class ControlCenterPanel {
    private final View view;
    private boolean owned;
    private int baseline,applied;
    ControlCenterPanel(View view){this.view=view;}
    private static int available(View root){
        WindowInsets insets=root.getRootWindowInsets();
        int bottom=insets==null?0:insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout()).bottom;
        return root.getHeight()-Math.max(root.getPaddingBottom(),bottom);
    }
    // A named grid has its own row boundaries. Neither the original lower
    // pager's top nor the number of extra pages determines its end.
    int gridRange(View root,int end){
        return end<=0 ? 0 : Math.max(0,view.getTop()+end-available(root));
    }
    // Keep the full layout height for the native pager and footer. The hidden
    // page indicator and the rest of the empty footer need no scroll travel.
    int scrollRange(View root,ViewGroup tiles,int rows,int cell,int extra,boolean wide){
        if(wide || extra==0 || view.getParent()!=root || tiles.getParent()!=view
                || tiles.getHeight()<=0 || tiles.getTop()<=0)return extra;
        // Use layout coordinates, independent of scroll, panel springs and rebound.
        long gridEnd=tiles.getPaddingTop()+(long)rows*cell;
        long overflow=view.getTop()+tiles.getTop()+gridEnd-available(root);
        if(overflow>0 && overflow<cell && lastRowFits(tiles,gridEnd,overflow))return 0;
        return (int)Math.max(0,Math.min(extra,overflow));
    }
    // The pager lays out whole cells. Inside each cell the native tile is
    // top-aligned and its optional label can be INVISIBLE but still full-size.
    private static boolean lastRowFits(ViewGroup tiles,long gridEnd,long overflow){
        boolean found=false;
        for(int i=0;i<tiles.getChildCount();i++){
            View item=tiles.getChildAt(i);
            if(item.getBottom()<gridEnd)continue;
            if(item.getBottom()!=gridEnd || !contentFits(item,item.getHeight()-overflow))return false;
            found=true;
        }
        return found;
    }
    static boolean contentFits(View item,long available){
        if(!(item instanceof ViewGroup frame))return false;
        int bottom=0;
        for(int j=0;j<frame.getChildCount();j++){
            View part=frame.getChildAt(j);
            if(part.getVisibility()==View.VISIBLE && part.getHeight()>0)
                bottom=Math.max(bottom,part.getBottom());
        }
        return bottom>0 && bottom<=available;
    }
    boolean matches(int height){return owned && view.getLayoutParams().height==applied && applied==height;}
    void resize(int height){
        ViewGroup.LayoutParams params=view.getLayoutParams();
        if(!owned || params.height!=applied)baseline=params.height;
        applied=height;owned=true;
        if(params.height!=height){params.height=height;view.requestLayout();}
    }
    void restore(){
        if(owned && view.getLayoutParams().height==applied){view.getLayoutParams().height=baseline;view.requestLayout();}
        owned=false;
    }
}
