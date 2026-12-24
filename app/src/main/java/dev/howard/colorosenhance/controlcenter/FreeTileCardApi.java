package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Objects;
import io.github.libxposed.api.XposedInterface;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;
import static dev.howard.colorosenhance.controlcenter.FreeTileCards.Source;

/** Native creation, initial state and return to the pool. Live subscriptions belong to the holder. */
final class FreeTileCardApi implements FreeTileCards.Factory {
    private final Method origin,changed;
    private final Method fetch,recycle,state,update,gridData,holderData;
    private final RowBinding rows;
    private final Accessor model=new Accessor("getData"),qsTile=new Accessor("getQsTile");
    private final Object cache;
    private final Class<?> compact;
    private final Constructor<? extends FrameLayout> launchable;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final FreeTileUpdates updates;

    static final class RowBinding {
        private final Method init,setEditMode;

        RowBinding(Class<?> tile,Class<?> qs) throws NoSuchMethodException {
            init=method(tile,"init",qs);
            setEditMode=method(tile,"setEditMode",boolean.class);
            if (setEditMode.getReturnType()!=void.class || java.lang.reflect.Modifier.isStatic(setEditMode.getModifiers()))
                throw new NoSuchMethodException("QS tile edit mode");
        }

        void bind(ViewGroup row,Object tile) {
            call(init,row,tile);
            // The native pool retains edit mode across init(). FreeTileRows handles
            // editing for the card, so let the tile restore its own click targets.
            call(setEditMode,row,false);
        }
    }

    private static final class Accessor extends ClassValue<Method> {
        final String name;
        Accessor(String name) { this.name=name; }
        @Override protected Method computeValue(Class<?> type) {
            try { return method(type,name); }
            catch (NoSuchMethodException error) { throw new IllegalStateException(error); }
        }
        Object read(Object owner) { return owner==null?null:call(get(owner.getClass()),owner); }
    }

    private static Method optional(Class<?> type,String name) {
        try { return method(type,name); }
        catch (NoSuchMethodException missing) { return null; }
    }

    static FreeTileCardApi install(ControlCenterModule module,ClassLoader loader,Class<?> span,
                                   Collection<ControlCenterSession> sessions) {
        var hooks=new java.util.ArrayList<XposedInterface.HookHandle>();
        try {
            var api=new FreeTileCardApi(loader,span);
            hooks.add(module.hook(api.changed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        try {
                            if (api.updates.deliver(chain.getThisObject(),chain.getArg(0))) return null;
                        } catch (RuntimeException | LinkageError unavailable) {
                            // A rebind may have cleared its model. Let the holder handle it.
                        }
                        return chain.proceed();
                    }));
            hooks.add(module.hook(api.origin).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        Object result=chain.proceed();
                        if (result instanceof View source && Looper.myLooper()==Looper.getMainLooper()) {
                            for (var session:sessions) if (session.free!=null) {
                                View outer=session.free.detailOrigin(source);
                                if (outer!=source) return outer;
                            }
                        }
                        return result;
                    }));
            module.deoptimize(api.changed);
            module.deoptimize(api.origin);
            return api;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            return null;
        }
    }

    // These are classes in the host SystemUI APK, resolved with its loader.
    // Reject an incompatible contract before borrowing any content.
    @android.annotation.SuppressLint("PrivateApi")
    private FreeTileCardApi(ClassLoader loader,Class<?> span) throws ReflectiveOperationException {
        String prefix="com.oplus.systemui.plugins.qs.customize.view.";
        var holder=Class.forName(prefix+"viewholder.EditableTileViewHolder",false,loader);
        var tile=Class.forName(prefix+"tile.OplusQSResizeableTileView",false,loader);
        compact=Class.forName(tile.getName()+"TwoXOne",false,loader);
        var qs=Class.forName("com.android.systemui.plugins.qs.QSTile",false,loader);
        var data=Class.forName(qs.getName()+"$State",false,loader);
        cache=Objects.requireNonNull(get(field(holder,"Companion"),null));
        fetch=method(holder,"fetchTileView",span,boolean.class);
        recycle=method(cache.getClass(),"recycle",fetch.getReturnType());
        rows=new RowBinding(tile,qs);
        state=method(qs,"getState");
        update=method(tile,"onStateChanged",data);
        changed=method(holder,"onStateChanged",data);
        gridData=optional(holder,"getGridData");
        holderData=optional(holder,"getData");
        if (gridData==null && holderData==null) throw new NoSuchMethodException("QS holder data");
        launchable=Class.forName("com.android.systemui.animation.view.LaunchableFrameLayout",false,loader)
                .asSubclass(FrameLayout.class).getConstructor(Context.class);
        origin=method(Class.forName("com.oplus.systemui.viewdialog.ui.viewmodel.ViewDialogContentViewModel",
                false,loader),"getOriginView");
        if (!View.class.isAssignableFrom(origin.getReturnType()) || !origin.getReturnType().isAssignableFrom(
                launchable.getDeclaringClass()) || !tile.isAssignableFrom(compact)
                || !fetch.getReturnType().isAssignableFrom(compact) || !data.isAssignableFrom(state.getReturnType())
                || changed.getDeclaringClass()!=holder || changed.getReturnType()!=void.class
                || update.getReturnType()!=void.class) throw new NoSuchMethodException("QS card view type");
        updates=new FreeTileUpdates(this::current,(view,value)->call(update,view,value));
    }

    @Override public FrameLayout outer(Context context) {
        try { return launchable.newInstance(context); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    @Override public Source source(FreeTileGrid grid,int index) {
        var binding=grid.sizes.get(index);
        var holder=binding.holder();
        return new Source(holder,current(holder),binding.compact());
    }

    private Object current(Object holder) {
        Object data=gridData==null?null:call(gridData,holder);
        if (data==null && holderData!=null) data=call(holderData,holder);
        return qsTile.read(model.read(data));
    }

    @Override public ViewGroup obtain(Source source) {
        var child=(ViewGroup)call(fetch,source.holder(),source.span(),false);
        if (child.getParent()!=null) throw new IllegalStateException("Attached QS tile");
        try {
            if (!compact.isInstance(child)) throw new IllegalStateException("Missing compact tile");
            rows.bind(child,source.tile());
            updates.bind(source,child,()->call(update,child,Objects.requireNonNull(call(state,source.tile()))));
            return child;
        } catch (RuntimeException | LinkageError error) {
            pool(child);
            throw error;
        }
    }

    @Override public void release(Source source,ViewGroup tile,Runnable detach) {
        // Stop forwarding before detach. View.post on a detached view waits
        // for its next attachment, potentially under a different tile ID.
        boolean owned=updates.release(source,tile);
        detach.run();
        if (!owned) return;
        try {
            if (current(source.holder())==source.tile()) {
                Object latest=call(state,source.tile());
                if (latest!=null) call(changed,source.holder(),latest);
            }
        } finally {
            // Already posted native state updates must drain before this view
            // can be obtained for another member, including a different user.
            main.post(()->pool(tile));
        }
    }

    private void pool(ViewGroup tile) {
        if (tile.getParent()!=null) return;
        try { call(recycle,cache,tile); }
        catch (RuntimeException | LinkageError unsupported) { /* Drop this detached instance. */ }
    }
}
