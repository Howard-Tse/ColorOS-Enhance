package dev.lsposed.fluidcloud;

/** The notification centre is page zero. A preview is a neighbour, never a pinned shortcut. */
final class NotificationFolderWindow {
    private int count, rows, first, original, direction;
    private boolean stepped;

    void bind(int count,int rows,int page) {
        if (rows<1 || rows>count || page<0 || page>=count) throw new IllegalArgumentException();
        this.count=count;
        this.rows=rows;
        show(page);
    }
    int first() { return first; }
    int last() { return first+rows-1; }
    int page(int slot) { return Math.max(first,Math.min(last(),first+slot)); }
    void show(int page) {
        first=Math.max(0,Math.min(count-rows,Math.max(page-rows+1,Math.min(first,page))));
    }
    boolean more(int dir) { return dir<0 ? first>0 : dir>0 && last()+1<count; }
    void begin() { original=first; direction=0; stepped=false; }
    void cancel() { first=original; direction=0; stepped=false; }
    int direction() { return direction; }
    boolean point(int dir) {
        if (!more(dir)) dir=0;
        if (dir==direction) return false;
        direction=dir;
        stepped=false;
        return true;
    }
    int advance() {
        if (!more(direction)) return -1;
        first+=direction;
        stepped=true;
        return direction<0 ? first : last();
    }
    int lift(boolean onNeighbour) {
        return onNeighbour && !stepped ? advance() : -1;
    }
}
