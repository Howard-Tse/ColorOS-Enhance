package dev.howard.colorosenhance.controlcenter;

import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import static dev.howard.colorosenhance.controlcenter.GlassOptics.Circle;
import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;

/** Source identity, never row number, determines the material. Only pre-draw reads views. */
final class PanelState {
    record Frame(float active,float push,float density) {}
    record Disks(Circle a,Circle b,Circle c) {
        static final Disks EMPTY=new Disks(Circle.EMPTY,Circle.EMPTY,Circle.EMPTY);
        private static Circle fit(Circle source,float scale,float dx,float dy) {
            return source.r()<=0 ? Circle.EMPTY :
                    new Circle(dx+source.x()*scale,dy+source.y()*scale,source.r()*scale);
        }
        static Disks forHost(GlassSurface surface,Disks group,Circle output,int width,int height,Grid grid) {
            if(surface==GROUP) {
                int side=grid.side();
                if(group==EMPTY || (width==side && height==side))return group;
                if(width<=0 || height<=0 || side<=0)return EMPTY;
                // ColorOS fits the content uniformly around the host centre, while
                // its G2 background stretches independently on the two axes.
                float scale=(float)Math.min(width,height)/side;
                float dx=.5f*(width-side*scale),dy=.5f*(height-side*scale);
                return new Disks(fit(group.a,scale,dx,dy),fit(group.b,scale,dx,dy),
                        fit(group.c,scale,dx,dy));
            }
            if(surface!=MEDIA || output.r()<=0)return EMPTY;
            // Preserve the button's trailing inset, independent of the cover art.
            int rest=grid.side()*3-2*grid.small();
            Circle button=new Circle(width-rest+output.x(),output.y(),output.r());
            return new Disks(button,Circle.EMPTY,Circle.EMPTY);
        }
    }
    static final class Entry {
        final View view;
        final Drawable raw,layer,src;
        final GlassSurface surface;
        volatile Frame frame;
        volatile Disks disks=Disks.EMPTY;
        View owner,member;
        Method read;
        Field state;
        long start;
        int target=-1;
        float from;
        Entry(View view,Drawable raw,Drawable layer,Drawable src,GlassSurface surface) {
            this.view=view;this.raw=raw;this.layer=layer;this.src=src;this.surface=surface;
        }
    }
    private static final class Group {
        final Entry card;
        final Entry[] children;
        Group(Entry card,Entry[] children){this.card=card;this.children=children;}
    }
    private final IdentityHashMap<Drawable,Entry> index=new IdentityHashMap<>();
    private final ArrayList<Entry> rounds=new ArrayList<>();
    private final ArrayList<Group> groups=new ArrayList<>();
    private final int[] attrs=new int[4];
    private boolean initialized;
    private Entry[] group;
    private int slot=-1;
    private boolean disabled;
    private View row;
    private Entry media;

    // Keep the state for precisely the same lifespan as its source in Mapping.
    // Detached children cannot supply new geometry during the shared transition.
    boolean inherit(PanelState prior,IdentityHashMap<Drawable,GlassSurface> layers) {
        if(prior==null)return false;
        if(!initialized && prior.initialized){
            System.arraycopy(prior.attrs,0,attrs,0,attrs.length);
            initialized=true;
        }
        for(Group g:prior.groups){
            Entry old=g.card;
            if(layers.get(old.src)!=GROUP || index.containsKey(old.src))continue;
            index.put(old.src,old);
            index.putIfAbsent(old.layer,old);
            groups.add(g);
        }
        Entry m=prior.media;
        if(media==null && m!=null && layers.get(m.src)==MEDIA) {
            media=m;
            return true;
        }
        return false;
    }
    Entry lookup(Drawable src){return index.get(src);}
    Entry lookup(Drawable src,GlassSurface kind) {
        Entry entry=index.get(src);
        if(kind!=GROUP || entry!=null)return entry;
        Object link=src.getCallback();
        for(int i=0;i<8 && link instanceof Drawable d;i++) {
            entry=index.get(d);
            if(entry!=null && entry.surface==GROUP)return entry;
            link=d.getCallback();
        }
        return null;
    }
    void begin(){group=new Entry[3];slot=-1;}
    void row(int position,View frame){slot=position;row=frame;}
    void end(){group=null;row=null;slot=-1;}
    private void init(Drawable layer)throws ReflectiveOperationException{
        if(initialized)return;
        Class<?> type=layer.getClass().getClassLoader().loadClass("com.oplus.systemui.qs.base.res.model.TileViewFlag");
        String[] names={"Active","Inactive","Unavailable","Inoperable"};
        for(int i=0;i<4;i++){
            attrs[i]=(Integer)type.getMethod("getAttr").invoke(type.getField(names[i]).get(null));
            if(attrs[i]<=0) throw new IllegalStateException();
            for(int j=0;j<i;j++)if(attrs[j]==attrs[i])throw new IllegalStateException();
        }
        initialized=true;
    }
    void add(View v,Drawable raw,Drawable layer,Drawable src,GlassSurface surface,PanelState prior) {
        if(surface==MEDIA){media=new Entry(v,raw,layer,src,surface);return;}
        if(disabled || (surface!=ROUND && surface!=GROUP))return;
        Entry e=new Entry(v,raw,layer,src,surface);
        index.put(src,e);
        if(surface==GROUP) {
            Entry saved=prior==null?null:prior.lookup(src);
            if(saved!=null && saved.surface==GROUP && saved.view==v && saved.layer==layer)
                e.disks=saved.disks;
            index.put(layer,e);
            if(group!=null)groups.add(new Group(e,group));
            else if(prior!=null && saved!=null)for(Group g:prior.groups)if(g.card==saved){
                groups.add(new Group(e,g.children));break;
            }
            return;
        }
        if(!"TileTransitionDrawable".equals(raw.getClass().getSimpleName()) ||
                !"MixColorTileDrawable".equals(layer.getClass().getSimpleName()))return;
        try {
            init(layer);
            if(group!=null){
                e.member=row;
                if(slot>=0 && slot<group.length)group[slot]=e;
                return;
            }
            View p=v;
            for(int i=0;i<9 && p!=null;i++,p=p.getParent() instanceof View t?t:null) {
                String name=p.getClass().getSimpleName();
                if(!name.startsWith("OplusQSResizeableTileView"))continue;
                if(!name.equals("OplusQSResizeableTileViewOneXOne"))return;
                Entry old=prior==null?null:prior.lookup(src);
                if(old!=null && old.view==v && old.owner==p && old.raw==raw && old.layer==layer && old.read!=null) {
                    index.put(src,old);rounds.add(old);return;
                }
                e.owner=p;
                e.read=p.getClass().getMethod("getTileState");
                e.state=e.read.getReturnType().getField("state");
                if(p.getClass().getMethod("getBg").invoke(p)==v)rounds.add(e);
                return;
            }
        }catch(ReflectiveOperationException | RuntimeException | LinkageError ex) {
            ControlCenterGlass.partial();
        }
    }

    static int flags(int[] a,int[] attrs){
        int m=0;
        for(int x:a){
            if(x==attrs[0])m|=1;
            if(x==attrs[1])m|=2;
            if(x==attrs[2] || x==attrs[3])m|=4;
        }
        return m;
    }
    static int resolve(int model,int v,int raw,int layer){
        if(v!=raw || raw!=layer)return -1;
        return v==1 && model==2?1:v==2 && model==1?0:-1;
    }
    static float blend(float from,float end,long elapsed) {
        float t=Math.min(1f,Math.max(0f,elapsed/250f));
        return t>=1?end:from+(end-from)*t*t*(3-2*t);
    }
    static float press(boolean down,float scale){
        return down && Float.isFinite(scale)?Math.min(1f,Math.max(0f,(1-scale)*13)):0;
    }
    private void sync(Entry e,long now,GlassMaterials m,float density) {
        Frame old=e.frame;
        int target=-1;
        try {
            if(e.view.getBackground()==e.raw && e.owner.isAttachedToWindow()) {
                int v=flags(e.owner.getDrawableState(),attrs);
                int raw=flags(e.raw.getState(),attrs);
                int inner=flags(e.layer.getState(),attrs);
                if(v==raw && raw==inner && (v==1 || v==2)){
                    int sign=v==1?1:0;
                    // Check the model on bind and on every native flag change.
                    if(e.target==sign && old!=null) target=sign;
                    else {
                        Object model=e.read.invoke(e.owner);
                        if(model!=null)target=resolve(e.state.getInt(model),v,raw,inner);
                    }
                }
            }
        }catch(ReflectiveOperationException | RuntimeException | LinkageError ignored){}
        if(target<0){
            if(old!=null){e.frame=null;m.flush(e.src);}
            e.target=-1;return;
        }
        if(e.target!=target || old==null) {
            e.from=old==null?target:old.active();
            e.start=old==null?now-250:now;
            e.target=target;
        }
        boolean pressing=e.owner.isPressed();
        float push=press(pressing,pressing?e.owner.getScaleX():1);
        float end=target==1 && !e.owner.isEnabled()?.5f:target;
        float active=blend(e.from,end,now-e.start);
        if(now-e.start<250)e.view.postInvalidateOnAnimation();
        if(old!=null && old.active()==active && old.push()==push && old.density()==density)return;
        e.frame=new Frame(active,push,density);
        if(old!=null)m.flush(e.src);
    }

    private Circle member(Group g,int i,Circle old) {
        Entry e=g.children[i];
        if(e==null)return old;
        if(!e.view.isShown() || e.view.getBackground()!=e.raw)return old;
        FreeTileRow row=FreeTileRow.get(e.member);
        if(row==null || !row.bound())return old;
        int raw=flags(e.raw.getState(),attrs),layer=flags(e.layer.getState(),attrs);
        if(raw!=layer || raw==0)return old;
        return raw==2?row.glassDisk(old):Circle.EMPTY;
    }
    void sync(GlassMaterials materials) {
        if(disabled || Looper.myLooper()!=Looper.getMainLooper())return;
        try {
            long now=SystemClock.uptimeMillis();
            if(!rounds.isEmpty()){
                float density=rounds.get(0).view.getResources().getDisplayMetrics().density;
                for(int i=0,n=rounds.size();i<n;i++)sync(rounds.get(i),now,materials,density);
            }
            for(int i=0;i<groups.size();i++){
                Group g=groups.get(i);
                Disks old=g.card.disks;
                Circle a=member(g,0,old.a()),b=member(g,1,old.b()),c=member(g,2,old.c());
                if(a!=old.a() || b!=old.b() || c!=old.c()){
                    g.card.disks=new Disks(a,b,c);
                    materials.flush(g.card.src);
                }
            }
        }catch(RuntimeException | LinkageError ex){
            disabled=true;
            for(Entry e:rounds)e.frame=null;
            for(Group g:groups)g.card.disks=Disks.EMPTY;
            ControlCenterGlass.partial();
        }
    }
}
