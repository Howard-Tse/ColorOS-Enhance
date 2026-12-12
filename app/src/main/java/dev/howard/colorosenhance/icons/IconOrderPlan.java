package dev.howard.colorosenhance.icons;

import java.util.*;

/** Physical left-to-right placement; native holder indices and subscription order never change. */
final class IconOrderPlan {
    /** Widths include the right gap. Only the automatic left inset may yield at the capsule edge. */
    record NetworkFit(float fullMin, float single, float singleMin) {}
    record Cell(int id,String slot,float width,boolean shadeOnly,float glyphEnd, NetworkFit network) {
        Cell(int id,String slot,float width,boolean shadeOnly,float glyphEnd) {
            this(id,slot,width,shadeOnly,glyphEnd,null);
        }
        Cell(int id, String slot, float width, boolean shadeOnly) { this(id, slot, width, shadeOnly, width); }
    }
    record Bounds(float leftStart,float leftEnd,float rightStart,float rightEnd){}
    record Position(float left,float compactDx,boolean onLeft,boolean single) {
        Position(float left,float compactDx,boolean onLeft) { this(left,compactDx,onLeft,false); }
    }
    static Map<Integer,Position> create(IconOrder saved,List<Cell> cells,Bounds bounds){
        if(!finite(bounds.leftStart,bounds.leftEnd,bounds.rightStart,bounds.rightEnd)
                ||bounds.leftEnd<bounds.leftStart ||bounds.rightEnd<bounds.rightStart)return Map.of();
        IconOrder order=saved.withAvailable(cells.stream().map(Cell::slot).toList());
        Map<Integer,Position> result=new HashMap<>();
        place(order.left(),cells,bounds.leftStart,bounds.leftEnd,true,result);
        place(order.right(),cells,bounds.rightStart,bounds.rightEnd,false,result);
        return Map.copyOf(result);
    }
    static float place(List<String> slots,List<Cell> cells,float start,float end,boolean left,Map<Integer,Position> out){
        List<Cell> sorted=new ArrayList<>();
        for(String slot:slots)for(Cell cell:cells)if(slot.equals(cell.slot)&&Float.isFinite(cell.width)&&cell.width>0)sorted.add(cell);
        float cursor=left?start:end,occupied=0;
        boolean overflow=false;
        for(int i=0;i<sorted.size();i++){
            Cell cell=sorted.get(left?i:sorted.size()-1-i);
            float x=left?cursor:cursor-cell.width;
            float width = cell.width;
            boolean single = false;
            if (!left && !overflow && !cell.shadeOnly && cell.network != null) {
                float room = end - start - occupied;
                if (width > room + .01f && cell.network.fullMin <= room + .01f) {
                    width = room;
                } else if (width > room + .01f && cell.network.singleMin <= room + .01f) {
                    single = true;
                    width = Math.min(room, cell.network.single);
                }
            }
            float reserved=cell.shadeOnly?0:width;
            if(!cell.shadeOnly && (overflow || occupied+reserved>end-start+.01f)) {
                // Keep the configured order even when a later icon is narrower.
                overflow=true;
                continue;
            }
            // Keep the measured host anchored to its right edge. Only its painted
            // content changes, so a moving capsule never triggers remeasurement.
            out.put(cell.id,new Position(x,0,left,single));cursor+=left?width:-width;
            occupied+=reserved;
        }
        float removed=0;
        for(int i=0;i<sorted.size();i++){
            Cell cell=sorted.get(left?i:sorted.size()-1-i);Position position=out.get(cell.id);
            if(position==null)continue;
            if (removed != 0) out.put(cell.id,new Position(position.left,left?-removed:removed,left,position.single));
            if(cell.shadeOnly)removed+=cell.width;
        }
        return occupied;
    }
    private static boolean finite(float... values){for(float value:values)if(!Float.isFinite(value))return false;return true;}
}
