package dev.howard.colorosenhance.icons;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Repositions the existing HOME views. No reparenting, holder reindexing, or duplicate binders. */
final class HomeIconOrder {
    record Target(float x,boolean visible){}
    private record Layout(IconOrderPlan.Bounds bounds,float notificationWidth){}
    private record Placement(Map<Integer,IconOrderPlan.Position> icons,float notificationOffset){}
    private final Supplier<StatusIconConfig> config;
    private final Consumer<Throwable> failure;
    private final Map<ViewGroup,NativeIconPolicy> groups=new WeakHashMap<>();
    private final Map<ViewGroup,State> roots=new WeakHashMap<>();
    private final Map<View,WeakReference<Source>> owned=new WeakHashMap<>();
    private final Map<View,Float> notificationOffsets=new WeakHashMap<>();
    private final Method updateStates;
    private final java.util.function.BiFunction<View,String,View> finder;
    private Runnable pixels=()->{};
    private boolean notificationDrawing;
    HomeIconOrder(Supplier<StatusIconConfig> config,Method updateStates,Consumer<Throwable> failure){
        this(config,updateStates,failure,HomeIconOrder::nativeFind);
    }
    HomeIconOrder(Supplier<StatusIconConfig> config,Method updateStates,Consumer<Throwable> failure,java.util.function.BiFunction<View,String,View> finder){
        this.config=config;this.updateStates=updateStates;this.failure=failure;this.finder=finder;
    }
    void root(ViewGroup root){
        if(roots.containsKey(root))return;State state=new State(root);roots.put(root,state);
        root.addOnAttachStateChangeListener(state);
        if(root.isAttachedToWindow())state.attach();
    }
    void group(ViewGroup group,NativeIconPolicy policy){groups.put(group,policy);for(State state:roots.values()){state.dirty=true;state.failed=false;}}
    void pixels(Runnable changed){pixels=changed;}
    void notificationDrawing(boolean available){notificationDrawing=available;}
    float notificationOffset(View view){return notificationOffsets.getOrDefault(view,0f);}
    private boolean positionNotification(View view,float offset){
        if(view==null)return false;
        float before=notificationOffset(view);
        if(before==offset)return false;
        if(offset==0)notificationOffsets.remove(view);else notificationOffsets.put(view,offset);
        if(view.getParent() instanceof View parent)parent.invalidate();
        return true;
    }
    void refresh(){for(State state:new ArrayList<>(roots.values())){state.dirty=true;state.update();}}
    private boolean enabled(){
        StatusIconConfig value=config.get();return value.ordersHome()&&!value.order().equals(IconOrder.EMPTY);
    }
    Target target(View view){
        if(!enabled())return null;
        Source source=source(view);if(source==null)return null;
        State state=source.owner.get();if(state==null||!state.active)return null;
        if(state.dirty)state.prepare();
        if(!state.active || !source.eligible)return null;
        IconOrderPlan.Position position=state.plan.get(source.id);
        if(position==null)return new Target(0,false);
        ViewGroup root=state.root.get();
        if(root==null || !(view.getParent() instanceof View parent))return null;
        return new Target(position.left()+position.compactDx()+source.leading-origin(parent,root),true);
    }
    Float offset(View view,float fraction){
        Source source=source(view);if(source==null)return null;
        State state=source.owner.get();if(state==null||!state.active)return null;
        float p=Float.isFinite(fraction)?Math.max(0,Math.min(1,fraction)):0;
        var position=state.plan.get(source.id);View child=source.view.get();ViewGroup root=state.root.get();
        if(position==null || child==null || root==null)return 0f;
        float current=origin(child,root);
        if(!Float.isFinite(current))return 0f;
        // Native X animators can still be moving from the previous order/width. Draw
        // at the single presentation target instead of adding compaction a second time.
        return position.left()+position.compactDx()*(1-p)+source.leading-current;
    }
    Float alpha(View view){
        Source source=source(view);if(source==null||!source.eligible)return null;
        State state=source.owner.get();return state==null||!state.active?null:state.plan.containsKey(source.id)?1f:0f;
    }
    Float mirroredOffset(View view,float fraction){
        for(View part=view;part!=null;part=part.getParent() instanceof View parent?parent:null){
            Float offset=offset(part,fraction);if(offset!=null)return offset;
        }
        return null;
    }
    boolean containsOrderedGroup(View branch){
        if(!enabled())return false;
        for(State state:roots.values())if(state.active)for(ViewGroup group:state.nativeGroups)
            if(descendant(group,branch))return true;
        return false;
    }
    String slot(View view){
        Source source=source(view);
        return source==null || !source.eligible ? null : source.slot;
    }
    private Source source(View view){var reference=owned.get(view);return reference==null?null:reference.get();}
    private static final class Source {
        final WeakReference<View> view;
        final WeakReference<State> owner;
        final int id;
        final String slot;
        final Method visible,blocked;
        boolean eligible;
        float leading,lastOffset=Float.NaN;
        Source(View view,State state,int id,String slot)throws ReflectiveOperationException{
            this.view=new WeakReference<>(view);owner=new WeakReference<>(state);this.id=id;this.slot=slot;
            visible=IconReflection.method(view.getClass(),"isIconVisible");
            blocked=IconReflection.method(view.getClass(),"isIconBlocked");
        }
    }
    private final class State implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener,ViewTreeObserver.OnGlobalLayoutListener {
        final WeakReference<ViewGroup> root;
        final List<Source> sources=new ArrayList<>();
        final Map<ViewGroup,boolean[]> clips=new WeakHashMap<>();
        final Set<ViewGroup> nativeGroups=Collections.newSetFromMap(new WeakHashMap<>());
        Map<Integer,IconOrderPlan.Position> plan=Map.of();
        List<IconOrderPlan.Cell> lastCells=List.of();
        Layout lastLayout;
        IconOrder lastOrder;
        float notificationShift;
        boolean active,dirty=true,attached,applying,failed;
        int nextId;
        WeakReference<View> capsule=new WeakReference<>(null);
        WeakReference<View> leftSide=new WeakReference<>(null),rightSide=new WeakReference<>(null);
        WeakReference<View> notifications=new WeakReference<>(null),clock=new WeakReference<>(null);
        boolean searchCapsule=true;
        boolean independentNotifications;
        State(ViewGroup root){this.root=new WeakReference<>(root);}
        void attach(){
            ViewGroup view=root.get();if(view==null||attached)return;attached=true;
            view.getViewTreeObserver().addOnPreDrawListener(this);view.getViewTreeObserver().addOnGlobalLayoutListener(this);dirty=true;
        }
        @Override public void onViewAttachedToWindow(View view){attach();}
        @Override public void onViewDetachedFromWindow(View view){
            attached=false;if(view.getViewTreeObserver().isAlive()){view.getViewTreeObserver().removeOnPreDrawListener(this);view.getViewTreeObserver().removeOnGlobalLayoutListener(this);}release();
        }
        @Override public void onGlobalLayout(){searchCapsule=true;dirty=true;}
        @Override public boolean onPreDraw(){update();return true;}
        void update(){
            if(applying)return;
            ViewGroup view=root.get();if(view==null)return;
            if(!enabled() || failed){if(active)release();return;}
            try{
                boolean entering=!active;
                Map<Integer,IconOrderPlan.Position> previous=plan;prepare();if(!active)return;
                if(!previous.equals(plan)){
                    if(android.util.Log.isLoggable("COSIconOrder",android.util.Log.DEBUG)){
                        var positions=new ArrayList<String>();
                        for(Source source:sources){var target=plan.get(source.id);if(target!=null)positions.add(source.slot+"="+Math.round(target.left()+target.compactDx())+(target.onLeft()?"L":"R"));}
                        android.util.Log.d("COSIconOrder","width="+view.getWidth()+" "+positions);
                    }
                    updateNative(entering);
                }
                boolean moved=positionNotification(notifications.get(),notificationShift) || !previous.equals(plan);
                for(Source source:sources){
                    Float offset=HomeIconOrder.this.offset(source.view.get(),0);
                    float value=offset==null?0:offset;
                    if(Float.compare(value,source.lastOffset)!=0){source.lastOffset=value;moved=true;}
                }
                if(moved)pixels.run();
            }catch(ReflectiveOperationException|RuntimeException error){failed=true;release();failure.accept(error);}
        }
        void prepare(){
            ViewGroup view=root.get();if(view==null||view.getWidth()<=0)return;
            if(dirty)rebuild(view);
            if(nativeGroups.isEmpty())return;
            for(ViewGroup group:nativeGroups)if(!groups.get(group).known()){release();dirty=false;return;}
            active=true;
            List<IconOrderPlan.Cell> cells=new ArrayList<>();
            for(Source source:sources){
                View child=source.view.get();source.eligible=false;
                if(child==null||child.getWidth()<=0||child.getVisibility()!=View.VISIBLE)continue;
                try{
                    NativeIconPolicy policy=groups.get(child.getParent());
                    source.eligible=policy!=null&&policy.allows(source.slot)&&Boolean.TRUE.equals(source.visible.invoke(child))
                            &&!Boolean.TRUE.equals(source.blocked.invoke(child));
                }catch(ReflectiveOperationException|RuntimeException missing){source.eligible=false;}
                if(!source.eligible)continue;
                source.leading=child.getPaddingStart();
                float width=child.getWidth()+child.getPaddingStart()+child.getPaddingEnd();
                cells.add(new IconOrderPlan.Cell(source.id,source.slot,width,config.get().shadeOnly().contains(source.slot)));
            }
            var layout=layout(view);if(layout==null){failed=true;release();failure.accept(new IllegalStateException("Native status bar side containers unavailable"));return;}
            IconOrder order=config.get().order();
            List<String> available=cells.stream().map(IconOrderPlan.Cell::slot).toList();
            if(StatusIconCatalog.usesColorOsRingerSlot(available) && !available.contains("mute"))order=order.ringerSlot();
            if(!cells.equals(lastCells)||!layout.equals(lastLayout)||!order.equals(lastOrder)){
                var placement=place(order,cells,layout);
                plan=placement.icons();notificationShift=placement.notificationOffset();
                lastCells=List.copyOf(cells);lastLayout=layout;lastOrder=order;
            }
            if(notificationShift>0)relax(notifications.get(),view);
            for(Source source:sources)if(source.eligible)relax(source.view.get(),view);
        }
        Map<View,Source> rebuilding;
        void rebuild(ViewGroup view){
            rebuilding=new IdentityHashMap<>();
            for(Source source:sources){View child=source.view.get();if(child!=null)rebuilding.put(child,source);}
            sources.clear();nativeGroups.clear();
            try{
                for(var entry:new ArrayList<>(groups.entrySet())){
                    ViewGroup group=entry.getKey();if(!descendant(group,view))continue;nativeGroups.add(group);
                    for(int i=0;i<group.getChildCount();i++){
                        View child=group.getChildAt(i);Object slot=IconReflection.call(child,"getSlot");
                        if(slot instanceof String name&&StatusIconConfig.validSlot(name)&&IconOrder.systemSlot(name))add(child,name);
                    }
                }
                View tagScope=view.findViewWithTag("status_bar_contents");
                View notification=(tagScope==null?view:tagScope).findViewWithTag("notification_icon_area");
                if(notification==null)notification=find(view,"notification_icon_area");
                independentNotifications=notification!=null;
                if(notification==null)notification=find(view,"status_bar_start_side_content_for_fake");
                View previousNotification=notifications.get();
                if(previousNotification!=notification && positionNotification(previousNotification,0))pixels.run();
                notifications=new WeakReference<>(notification);
                View clockView=find(view,"clock_for_fake");
                if(clockView==null)clockView=find(view,"clock");
                clock=new WeakReference<>(clockView);
                leftSide=new WeakReference<>(find(view,"status_bar_start_side_container"));rightSide=new WeakReference<>(find(view,"status_bar_end_side_container"));
                capsule=new WeakReference<>(findType(view,"CapsuleView"));searchCapsule=false;
                dirty=false;
            }catch(ReflectiveOperationException error){throw new IllegalStateException("Native icon source",error);}
            finally{
                for(Source removed:rebuilding.values()){
                    View child=removed.view.get();if(child!=null)owned.remove(child);
                }
                rebuilding=null;
            }
        }
        Source add(View child,String slot)throws ReflectiveOperationException{
            Source source=rebuilding.remove(child);
            if(source==null || !source.slot.equals(slot))source=new Source(child,this,nextId++,slot);
            sources.add(source);owned.put(child,new WeakReference<>(source));
            return source;
        }
        void updateNative(boolean atomic)throws ReflectiveOperationException{
            applying=true;
            try{for(ViewGroup group:new ArrayList<>(nativeGroups)){
                java.lang.reflect.Field animation=null;boolean previous=false;
                if(atomic)try{
                    for(Class<?> type=group.getClass();type!=null;type=type.getSuperclass())try{
                        animation=type.getDeclaredField("mIsEnableAnimation");animation.setAccessible(true);break;
                    }catch(NoSuchFieldException absent){ }
                    if(animation!=null){previous=animation.getBoolean(group);animation.setBoolean(group,false);}
                }catch(IllegalAccessException unavailable){animation=null;}
                try{updateStates.invoke(group);}
                finally{if(animation!=null)animation.setBoolean(group,previous);}
            }}finally{applying=false;}
        }
        Layout layout(ViewGroup view){
            View left=leftSide.get(),right=rightSide.get();
            if(left==null||right==null)return null;
            float start=origin(left,view)+left.getPaddingLeft(),end=origin(right,view)+right.getWidth()-right.getPaddingRight();
            // The native status icon container ends before the independent battery cluster.
            float groupEnd=Float.NEGATIVE_INFINITY;
            for(ViewGroup group:nativeGroups)if(group.getWidth()>0 && descendant(group,right))
                groupEnd=Math.max(groupEnd,origin(group,view)+group.getWidth()-group.getPaddingRight());
            if(Float.isFinite(groupEnd))end=Math.min(end,groupEnd);
            float gap=4*view.getResources().getDisplayMetrics().density;
            float centerLeft=view.getWidth()/2f-gap,centerRight=view.getWidth()/2f+gap;
            var insets=view.getRootWindowInsets();
            if(insets!=null&&insets.getDisplayCutout()!=null)for(Rect cutout:insets.getDisplayCutout().getBoundingRects())
                if(cutout.top<view.getHeight()&&cutout.centerX()>view.getWidth()/4&&cutout.centerX()<view.getWidth()*3/4){
                    centerLeft=Math.min(centerLeft,cutout.left-gap);centerRight=Math.max(centerRight,cutout.right+gap);
                }
            View cloud=capsule.get();
            if(searchCapsule || (cloud!=null&&!descendant(cloud,view))){cloud=findType(view,"CapsuleView");capsule=new WeakReference<>(cloud);searchCapsule=false;}
            if(cloud!=null&&cloud.getWidth()>0){
                float x=origin(cloud,view);
                if(x+cloud.getWidth()>view.getWidth()/2f-gap&&x<view.getWidth()/2f+gap){
                    centerLeft=Math.min(centerLeft,x-gap);centerRight=Math.max(centerRight,x+cloud.getWidth()+gap);
                }
            }
            View notification=notifications.get();
            // Prefer the actual visible notification area. It can have a different
            // ID in the OEM layout even when the stock tag is present.
            float leftEnd=Math.max(start,centerLeft);
            View time=clock.get();
            float fixedEnd=Math.max(start,visibleEnd(time,view));
            float notificationEnd=visibleEnd(notification,view);
            float occupied=Math.max(notificationEnd,fixedEnd);
            float leftStart=notification==null?leftEnd:Math.min(leftEnd,Math.max(start,occupied));
            float movableWidth=0;
            if(notificationDrawing && independentNotifications && notification!=null && descendant(notification,left)
                    && (time==null || !descendant(time,notification)) && Float.isFinite(notificationEnd)
                    && notificationEnd<=leftEnd && notificationEnd-notification.getWidth()>=fixedEnd)
                movableWidth=notification.getWidth();
            return new Layout(new IconOrderPlan.Bounds(leftStart,leftEnd,Math.min(end,centerRight),end),movableWidth);
        }
        void relax(View child,ViewGroup root){
            if(child==null)return;
            for(View part=child;part.getParent() instanceof ViewGroup parent;part=parent){
                clips.computeIfAbsent(parent,key->new boolean[]{key.getClipChildren(),key.getClipToPadding()});
                if(parent.getClipChildren())parent.setClipChildren(false);if(parent.getClipToPadding())parent.setClipToPadding(false);
                if(parent==root)break;
            }
        }
        void release(){
            boolean wasActive=active;active=false;plan=Map.of();dirty=true;
            lastCells=List.of();lastLayout=null;lastOrder=null;notificationShift=0;
            positionNotification(notifications.get(),0);
            for(var entry:new ArrayList<>(clips.entrySet())){
                if(!entry.getKey().getClipChildren())entry.getKey().setClipChildren(entry.getValue()[0]);
                if(!entry.getKey().getClipToPadding())entry.getKey().setClipToPadding(entry.getValue()[1]);
            }
            clips.clear();if(wasActive){
                // Drop ordered drawing only after native coordinates have been restored
                // in the same main-thread turn, not halfway through a native X animation.
                try{updateNative(true);}catch(ReflectiveOperationException|RuntimeException error){failure.accept(error);}
                for(ViewGroup group:new ArrayList<>(nativeGroups))group.requestLayout();
                pixels.run();
            }
        }
    }
    private static boolean descendant(View child,View root){for(View part=child;part!=null;part=part.getParent() instanceof View parent?parent:null)if(part==root)return true;return false;}
    private static View findType(View view,String simple){
        if(view.getClass().getSimpleName().equals(simple))return view;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=findType(group.getChildAt(i),simple);if(found!=null)return found;}
        return null;
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private static View nativeFind(View root,String name){int id=root.getResources().getIdentifier(name,"id","com.android.systemui");return id==0?null:root.findViewById(id);}
    private View find(View root,String name){
        // Plugin resources have their own 0x7f IDs. Never resolve a SystemUI ID in that subtree.
        View contents=root.findViewWithTag("status_bar_contents");
        return finder.apply(contents==null?root:contents,name);
    }
    private static float origin(View view,View root){
        float x=0;for(View part=view;part!=root;){
            x+=part.getLeft()+part.getTranslationX();if(!(part.getParent() instanceof View parent))return Float.NaN;
            x-=parent.getScrollX();part=parent;
        }return x;
    }
    private static float visibleEnd(View view,View root){
        if(view==null || view.getWidth()<=0)return Float.NEGATIVE_INFINITY;
        for(View part=view;part!=root;part=part.getParent() instanceof View parent?parent:null)
            if(part==null || part.getVisibility()!=View.VISIBLE)return Float.NEGATIVE_INFINITY;
        return origin(view,root)+view.getWidth();
    }

    private static Placement place(IconOrder order,List<IconOrderPlan.Cell> cells,Layout layout){
        var positions=fit(order,cells,layout.bounds());
        int marker=order.left().indexOf(IconOrder.NOTIFICATIONS);
        if(marker<=0 || layout.notificationWidth()==0)return new Placement(positions,0);
        Set<String> preceding=new HashSet<>(order.left().subList(0,marker));
        var adjusted=new HashMap<>(positions);
        float offset=0;
        // The first pass reserves the native notification width. Each icon before
        // the anchor then uses that space, and shifts the notification row by its occupied width.
        for(var cell:cells){
            var position=positions.get(cell.id());
            if(position==null || !position.onLeft() || !preceding.contains(cell.slot()))continue;
            adjusted.put(cell.id(),new IconOrderPlan.Position(position.left()-layout.notificationWidth(),position.compactDx(),true));
            if(!cell.shadeOnly())offset+=cell.width();
        }
        return new Placement(Map.copyOf(adjusted),offset);
    }

    private static Map<Integer,IconOrderPlan.Position> fit(IconOrder order,List<IconOrderPlan.Cell> cells,IconOrderPlan.Bounds bounds){
        var positions=IconOrderPlan.create(order,cells,bounds);
        Set<String> overflow=new HashSet<>();
        for(var cell:cells)if(!positions.containsKey(cell.id()) && order.onLeft(cell.slot()))overflow.add(cell.slot());
        if(overflow.isEmpty())return positions;
        var left=order.left().stream().filter(slot->!overflow.contains(slot)).toList();
        var right=new ArrayList<>(order.left().stream().filter(overflow::contains).toList());
        right.addAll(order.right());
        return IconOrderPlan.create(new IconOrder(left,right),cells,bounds);
    }
}
