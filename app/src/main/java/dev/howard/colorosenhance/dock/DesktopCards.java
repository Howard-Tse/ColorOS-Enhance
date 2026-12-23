package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;
import static dev.howard.colorosenhance.dock.DesktopGlassHooks.BASE;

/** A group has an outer label and a carousel. Draw only the visible child cards, in group coordinates. */
final class DesktopCards {
    private static final String CHILD = "pantanal.appplugin.groupcard.childcard.GroupChildCardView";
    private static final String FADE = "pantanal.appplugin.groupcard.widget.FadeBackgroundView";
    private static final String DELEGATE = "org.hapjs.card.sdk.CardDelegator";
    final Method dispatch;
    private final Class<?> group, title;
    private final Method radius, smooth, weight, getGroup;
    private final IdentityHashMap<ViewGroup, Card> cards = new IdentityHashMap<>();

    DesktopCards(ClassLoader loader) throws ReflectiveOperationException {
        group = Class.forName(BASE+"card.groupcard.GroupCardView", false, loader);
        title = Class.forName(BASE+"card.TitleCardView", false, loader);
        var manager = Class.forName(BASE+"util.SmoothRoundedManager", false, loader);
        radius = Class.forName(BASE+"card.LauncherCardView", false, loader).getMethod("getRadius");
        dispatch = group.getDeclaredMethod("dispatchDraw", Canvas.class);
        getGroup = group.getMethod("getGroupCard");
        weight = manager.getDeclaredMethod("mapWeight", float.class);
        smooth = manager.getDeclaredMethod("createSmoothPath", Path.class, RectF.class, float.class,
                float.class, Path.Direction.class);
        if (dispatch.getReturnType()!=void.class || radius.getReturnType()!=int.class ||
                smooth.getReturnType()!=void.class || weight.getReturnType()!=float.class ||
                !Modifier.isStatic(smooth.getModifiers()) || !Modifier.isStatic(weight.getModifiers()))
            throw new NoSuchMethodException("Card paths");
        weight.setAccessible(true);
        smooth.setAccessible(true);
    }

    static boolean iconSlot(int w, int h, int cardWidth) {
        int size = Math.round(cardWidth * .38f);
        return size > 3 && Math.abs(w-h) <= 2 && Math.abs(w-size) <= 3 && Math.abs(h-size) <= 3;
    }

    static boolean eligible(int items, int matching, int delegates, int squares, int slots) {
        return items==2 && matching==1 && delegates==1 && squares==2 && slots==4;
    }

    // Service 53687709702 advertises type 100281 for the small card in a group.
    // Standalone suggestion types 82/83 and wide cards use a different background contract.
    static boolean appIdentity(String identity) {
        if (identity == null || identity.length()>500 || !identity.startsWith("{")) return false;
        try { return new JSONObject(identity).optInt("cardType",-1)==100281; }
        catch (JSONException ignored) { return false; }
    }

    private boolean suggestion(ViewGroup host, int squares, int delegates, View body)
            throws ReflectiveOperationException {
        if (squares!=2 || delegates!=1 || body==null) return false;
        int slots = countSlots(body,body.getWidth(),0);
        if (slots!=4) return false;
        Object plugin = getGroup.invoke(host);
        if (plugin==null) return false;
        Method info = plugin.getClass().getMethod("getChildCardDataInfo",boolean.class);
        info.setAccessible(true);
        if (!(info.invoke(plugin,false) instanceof List<?> list) || list.size()!=2) return false;
        int matches = 0;
        for (Object item : list) {
            if (item==null) return false;
            Method getter = item.getClass().getMethod("getCardIdentity");
            getter.setAccessible(true);
            if (getter.invoke(item) instanceof String id && appIdentity(id)) matches++;
        }
        return eligible(list.size(),matches,delegates,squares,slots);
    }

    static int countSlots(View v, int width, int depth) {
        if (depth>15 || v.getVisibility()!=View.VISIBLE) return 0;
        if (iconSlot(v.getWidth(),v.getHeight(),width)) return 1;
        int count=0;
        if (v instanceof ViewGroup g) {
            // Each square cell holds the icon and sometimes an equally sized
            // badge layer. Only the cell can contribute a slot to the grid.
            boolean cell = g.getWidth() > 0 && g.getHeight() > 0
                    && g.getWidth() <= width / 2 && g.getHeight() <= width / 2;
            for (int i=0; i<g.getChildCount() && count<=4; i++) {
                count += countSlots(g.getChildAt(i),width,depth+1);
                if (cell && count>0) return 1;
            }
        }
        return count;
    }

    private DesktopRim outline(View group, Rect bounds, int r) throws ReflectiveOperationException {
        Path path = new Path();
        smooth.invoke(null,path,new RectF(bounds),(float)r,weight.invoke(null,3f),Path.Direction.CW);
        return new DesktopRim(group,bounds,r,DesktopContour.fromLauncher(path,bounds,r),WIDGET_RIM);
    }

    void discover(ViewGroup view) {
        if (view.getClass()==group || view.getClass()==title) cards.computeIfAbsent(view,Card::new).recheck=true;
    }

    void update(DesktopGlassHost owner, boolean outline, boolean lens) throws ReflectiveOperationException {
        for (var it=cards.values().iterator();it.hasNext();) {
            Card card=it.next();
            if (!card.host.isAttachedToWindow()) { card.release(); it.remove(); }
            else {
                float opacity = lens ? owner.coverage(card.host) : 0;
                if (opacity <= 0) card.dropLens();
                if (outline || opacity > 0) card.update(outline,opacity);
            }
        }
    }

    void draw(ViewGroup view, Canvas canvas) {
        Card card=cards.get(view);
        if (card==null || !canvas.isHardwareAccelerated()) return;
        if (card.lens!=null) {
            int save=canvas.save();
            try {
                canvas.translate(card.area.left,card.area.top);
                card.lens.paint(canvas);
            } finally { canvas.restoreToCount(save); }
        }
        for (DesktopRim rim:card.rims) rim.draw(canvas);
    }

    void pauseLenses() {
        for (Card card:cards.values()) card.dropLens();
    }

    void clear() {
        for (Card card:cards.values()) card.release();
        cards.clear();
    }

    private static View child(ViewGroup host, String name) {
        for (int i=0;i<host.getChildCount();i++) {
            View v=host.getChildAt(i);
            if (v.getClass().getName().equals(name)) return v;
        }
        return null;
    }

    // dispatchDraw already includes the host's alpha, but not alpha below it.
    static int childAlpha(View view, ViewGroup host) {
        float factor=1f;
        while (view!=host) {
            if (view.getVisibility()!=View.VISIBLE || !(view.getParent() instanceof View parent)) return 0;
            factor *= view.getAlpha();
            view=parent;
        }
        return Math.round(255*Math.clamp(factor,0f,1f));
    }

    private final class Card {
        final ViewGroup host;
        final ArrayList<ViewGroup> visible = new ArrayList<>(2);
        final ArrayList<DesktopRim> rims = new ArrayList<>(2);
        final Rect rect = new Rect(), area = new Rect();
        View body, background, examined;
        DesktopRim single;
        DesktopLens lens;
        boolean suppressed, failed, approved, recheck = true;

        Card(ViewGroup host) { this.host=host; }

        void collect(ViewGroup g, int depth) {
            if (depth>10 || (g!=host && (g.getVisibility()!=View.VISIBLE || g.getAlpha()<=0))) return;
            if (g.getClass().getName().equals(CHILD)) {
                rect.set(0,0,g.getWidth(),g.getHeight());
                host.offsetDescendantRectToMyCoords(g,rect);
                if (rect.width()>=64 && rect.height()>=64 && rect.left>=0 && rect.top>=0 &&
                        rect.right<=host.getWidth() && rect.bottom<=host.getHeight()) visible.add(g);
                return;
            }
            for (int i=0;i<g.getChildCount();i++) if (g.getChildAt(i) instanceof ViewGroup sub) collect(sub,depth+1);
        }

        void update(boolean showRim, float opacity) throws ReflectiveOperationException {
            boolean showLens = opacity > 0;
            int r=(int)radius.invoke(host);
            if (r<=0) { release(); return; }
            if (host.getClass()==title) {
                View next = showRim ? child(host,DELEGATE) : null;
                if (next==null || next.getWidth()<2*r || next.getHeight()<2*r) {
                    release(); return;
                }
                rect.set(0,0,next.getWidth(),next.getHeight());
                if (next==body && single!=null && single.matches(rect,r)) return;
                release();
                body=next;
                single=outline(host,rect,r);
                body.getOverlay().add(single);
                return;
            }
            visible.clear();
            collect(host,0);
            if (visible.isEmpty() || visible.size()>2) { release(); return; }
            boolean changed=false;
            int index=0, squares=0, delegates=0;
            ViewGroup candidate=null;
            View delegate=null;
            for (ViewGroup v:visible) {
                rect.set(0,0,v.getWidth(),v.getHeight());
                host.offsetDescendantRectToMyCoords(v,rect);
                int alpha=childAlpha(v,host);
                if (showRim && rect.width()>=2*r && rect.height()>=2*r) {
                    if (index>=rims.size()) { rims.add(outline(host,rect,r)); changed=true; }
                    else if (!rims.get(index).matches(rect,r)) { rims.set(index,outline(host,rect,r)); changed=true; }
                    DesktopRim rim=rims.get(index);
                    if (rim.getAlpha()!=alpha) { rim.setAlpha(alpha); changed=true; }
                    index++;
                }
                if (showLens && alpha==255 && v.getWidth()==v.getHeight()) {
                    squares++;
                    View content=child(v,DELEGATE);
                    if (content!=null && content.isShown()) { candidate=v; delegate=content; delegates++; }
                }
            }
            while (rims.size()>index) { rims.remove(rims.size()-1); changed=true; }
            if (changed) host.invalidate();
            if (!showLens || failed || squares!=2 || delegates!=1 || candidate==null) { dropLens(); return; }
            View fade=child(candidate,FADE);
            if (fade==null || fade.getVisibility()!=View.VISIBLE || fade.getBackground()==null ||
                    !fade.getBackground().getClass().getName().equals(BASE+"uioverrides.states.blurdrawable.RenderEffectDrawable")) {
                dropLens(); return;
            }
            rect.set(0,0,candidate.getWidth(),candidate.getHeight());
            host.offsetDescendantRectToMyCoords(candidate,rect);
            try {
                if (lens!=null && (body!=delegate || background!=fade || !area.equals(rect) ||
                        !lens.matches(candidate,r))) dropLens();
                // Re-check on scene/layout changes, never query the plugin on every display frame.
                if (examined!=delegate || recheck) {
                    examined=delegate;
                    recheck=false;
                    approved=suggestion(host,squares,delegates,delegate);
                }
                if (!approved) { dropLens(); return; }
                if (lens==null) {
                    if (fade.getAlpha()!=1f) return;
                    area.set(rect);
                    lens=new DesktopLens(candidate,r,SUGGEST_GLASS,candidate.getHeight(),opacity);
                    body=delegate;
                    background=fade;
                    host.invalidate();
                } else lens.opacity(opacity);
                if (lens.ready() && !suppressed && fade.getAlpha()==1f) {
                    fade.setAlpha(0);
                    suppressed=true;
                    host.invalidate();
                } else if (lens.failed()) {
                    failed=true;
                    dropLens();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                failed=true;
                dropLens();
                DiagnosticReporter.unavailable(SUGGEST_GLASS,e);
            }
        }

        void dropLens() {
            if (lens==null) return;
            if (suppressed && background.getAlpha()==0) background.setAlpha(1f);
            suppressed=false;
            lens.close();
            lens=null;
            background=null;
            body=null;
            host.invalidate();
        }

        void release() {
            dropLens();
            examined=null;
            recheck=true;
            if (single!=null) { body.getOverlay().remove(single); single=null; body=null; }
            if (!rims.isEmpty()) { rims.clear(); host.invalidate(); }
            visible.clear();
        }
    }
}
