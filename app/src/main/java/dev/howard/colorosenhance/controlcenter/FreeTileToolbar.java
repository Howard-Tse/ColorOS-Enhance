package dev.howard.colorosenhance.controlcenter;

import android.app.KeyguardManager;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.Collection;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** The split shade still has the stock editor, but hides the pencil and sizes
 * the add sheet for a single footer. Leave the portrait editor untouched. */
final class FreeTileToolbar {
    private static final String QS = "com.oplus.systemui.plugins.qs.";

    static final class Access {
        private final Method instance, power;
        private Method value;

        Access(ClassLoader loader) throws ReflectiveOperationException {
            var provider = Class.forName(QS+"OplusQSSpecialModeProvider",false,loader);
            instance = method(provider,"getInstance");
            power = method(provider,"getSuperPowerSaveMode");
        }

        boolean available() {
            try {
                var flow = call(power,call(instance,null));
                if (value == null) value = method(flow.getClass(),"getValue");
                return Boolean.FALSE.equals(call(value,flow));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    static Access install(ControlCenterModule module, ClassLoader loader, Collection<ControlCenterSession> sessions) {
        XposedInterface.HookHandle handle = null;
        try {
            var access = new Access(loader);
            var controller = Class.forName(QS+"quickentrance.popupwindow.OplusQSMoreButtonPopupWindowController",false,loader);
            var root = field(controller,"rootView");
            var show = method(controller,"showEdit$1");
            if (!View.class.isAssignableFrom(root.getType()) || show.getReturnType()!=void.class) return null;
            // Keep the native click, accessibility action and lock-screen handling.
            // Only substitute the split-mode branch that otherwise returns early.
            handle = module.hook(show).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                var owner = get(root,chain.getThisObject());
                for (var s:sessions) {
                    if (s.root!=owner || s.free==null || !s.free.canOpenEditor()) continue;
                    call(s.api.enterEdit,s.component,true);
                    return null;
                }
                return chain.proceed();
            });
            module.deoptimize(show);
            return access;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (handle!=null) handle.unhook();
            return null;
        }
    }

    private final View root, pencil, gear, add, done, settings;
    private final ViewGroup sheet;
    private final int[] point = new int[2];
    private boolean revealed;
    private View content;
    private int sheetHeight, contentHeight, appliedHeight;

    static FreeTileToolbar find(View root) {
        View pencil=FreeTileRow.find(root,"qs_edit_button");
        View gear=FreeTileRow.find(root,"quicksettings_settings_button");
        View add=FreeTileRow.find(root,"add_tile_view");
        View done=FreeTileRow.find(root,"save_view_container");
        View settings=FreeTileRow.find(root,"qs_settings_btn");
        if (pencil==null || gear==null || add==null || done==null || settings==null
                || !(FreeTileRow.find(root,"oplus_qs_add_tile_panel") instanceof ViewGroup sheet)) return null;
        return new FreeTileToolbar(root,pencil,gear,add,done,settings,sheet);
    }

    FreeTileToolbar(View root, View pencil, View gear, View add, View done, View settings, ViewGroup sheet) {
        this.root=root;
        this.pencil=pencil;
        this.gear=gear;
        this.add=add;
        this.done=done;
        this.settings=settings;
        this.sheet=sheet;
    }

    boolean unlocked() {
        var lock=root.getContext().getSystemService(KeyguardManager.class);
        return lock!=null && !lock.isKeyguardLocked() && !lock.isDeviceLocked();
    }

    boolean visible() {
        return revealed && pencil.isShown() && pencil.isEnabled() && pencil.isClickable();
    }

    void reveal() {
        if (pencil.getVisibility()!=View.VISIBLE) {
            pencil.setVisibility(View.VISIBLE);
            revealed=true;
        }
    }

    boolean needsEntry() { return pencil.getVisibility()!=View.VISIBLE; }

    void arrange(int leftEdge, int rightEdge, boolean editing, boolean adding) {
        if (adding) fitSheet();
        else restoreSheet();
        if (editing || adding) {
            // Keep the toolbar in the side margins even as the panel scrolls.
            int right=(root.getWidth()+rightEdge)/2;
            int y=Math.round(done.getHeight()*.62f);
            if (leftEdge>=add.getWidth()) move(add,(leftEdge-add.getWidth())/2,y);
            if (root.getWidth()-rightEdge>=Math.max(done.getWidth(),settings.getWidth())) {
                move(done,right-done.getWidth()/2,y);
                move(settings,right-settings.getWidth()/2,y+done.getHeight()*3/2);
            }
        } else if (revealed && pencil.getWidth()>0 && gear.getHeight()>0) {
            gear.getLocationOnScreen(point);
            move(pencil,point[0]+(gear.getWidth()-pencil.getWidth())/2,point[1]+gear.getHeight()*3/2);
        }
    }

    private void move(View v,int x,int y) {
        if (v.getWidth()==0 || v.getVisibility()!=View.VISIBLE) return;
        v.getLocationOnScreen(point);
        if (point[0]!=x) v.offsetLeftAndRight(x-point[0]);
        if (point[1]!=y) v.offsetTopAndBottom(y-point[1]);
    }

    private void fitSheet() {
        if (sheet.getChildCount()!=1 || root.getHeight()==0) return;
        View child=sheet.getChildAt(0);
        int height=Math.round(root.getHeight()*.78f);
        if (content!=child) {
            restoreSheet();
            int original=child.getLayoutParams().height;
            if (original<=0 || original>=height) return;
            content=child;
            sheetHeight=sheet.getLayoutParams().height;
            contentHeight=original;
        }
        appliedHeight=height;
        resize(sheet,height);
        resize(child,height);
    }

    private static void resize(View view,int height) {
        var params=view.getLayoutParams();
        if (params.height!=height) {
            params.height=height;
            view.setLayoutParams(params);
        }
    }

    private void restoreSheet() {
        if (content==null) return;
        if (sheet.getLayoutParams().height==appliedHeight) resize(sheet,sheetHeight);
        if (content.getParent()==sheet && content.getLayoutParams().height==appliedHeight) resize(content,contentHeight);
        content=null;
    }

    void clear(boolean landscape) {
        restoreSheet();
        if (revealed && landscape) pencil.setVisibility(View.GONE);
        revealed=false;
        root.requestLayout();
    }
}
