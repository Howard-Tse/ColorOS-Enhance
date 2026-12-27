package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.LocalizedText;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.notifications.NotificationFolders.Sidebar;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The panel and its preview live in the unlocked shade, independently of notification rows. */
final class NotificationFolderRail implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private final NotificationCloudFeature feature;
    private final Runnable rebuild;
    private final NotificationFolderInput input;
    private final NotificationFolderSlide slide=new NotificationFolderSlide();
    private final NotificationFolderWindow window=new NotificationFolderWindow();
    private final NotificationFolderSpring label=new NotificationFolderSpring(26,.16);
    private final NotificationFolderSpring info=new NotificationFolderSpring(21,.16);
    private final Rect visible=new Rect();
    private FrameLayout host, indicator;
    private NotificationFolderPanel rail;
    private NotificationFolderTrack track;
    private NotificationFolderLayout layout;
    private Dots dots;
    private ViewGroup stack;
    private NotificationFolderDetail detail;
    private NotificationFolderContour contour;
    private NotificationFolderSurface shade;
    private NotificationFolderGesture gesture;
    private List<NotificationFolderIndex.Section> pages=List.of();
    private int selected, density, rendered=-1;
    private long lastFrame;
    private boolean expanded, dirty, interactive, held;
    private boolean floating;
    private float holdY;
    private String active, requested;
    private android.graphics.Insets lastInsets;
    private Sidebar lastOptions;
    private int lastWidth, lastHeight, lastColumn, lastSize;

    NotificationFolderRail(NotificationCloudFeature feature,Runnable rebuild) {
        this.feature=feature;
        this.rebuild=rebuild;
        input=new NotificationFolderInput(feature,this);
    }

    boolean bind(ViewGroup list, NotificationFolderIndex data) {
        if (!feature.collectionSupported() || !feature.unlocked() || data.sections().isEmpty() && feature.selectedFolder()==null
                || !(list.getRootView() instanceof FrameLayout root)
                || !root.getClass().getName().endsWith("NotificationShadeWindowView")
                || !list.isAttachedToWindow() || root.getWidth()<dp(list,280) || root.getHeight()<dp(list,300)) {
            detach();
            return false;
        }
        try {
            if (host!=root || stack!=list || options().liquid()!=(contour!=null) || density!=list.getResources().getDisplayMetrics().densityDpi) {
                detach();
                attach(root,list);
            }
            if (gesture.active()) { dirty=true; return true; }
            String current=feature.selectedFolder();
            if (!feature.collectionSwitching() || !Objects.equals(active,current)) requested=current;
            var next=data.sections();
            var selectedFolder=feature.folders().get(current);
            if (selectedFolder!=null && selectedFolder.enabled() && data.section(current)==null) {
                var items=new ArrayList<>(next);
                items.add(NotificationFolderIndex.Section.empty(selectedFolder));
                next=List.copyOf(items);
            }
            if (next.isEmpty()) { detach(); return false; }
            boolean changed=!pages.equals(next);
            boolean selectedChanged=!Objects.equals(active,current);
            active=current;
            pages=next;
            if (!reflow(changed,selectedChanged)) { detach(); return false; }
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            detach();
            feature.failure("Collection rail unavailable; using list entries",unavailable);
            return false;
        }
    }

    private int position() {
        for (int i=0;i<pages.size();i++) if (pages.get(i).id().equals(active)) return i+1;
        return 0;
    }

    private void attach(FrameLayout root, ViewGroup list) {
        host=root;
        stack=list;
        var context=list.getContext();
        density=context.getResources().getDisplayMetrics().densityDpi;
        boolean liquid=options().liquid();
        gesture=new NotificationFolderGesture(ViewConfiguration.get(context).getScaledTouchSlop(),dp(root,liquid?44:46));
        shade=new NotificationFolderSurface(list);
        dots=new Dots(context);
        rail=new NotificationFolderPanel(context,dots,liquid);
        indicator=rail.indicator;
        indicator.setFocusable(true);
        indicator.setOnClickListener(v -> { if (canTouch()) open(true); });
        listen(indicator);
        track=new NotificationFolderTrack(context,liquid,i -> { if (openForInput() && canTouch()) choose(i); });
        listen(track);
        rail.controls.addView(track,new FrameLayout.LayoutParams(-1,-1));
        contour=liquid ? new NotificationFolderContour(context) : null;
        detail=liquid ? contour.detail : new NotificationFolderDetail(context,true);
        for (View v:new View[]{liquid?contour:detail,rail}) {
            v.setVisibility(View.INVISIBLE);
            host.addView(v,new FrameLayout.LayoutParams(1,1));
        }
        list.addOnAttachStateChangeListener(this);
        root.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @android.annotation.SuppressLint("RtlHardcoded")
    private void place(View view,int x,int y,int width,int height) {
        var p=new FrameLayout.LayoutParams(width,height,Gravity.LEFT|Gravity.TOP);
        p.leftMargin=x-host.getPaddingLeft();
        p.topMargin=y-host.getPaddingTop();
        view.setLayoutParams(p);
    }

    @android.annotation.SuppressLint("RtlHardcoded")
    private boolean reflow(boolean pagesChanged,boolean selectionChanged) {
        int w=host.getWidth(), h=host.getHeight(), total=pages.size()+1;
        var safe=NotificationFolderLayout.safeArea(host);
        int column=w>h ? NotificationFolderLayout.columnLeft(stack,host) : 0;
        Sidebar sidebar=options();
        boolean resized=w!=lastWidth || h!=lastHeight || !safe.equals(lastInsets);
        // Live page swaps can change the measured gutter. Keep the pointer's window stable until UP.
        if (gesture.active() && !resized && sidebar.equals(lastOptions) && total==lastSize) return true;
        boolean measure=resized || column!=lastColumn || total!=lastSize || !sidebar.equals(lastOptions);
        if (!measure && !pagesChanged && !selectionChanged) return layout!=null;
        var next=measure ? NotificationFolderLayout.measure(w,h,safe,column,host.getResources().getDisplayMetrics().density,total,sidebar) : layout;
        if (next==null) return false;
        lastWidth=w; lastHeight=h; lastInsets=safe; lastColumn=column; lastSize=total; lastOptions=sidebar;
        boolean first=layout==null;
        boolean reposition=!next.equals(layout) || resized;
        if (!reposition && !pagesChanged && !selectionChanged) return true;
        if (gesture.active()) cancel();
        if (reposition) {
            layout=next;
            floating=w>h && layout.left()>0;
            rail.setFloating(floating);
            place(rail,layout.left(),layout.top(),layout.width(),layout.height());
            int x=layout.left()+layout.width()+dp(host,contour==null?8:5);
            int right=Math.min(layout.safeRight(),w-dp(host,w>h ? 72 : 8));
            if (contour==null) {
                place(detail,x,0,Math.max(1,Math.min(dp(host,252),right-x)),dp(host,76));
            } else {
                int width=Math.max(1,Math.min(dp(host,208),right-x));
                int padding=dp(host,42);
                place(contour,layout.left(),layout.top()-padding,x-layout.left()+width,
                        layout.height()+2*padding);
                var params=new FrameLayout.LayoutParams(width,dp(host,83),Gravity.TOP|Gravity.LEFT);
                params.leftMargin=x-layout.left();
                detail.setLayoutParams(params);
            }
        }
        int page=position();
        window.bind(total,layout.rows(),page);
        if (reposition || pagesChanged) {
            if (NotificationFolderTrace.ENABLED && feature.folderTrace.rendering!=null)
                feature.folderTrace.rendering.rebinds++;
            track.bind(pages,layout);
        }
        if (reposition || expanded) fold(!first);
        highlight(page,page,first || resized || rail.progress()==0);
        describePage(page);
        return true;
    }

    private void describePage(int page) {
        dots.invalidate();
        indicator.setContentDescription(LocalizedText.fromModule(indicator.getContext(), R.string.folder_expand,
                "展开通知收纳夹，当前为%1$s，共%2$d页", name(page), pages.size()+1));
    }

    @Override public boolean onPreDraw() {
        if (host==null) return true;
        if (options().liquid()!=(contour!=null)) {
            endSession();
            return true;
        }
        boolean focused=host.hasWindowFocus();
        float progress=shade.progress(focused);
        boolean animate=ValueAnimator.areAnimatorsEnabled();
        boolean eligible=progress>0f && feature.unlocked() && feature.showRail() && !pages.isEmpty()
                && stack.isShown() && stack.getAlpha()>.1f;
        if (eligible) shade.updateSlide(slide,animate);
        else slide.reset();
        if (eligible && slide.atRest() && !reflow(false,false)) eligible=false;
        // A rotation can deliver new insets one traversal before the rail's layout catches up.
        if (eligible && (rail.getLeft()!=layout.left() || rail.getTop()!=layout.top()
                || rail.getWidth()!=layout.width() || rail.getHeight()!=layout.height()
                || host.getWidth()>host.getHeight() && host.getRootWindowInsets()==null)) eligible=false;
        boolean visibleNow=eligible && stack.getGlobalVisibleRect(visible)
                && visible.height()>=layout.row()*2 && visible.left<host.getWidth()/2;
        interactive=visibleNow && focused && progress>=.98f && slide.atRest();
        if (!interactive && (expanded || gesture.active())) cancel();
        boolean showing=eligible && slide.opacity()>0 && (visibleNow || slide.needsFrame());
        rail.setVisibility(showing ? View.VISIBLE : View.INVISIBLE);
        if (contour!=null) contour.setVisibility(rail.getVisibility());
        Sidebar sidebar=options();
        if (sidebar.edge() || sidebar.pull()) input.bind(host,stack);
        rail.setInteractive(interactive,sidebar.protectBack());
        long now=android.os.SystemClock.uptimeMillis();
        float dt=Math.min(.05f,(now-lastFrame)*.001f);
        lastFrame=now;
        if (advance(dt,animate && showing) || slide.needsFrame()) host.postInvalidateOnAnimation();
        rail.setAlpha(progress*slide.opacity());
        rail.setTranslationX(slide.offset(layout.left()+rail.surfaceWidth()));
        rail.setScaleX(slide.scale());
        rail.setTranslationY(animate ? dp(host,56)*(progress-1f) : 0f);
        if (contour!=null) {
            contour.setAlpha(rail.getAlpha());
            contour.setTranslationX(rail.getTranslationX());
            contour.setScaleX(rail.getScaleX());
            contour.setTranslationY(rail.getTranslationY());
        }
        return true;
    }

    private boolean advance(float dt,boolean animate) {
        boolean moving=rail.advance(dt,animate);
        if (!animate) {
            label.reset(rendered>=0 ? 1 : 0);
            info.reset(held ? 1 : 0);
        }
        moving|=label.step(dt) | info.step(dt);
        float reveal=(contour!=null ? label.value() : info.value())*rail.progress();
        moving|=track.advance(dt,animate,contour==null ? 0 : reveal);
        int offset=contour==null ? 0 : rail.getTop()-contour.getTop();
        int center=0;
        if (reveal>0f && interactive) {
            int height=detail.getLayoutParams().height;
            float middle=layout.height()*.5f;
            float focus=middle+(track.center()-middle)*rail.progress();
            int top=layout.detailTop(layout.top()+Math.round(focus),height);
            int y=contour==null ? top : top-contour.getTop();
            center=y+height/2;
            detail.setTranslationY(y);
            detail.setTranslationX(dp(host,6)*(reveal-1f));
            if (contour!=null) moving|=detail.expand(info.value(),dt,animate);
            detail.setAlpha(reveal);
            detail.setVisibility(View.VISIBLE);
        } else detail.setVisibility(View.INVISIBLE);
        if (contour!=null) contour.update(rail.surfaceBounds(),offset,center,interactive?reveal:0,floating);
        return moving;
    }

    private final class Dots extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dots(Context context) {
            super(context);
            paint.setColor(NativeNotificationCollectionEntry.primaryText(context));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            int page = position(), total = pages.size()+1;
            int count = Math.min(7,total);
            int start = Math.max(0,Math.min(page-count/2,total-count));
            float cx = getWidth()/2f, radius = dp(this,2);
            float y = (getHeight() - (count-1)*dp(this,10)-dp(this,10))/2f;
            for (int i=0;i<count;i++) {
                boolean current = i+start == page;
                boolean more = i==0 && start>0 || i==count-1 && start+count<total;
                paint.setAlpha(current ? 255 : more ? 85 : 150);
                float h = current ? dp(this,10) : 0;
                canvas.drawRoundRect(cx-radius,y-radius,cx+radius,y+h+radius,radius,radius,paint);
                y+=dp(this,10)+h;
            }
        }
    }

    private NotificationFolderIndex.Section section(int page) { return page==0 ? null : pages.get(page-1); }
    private String name(int page) { return page==0 ? NotificationFolderText.center(host.getContext()) : section(page).folder().displayName(host.getContext()); }
    private String idAt(int page) { return page==0 ? null : section(page).id(); }

    private void highlight(int page,float focus,boolean snap) {
        selected=page;
        track.aim(window.first(),page,focus,snap);
    }

    boolean gestureActive() { return gesture != null && gesture.active(); }

    private boolean canTouch() {
        return interactive && host!=null && host.hasWindowFocus() && feature.unlocked()
                && feature.showRail() && feature.folders().rail() && !pages.isEmpty();
    }
    private boolean openForInput() { return expanded || layout.pinned(); }
    Sidebar options() { return feature.folders().sidebar(); }

    boolean edgeStart(float x,float y) {
        return canTouch() && !gesture.active() && options().edge()
                && y>=layout.safeTop() && y<layout.safeBottom()
                && x>=rail.getX() && x<rail.getX()+dp(host,options().widthDp())
                && !rail.hit(x-rail.getX(),y-rail.getY());
    }

    boolean pullTarget(MotionEvent event) {
        if (!canTouch() || gesture.active() || !options().pull()) return false;
        float x=event.getRawX()-rail.getX(), y=event.getRawY()-rail.getY();
        return x>=0 && x<dp(host,48) && (openForInput() ? y>=0 && y<rail.getHeight() : rail.inStrip(0,y));
    }

    boolean startDrag(int id,float x,float y) {
        if (!canTouch() || gesture.active()) return false;
        begin(id,x,y,true);
        gesture.hold();
        preview(selected,selected);
        waitForHold(y,385);
        return true;
    }

    void continueDrag(MotionEvent event) {
        if (gesture!=null && gesture.active()) touch(indicator,event);
    }

    private void open(boolean idle) {
        feature.main.removeCallbacks(hide);
        if (!expanded) {
            expanded=true;
            rail.transition(true,true);
        }
        if (idle && !layout.pinned()) {
            AccessibilityManager manager=host.getContext().getSystemService(AccessibilityManager.class);
            int delay=manager==null ? 3250 : manager.getRecommendedTimeoutMillis(3250,AccessibilityManager.FLAG_CONTENT_CONTROLS);
            feature.main.postDelayed(hide,delay);
        }
    }
    private final Runnable hide=() -> { if (gesture!=null && !gesture.active()) fold(true); };

    private void fold(boolean animate) {
        feature.main.removeCallbacks(hide);
        expanded=held=false;
        rendered=-1;
        label.aim(0);
        info.aim(0);
        if (!animate) {
            label.reset(0);
            info.reset(0);
            if (detail!=null) detail.setVisibility(View.INVISIBLE);
        }
        if (rail!=null) rail.transition(layout!=null && layout.pinned(),animate);
    }

    private void preview(int page,float focus) {
        open(false);
        highlight(page,focus,false);
        label.aim(1);
        info.aim(held ? 1 : 0);
        if (rendered!=page) {
            rendered=page;
            feature.main.removeCallbacks(liveSwitch);
            if (options().live() && !Objects.equals(idAt(page),requested)) feature.main.postDelayed(liveSwitch,60);
            if (held) detail.bind(section(page),pages.size());
            else if (contour!=null) detail.label(section(page),pages.size());
        }
        host.invalidate();
    }

    private final Runnable liveSwitch=() -> {
        if (canTouch() && gesture.active() && options().live()) previewPage(idAt(selected),false);
    };

    private void previewPage(String id,boolean cancel) {
        if (NotificationFolderTrace.ENABLED) feature.folderTrace.input(cancel
                ? NotificationFolderTrace.Source.CANCEL : NotificationFolderTrace.Source.LIVE,0,false);
        try { requestPage(id); }
        finally { if (NotificationFolderTrace.ENABLED) feature.folderTrace.endInput(false); }
    }

    private void requestPage(String id) {
        if (Objects.equals(id,requested) || id!=null && feature.index().section(id)==null) return;
        requested=id;
        feature.openCollection(indicator,stack,id);
        DiagnosticPoint.NOTIFICATION_FOLDERS.observed("rail");
    }

    private void waitForHold(float y,long delay) {
        holdY=y;
        feature.main.removeCallbacks(hold);
        if (!held) feature.main.postDelayed(hold,delay);
    }

    private final Runnable hold=() -> {
        if (canTouch() && gesture.hold()==NotificationFolderGesture.Result.PREVIEW) {
            held=true;
            if (rendered==selected) detail.bind(section(selected),pages.size());
            preview(selected,selected);
        }
    };

    private final Runnable scroll=new Runnable() {
        @Override public void run() {
            if (!canTouch() || !gesture.active()) return;
            int page=window.advance();
            if (page<0) return;
            preview(page,page);
            waitForHold(holdY,385);
            if (window.more(window.direction())) feature.main.postDelayed(this,225);
        }
    };

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void listen(View target) { target.setOnTouchListener(this::touch); }

    private void begin(int id,float x,float y,boolean compact) {
        feature.main.removeCallbacks(hide);
        window.begin();
        float top=rail.getY()+layout.peek();
        int last=layout.rows()-1;
        int slot=compact ? selected-window.first() : NotificationFolderGesture.slot(y-top,layout.row(),last);
        int side=compact ? 0 : y<top ? -1 : y>=top+layout.rows()*layout.row() ? 1 : 0;
        boolean neighbour=window.more(side);
        if (neighbour) {
            window.point(side);
            window.advance();
            feature.main.postDelayed(scroll,320);
        }
        gesture.start(id,x-rail.getX(),y,compact,slot,top);
        gesture.fitStrip(top,layout.rows(),host.getHeight());
        open(false);
        waitForHold(y,360);
        int page=window.page(slot);
        if (neighbour) preview(page,page);
        else highlight(page,page,false);
    }

    private boolean touch(View view, MotionEvent event) {
        int action=event.getActionMasked();
        if (!canTouch() || action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN) {
            if (gesture!=null && gesture.active()) cancel();
            return false;
        }
        float x=event.getRawX(), y=event.getRawY();
        int id=event.getPointerId(0);
        if (action==MotionEvent.ACTION_DOWN) {
            boolean compact=view==indicator;
            if (!compact && !openForInput() || gesture.active()) { cancel(); return true; }
            begin(id,x,y,compact);
        } else if (gesture.active() && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP)) {
            int last=layout.rows()-1;
            var result=gesture.update(id,x-rail.getX(),y,last,action==MotionEvent.ACTION_UP);
            switch(result) {
                case CANCEL -> cancel();
                case PREVIEW -> {
                    int page=window.page(gesture.slot());
                    if (rendered!=page || Math.abs(y-holdY)>dp(host,2)) waitForHold(y,385);
                    preview(page,window.first()+gesture.focus());
                    if (window.point(gesture.scrollDirection(y,last))) {
                        feature.main.removeCallbacks(scroll);
                        if (window.direction()!=0) feature.main.postDelayed(scroll,215);
                    }
                }
                case OPEN -> { finish(); view.performClick(); }
                case SELECT -> {
                    int step=gesture.scrollDirection(y,last);
                    window.point(step);
                    float local=y-rail.getY()-layout.peek();
                    int extra=window.lift(step<0 ? local<0 : step>0 && local>=layout.rows()*layout.row());
                    int target=extra>=0 ? extra : window.page(gesture.slot());
                    // The native list already rendered the live target while the pointer owned the rail.
                    // Only the indicator was deferred. CANCEL must still see the original selection.
                    boolean reused=dirty && options().live() && canTouch() && target>=0 && target<=pages.size()
                            && settledPreview(pages,feature.index(),idAt(target),requested,
                                    feature.selectedFolder(),feature.collectionSwitching());
                    if (NotificationFolderTrace.ENABLED)
                        feature.folderTrace.input(NotificationFolderTrace.Source.UP,event.getEventTime(),dirty && !reused);
                    try {
                        if (reused) {
                            dirty=false;
                            active=requested;
                            describePage(target);
                        }
                        finish();
                        choose(target);
                    } finally {
                        if (NotificationFolderTrace.ENABLED) feature.folderTrace.endInput(reused);
                    }
                }
                case WAIT -> { }
            }
        }
        return true;
    }

    static boolean settledPreview(List<NotificationFolderIndex.Section> pages,NotificationFolderIndex index,
                                  String target,String requested,String current,boolean switching) {
        return !switching && pages==index.sections() && Objects.equals(target,requested)
                && Objects.equals(current,target);
    }

    private void choose(int page) {
        if (!canTouch() || page<0 || page>pages.size()) { cancel(); return; }
        String id=idAt(page);
        boolean flick=rail.progress()<.4f;
        window.show(page);
        highlight(page,page,false);
        fold(true);
        if (flick && !Objects.equals(id,requested)) rail.confirmFlick();
        requestPage(id);
        if (Objects.equals(id,active) && host!=null && !pages.isEmpty()) resetHighlight();
    }

    private void resetHighlight() {
        int page=position();
        window.show(page);
        highlight(page,page,false);
    }

    private void finish() {
        gesture.clear();
        feature.main.removeCallbacks(hold);
        feature.main.removeCallbacks(scroll);
        feature.main.removeCallbacks(liveSwitch);
        if (dirty) { dirty=false; rebuild.run(); }
    }

    private void cancel() {
        if (gesture.active()) {
            window.cancel();
            if (canTouch() && options().live()) previewPage(active,true);
        }
        finish();
        fold(rail!=null && rail.isShown() && feature.unlocked());
        if (host!=null && !pages.isEmpty()) resetHighlight();
    }

    void endSession() {
        boolean attached=host!=null;
        detach();
        if (attached) rebuild.run();
    }

    void detach() {
        if (host==null) return;
        slide.reset();
        if (gesture!=null) finish();
        fold(false);
        if (host.getViewTreeObserver().isAlive()) host.getViewTreeObserver().removeOnPreDrawListener(this);
        stack.removeOnAttachStateChangeListener(this);
        for (View v:new View[]{contour!=null?contour:detail,rail}) {
            if (v!=null && v.getParent()==host) host.removeView(v);
        }
        host=indicator=null;
        rail=null;
        stack=null;
        dots=null;
        track=null;
        detail=null;
        contour=null;
        shade=null;
        gesture=null;
        layout=null;
        lastInsets=null;
        lastOptions=null;
        interactive=false;
        active=requested=null;
        pages=List.of();
        selected=0;
        lastFrame=0;
    }

    @Override public void onViewAttachedToWindow(View view) { }
    @Override public void onViewDetachedFromWindow(View view) { endSession(); }
    private static int dp(View v,int dp) { return Math.round(dp*v.getResources().getDisplayMetrics().density); }
}
