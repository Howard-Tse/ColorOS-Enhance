package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.List;

/** Native personal slots are two physical columns wide. Choose a rectangle that
 * moves the fewest convertible icons, without changing the free grid coordinates. */
final class FreeTileRoom {
    record Slot(int column,int row,int width,int height,String movableSpec) {}
    static List<String> plan(List<Slot> slots,int width,int height,int occupied) {
        if (width<1 || width>2 || height<1 || height>2 || occupied<0) return null;
        List<String> best = null;
        for (int y=0; y+height<=4; y++) {
            next: for (int x=0; x+width<=2; x++) {
                var moves = new ArrayList<String>();
                for (var s : slots) {
                    if (s.column<0 || s.row<0 || s.width<1 || s.height<1
                            || s.column+s.width>2 || s.row+s.height>4) return null;
                    if (x>=s.column+s.width || s.column>=x+width || y>=s.row+s.height || s.row>=y+height) continue;
                    if (s.movableSpec==null || s.movableSpec.isEmpty()) continue next;
                    moves.add(s.movableSpec);
                }
                if (moves.isEmpty()) return List.of();
                if (occupied+moves.size()<=50 && (best==null || moves.size()<best.size())) best=List.copyOf(moves);
            }
        }
        return best;
    }
}
