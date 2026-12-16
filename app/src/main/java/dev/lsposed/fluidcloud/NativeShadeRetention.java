package dev.lsposed.fluidcloud;

import android.os.Bundle;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Only the capsule panel handler is filtered; notification/quick-settings state stays native. */
final class NativeShadeRetention {
    private final Method panel;
    private final Map<Object,Bundle> nativeInputs=new WeakHashMap<>();
    NativeShadeRetention(Method panel){this.panel=panel;}
    /** A null result for a non-null input means the plugin already received this zero. */
    Bundle filter(Object handler,Bundle original,boolean retain){
        if(original==null)return null;
        if(!retain){nativeInputs.remove(handler);return original;}
        Bundle previous = nativeInputs.put(handler,new Bundle(original));
        float fraction = original.getFloat("expandFraction", Float.NaN);
        if(Float.compare(fraction,0f)==0)return original;
        // Only the plugin sees a constant fraction. Preserve endpoints, branch
        // switches and unknown firmware payloads, and always save the real input.
        if (fraction > 0 && fraction < 1 && previous != null && samePull(previous, original))
            return null;
        Bundle copy=new Bundle(original);copy.putFloat("expandFraction",0f);return copy;
    }
    private static boolean samePull(Bundle previous, Bundle current) {
        float last = previous.getFloat("expandFraction", Float.NaN);
        if (!(last > 0 && last < 1) || !current.containsKey("expandFrom")) return false;
        int branch = current.getInt("expandFrom", -1);
        if (branch < 0 || branch != previous.getInt("expandFrom", -1)) return false;
        if (current.size() == 2 && previous.size() == 2) return true;
        return current.size() == 3 && previous.size() == 3
                && "onPanelExpandFractionChange".equals(current.getString("state"))
                && "onPanelExpandFractionChange".equals(previous.getString("state"));
    }
    void restore(){
        if(nativeInputs.isEmpty())return;
        Map<Object,Bundle> pending=new LinkedHashMap<>(nativeInputs);nativeInputs.clear();
        for(var entry:pending.entrySet())Reflect.call(panel,entry.getKey(),entry.getValue());
    }
}
