package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.IdentityHashMap;

/** Adapter children stay bound. The directional filter owns only visibility and accessibility. */
final class FreeTileVisibility {
    private record Original(int visibility,int accessibility) {
        Original(View view) { this(view.getVisibility(),view.getImportantForAccessibility()); }
        void restore(View view) {
            if (view.getVisibility()==View.INVISIBLE) view.setVisibility(visibility);
            if (view.getImportantForAccessibility()==View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                view.setImportantForAccessibility(accessibility);
        }
    }
    private final IdentityHashMap<View,Original> masked=new IdentityHashMap<>();

    void sync(FreeTileGrid grid) {
        if (grid.hidden.isEmpty()) { clear(); return; }
        var next=new IdentityHashMap<View,Boolean>();
        for (String id:grid.hidden.keySet()) {
            var item=grid.items.get(grid.indexOf(id));
            var view=item.view();
            if (view.getParent()!=item.owner()) continue;
            next.put(view,true);
            masked.computeIfAbsent(view,Original::new);
            if (view.getVisibility()==View.VISIBLE) view.setVisibility(View.INVISIBLE);
            if (view.getImportantForAccessibility()!=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        masked.entrySet().removeIf(entry->{
            if (next.containsKey(entry.getKey())) return false;
            entry.getValue().restore(entry.getKey());
            return true;
        });
    }

    void clear() {
        masked.forEach((view,original)->original.restore(view));
        masked.clear();
    }

    static String label(FreeTileGrid grid,int index) {
        String id=grid.original.get(index).id();
        if (id.equals(grid.sliderId)) return "亮度与音量";
        if (grid.card!=null && grid.card.index()==index) return "媒体控件";
        String label=label(grid.items.get(index).view());
        return label==null?dev.howard.colorosenhance.LocalizedText.fromModule(grid.items.get(index).view().getContext(),
                dev.howard.colorosenhance.R.string.tile_number, "磁贴 %1$d", index+1):label;
    }

    private static String label(View view) {
        if (view instanceof TextView text && text.length()>0) return text.getText().toString();
        if (view instanceof ViewGroup children) {
            for (int i=0;i<children.getChildCount();i++) {
                String label=label(children.getChildAt(i));
                if (label!=null) return label;
            }
        }
        var description=view.getContentDescription();
        return description==null || description.length()==0?null:description.toString();
    }
}
