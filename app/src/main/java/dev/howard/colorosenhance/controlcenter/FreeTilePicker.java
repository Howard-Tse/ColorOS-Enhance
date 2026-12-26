package dev.howard.colorosenhance.controlcenter;

import android.os.Bundle;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.Toast;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static dev.howard.colorosenhance.controlcenter.ControlCenterFreeEdit.POINT;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Keep the native picker, edit transaction and tile factories. Only select the
 * compatible destination for each request and let the live adapters confirm it. */
final class FreeTilePicker {
    private static final String QS = "com.oplus.systemui.plugins.qs.customize.";
    private final Collection<ControlCenterSession> sessions;
    private final ControlCenterFreeEdit edit;
    private final NativeControlCenter api;
    private final Class<?> dialog,add,memory;
    private final Field filter,interactor,repository;
    private final Field lastData;
    private boolean nativeSelection;
    private final Method open,send,info,copy,model,valid;
    private final Constructor<?> move;
    private final Object personal,other;
    private boolean sending;
    private Object pending;

    private FreeTilePicker(ControlCenterFreeEdit edit,NativeControlCenter api,ClassLoader loader,
                           Collection<ControlCenterSession> sessions) throws ReflectiveOperationException {
        this.sessions=sessions;
        this.api=api;
        this.edit=edit;
        String vm=QS+"viewmodel.";
        var type=Class.forName(vm+"TileEditViewModel",false,loader);
        var intent=Class.forName(vm+"TileEditIntent",false,loader);
        var target=Class.forName(vm+"IntentTarget",false,loader);
        var moving=Class.forName(vm+"TileEditIntent$MoveTile",false,loader);
        add=Class.forName(vm+"TileEditIntent$AddOneTileIntent",false,loader);
        dialog=Class.forName(QS+"view.dialog.QsAddTileViewManager",false,loader);
        memory=Class.forName(QS+"data.repo.SepMemTileConfigRepository",false,loader);
        interactor=field(type,"tileEditInteractor");
        repository=field(interactor.getType(),"tileConfigRepoInEdit");
        filter=field(dialog,"filterOutBigTile");
        Field candidates=null;
        try { candidates=field(dialog,"lastData"); }
        catch (NoSuchFieldException ignored) { /* Original add sheet remains available. */ }
        lastData=candidates;
        personal=get(field(target,"PERSONAL_LIST"),null);
        other=get(field(target,"OTHER_LIST"),null);
        send=method(type,"sendIntent",intent,target);
        open=method(api.enterEdit.getDeclaringClass(),"enterAddingMode",boolean.class,boolean.class,Bundle.class);
        info=method(add,"getGridTileInfo");
        var data=api.size.getDeclaringClass();
        model=method(data,"getData");
        valid=method(data,"getAllValidSize");
        var loc=api.loc.getDeclaringClass();
        copy=method(add,"copy",data,loc,int.class);
        move=moving.getDeclaredConstructor(String.class,int.class,loc,
                Class.forName("kotlin.jvm.functions.Function1",false,loader),boolean.class);
        move.setAccessible(true);
        if (open.getReturnType()!=boolean.class || filter.getType()!=boolean.class || send.getReturnType()!=void.class
                || info.getReturnType()!=data || copy.getReturnType()!=add || personal==null || other==null)
            throw new NoSuchMethodException("QS add tile");
    }

    static FreeTilePicker install(ControlCenterModule module,ControlCenterFreeEdit edit,NativeControlCenter api,
                                  ClassLoader loader,Collection<ControlCenterSession> sessions) {
        var hooks=new ArrayList<XposedInterface.HookHandle>();
        try {
            var picker=new FreeTilePicker(edit,api,loader,sessions);
            hooks.add(module.hook(picker.open).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (Looper.myLooper()==Looper.getMainLooper()) for (var session:sessions) {
                    var panel=session.free;
                    if (session.component!=chain.getThisObject() || panel==null) continue;
                    if (!picker.nativeSelection && picker.lastData!=null && panel.chooseAdd()) return true;
                    if (!panel.beginPreview()) continue;
                    // The lower-list entrance queues a trip to the last page and a
                    // delayed return. Use the same entrance as a vacant grid cell.
                    // add() still chooses the destination from the selected size.
                    try { return chain.proceed(new Object[]{true,chain.getArg(1),chain.getArg(2)}); }
                    finally { panel.pickerOpened(); }
                }
                return chain.proceed();
            }));
            module.deoptimize(picker.open);
            for (String name : List.of("updateTileAdapterData","updateTileAdapterDataWhenFlow")) {
                Method event=method(picker.dialog,name,name.endsWith("Flow")?List.class:boolean.class);
                hooks.add(module.hook(event).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    var session=picker.active();
                    if (session==null) return chain.proceed();
                    Object owner=chain.getThisObject();
                    boolean previous=(boolean)get(picker.filter,owner);
                    if ((session.free.slot()>=0 || session.free.sliderPicker()) && picker.lastData!=null) {
                        boolean flow=chain.getArg(0) instanceof List<?>;
                        var original=(List<?>)(flow?chain.getArg(0):get(picker.lastData,owner));
                        if (original!=null) {
                            List<Object> rows=picker.compatible(original,session.free.sliderPicker());
                            put(picker.filter,owner,false);
                            try {
                                if (flow) return chain.proceed(new Object[]{rows});
                                put(picker.lastData,owner,rows);
                                return chain.proceed();
                            } finally {
                                put(picker.lastData,owner,original);
                                put(picker.filter,owner,previous);
                            }
                        }
                    }
                    if (!previous) return chain.proceed();
                    put(picker.filter,owner,false);
                    try { return chain.proceed(); }
                    finally { put(picker.filter,owner,true); }
                }));
                module.deoptimize(event);
            }
            hooks.add(module.hook(picker.send).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (picker.sending || !picker.add.isInstance(chain.getArg(0))) return chain.proceed();
                var session=picker.active();
                if (session==null) return chain.proceed();
                try { picker.add(session,chain.getThisObject(),chain.getArg(0)); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    picker.failed(session,failure);
                }
                return null;
            }));
            module.deoptimize(picker.send);
            return picker;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            return null;
        }
    }

    private ControlCenterSession active() {
        if (Looper.myLooper()!=Looper.getMainLooper()) return null;
        for (var s:sessions) if (s.free!=null && s.free.picking()) return s;
        return null;
    }

    boolean show(ControlCenterSession session) {
        return Boolean.TRUE.equals(call(open,session.component,true,true,new Bundle()));
    }

    boolean system(ControlCenterSession session) {
        nativeSelection=true;
        try { return show(session); }
        finally { nativeSelection=false; }
    }

    private boolean rowCandidate(Object item) {
        if (!api.size.getDeclaringClass().isInstance(item)) return false;
        Object data=call(model,item);
        if (data==null) return false;
        // The add sheet has preview objects with a default size only. The real
        // holder and its complete span list arrive after the native add.
        if ("TilePreviewData".equals(data.getClass().getSimpleName())) {
            var shape=call(api.size,item);
            return (int)call(api.colSpan,shape)==1 && (int)call(api.rowSpan,shape)==1;
        }
        if (!"TileViewModel".equals(data.getClass().getSimpleName())) return false;
        if (!(call(valid,item) instanceof List<?> sizes)) return false;
        for (var size:sizes) if ((int)call(api.colSpan,size)==2 && (int)call(api.rowSpan,size)==1)
            return true;
        return false;
    }

    private boolean sliderCandidate(Object item) {
        if (!api.size.getDeclaringClass().isInstance(item)) return false;
        Object data=call(model,item);
        return data!=null && "BrightnessVolumeViewModel".equals(data.getClass().getSimpleName());
    }

    private List<Object> compatible(List<?> original,boolean slider) {
        var result=new ArrayList<>();
        var seen=new java.util.HashSet<String>();
        String heading=null;
        for (var entry:original) {
            if (entry instanceof String text) { heading=text;continue; }
            if (!(slider?sliderCandidate(entry):rowCandidate(entry)) || !seen.add(id(entry))) continue;
            if (heading!=null) result.add(heading);
            heading=null;
            result.add(entry);
        }
        return result;
    }

    private Object draft(Object vm) { return get(repository,get(interactor,vm)); }

    private List<?> list(Object view) { return (List<?>)call(api.data,call(api.adapter,view)); }

    private String id(Object item) { return Long.toHexString((long)call(edit.uniqueId,item)); }

    private String movable(Object item) throws ReflectiveOperationException {
        Object data=call(model,item);
        if (data==null || !"TileViewModel".equals(data.getClass().getSimpleName())) return null;
        for (Object shape:(List<?>)call(valid,item)) {
            if ((int)call(api.colSpan,shape)!=1 || (int)call(api.rowSpan,shape)!=1) continue;
            Object tile=call(method(data.getClass(),"getQsTile"),data);
            if (tile!=null) return (String)call(method(tile.getClass(),"getTileSpec"),tile);
        }
        return null;
    }

    private List<String> room(ViewGroup top,int width,int height,int lower) throws ReflectiveOperationException {
        var data=list(top);
        Object config=call(api.layoutConfig,call(api.manager,top));
        var locations=(List<?>)call(api.locations,config);
        if (locations.size()!=data.size() || (int)get(api.columns,config)!=2) return null;
        var slots=new ArrayList<FreeTileRoom.Slot>();
        for (int i=0;i<data.size();i++) {
            Object at=locations.get(i), item=data.get(i), size=call(api.size,item);
            if ((int)call(api.locPage,at)!=0) return null;
            slots.add(new FreeTileRoom.Slot((int)call(api.locColumn,at),(int)call(api.locRow,at),
                    (int)call(api.colSpan,size),(int)call(api.rowSpan,size),movable(item)));
        }
        return FreeTileRoom.plan(slots,width/2,height,lower);
    }

    private void submit(Object vm,Object request,Object target) {
        sending=true;
        try { call(send,vm,request,target); } finally { sending=false; }
    }

    private void add(ControlCenterSession session,Object vm,Object request) throws ReflectiveOperationException {
        Object repo=draft(vm);
        if (!memory.isInstance(repo) || pending!=null) return;
        var top=(ViewGroup)get(edit.personal,session.component);
        Object lower=get(api.tiles,session.component);
        Object item=call(info,request), span=call(api.size,item);
        if (session.free.slot()>=0 && !rowCandidate(item)) return;
        int width=(int)call(api.colSpan,span), height=(int)call(api.rowSpan,span);
        String key=id(item);
        if (session.free.sliderPicker()) {
            if (!sliderCandidate(item)) return;
            session.free.requestHorizontal(key);
        }
        if (session.free.slot()>=0 && session.free.availableSlot(key)<0) {
            message(session,"当前组合没有可用空位，或磁贴已在组合中");
            return;
        }
        int count=list(lower).size();
        boolean large=width!=1 || height!=1;
        Object target=large?personal:other;
        Object intent=call(copy,request,item,null,count);
        for (Object area:List.of(top,lower)) for (Object existing:list(area)) {
            if (id(existing).equals(key)) {
                if (session.free.placeExisting(key)) return;
                // Preserve the manufacturer's already-added feedback. Never evict
                // another tile or duplicate a singleton media/device controller.
                submit(vm,intent,target);
                return;
            }
        }
        if (!large) {
            if (count<50) session.free.expect(key);
            submit(vm,intent,other);
            return;
        }
        var specs=room(top,width,height,count);
        if (specs==null) {
            message(session,"系统没有可用的大卡位置，请先移除一张大卡或腾出普通磁贴名额");
            return;
        }
        if (specs.isEmpty()) {
            session.free.expect(key);
            submit(vm,intent,personal);
            return;
        }
        var moves=new ArrayList<Object>();
        for (String spec:specs) moves.add(move.newInstance(spec,count++,null,null,true));
        pending=repo;
        for (Object action:moves) submit(vm,action,personal);
        awaitSpace(session,vm,repo,intent,key,top,lower,width,height,count,0);
    }

    private void awaitSpace(ControlCenterSession s,Object vm,Object repo,Object request,String key,
                            ViewGroup top,Object lower,int w,int h,int count,int step) {
        s.root.postDelayed(() -> {
            if (pending!=repo) return;
            try {
                if (s.free==null || !s.free.accepting() || repo!=draft(vm)) { pending=null; return; }
                if (list(lower).size()>=count && List.of().equals(room(top,w,h,count))) {
                    pending=null;
                    s.free.expect(key);
                    submit(vm,request,personal);
                } else if (step<29) awaitSpace(s,vm,repo,request,key,top,lower,w,h,count,step+1);
                else { pending=null; message(s,"系统未完成让位，请重新选择磁贴"); }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { failed(s,error); }
        },50);
    }

    private void failed(ControlCenterSession session,Throwable error) {
        pending=null;
        DiagnosticReporter.failure(POINT,error);
        message(session,"当前系统暂时无法添加此磁贴");
    }

    private static void message(ControlCenterSession s,String text) {
        Toast.makeText(s.root.getContext(),
                dev.howard.colorosenhance.SettingsCatalog.displayLabel(s.root.getContext(), text), Toast.LENGTH_SHORT).show();
    }
}
