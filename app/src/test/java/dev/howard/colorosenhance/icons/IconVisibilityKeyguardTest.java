package dev.howard.colorosenhance.icons;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class)
public class IconVisibilityKeyguardTest {
    private final Map<String,Object> prefs=new HashMap<>(Map.of("enabled",true,"shade_only.network_speed",true));
    private final IconVisibility adapter=new IconVisibility(()->StatusIconConfig.from(prefs));
    private final Context context=RuntimeEnvironment.getApplication();
    private final LinearLayout row=new LinearLayout(context);
    private final NativeIcon speed=new NativeIcon(context),wifi=new NativeIcon(context);
    private void setup(NativeIconPolicy policy) throws Exception {
        row.addView(speed);row.addView(wifi);speed.layout(0,0,28,20);wifi.layout(28,0,48,20);
        adapter.group(row,"KEYGUARD",policy);register(speed,"network_speed");register(wifi,"wifi");adapter.seamless(true);
    }
    private void register(NativeIcon view,String slot) throws Exception {
        adapter.icon(view,slot,IconReflection.method(NativeIcon.class,"isIconVisible"),IconReflection.method(NativeIcon.class,"isIconBlocked"));
    }
    private IconDrawPlan.Transform draw(View child) {
        var frame=adapter.begin(row);try{return adapter.transform(row,child);}finally{adapter.end(frame);}
    }
    @Test public void defaultOnLockscreenSelectionFollowsPanelProgressAndCanRestoreStockImmediately() throws Exception {
        setup(new NativeIconPolicy(List.of(),true));
        for(float progress:new float[]{0,.4f,1,.4f,0}) {adapter.keyguardFraction(progress);assertEquals(progress,draw(speed).alpha(),0);}
        speed.state=2;assertEquals(0,draw(speed).alpha(),0); // Includes the native disappearance animation.
        prefs.put("keyguard_follow",false);assertEquals(IconDrawPlan.Transform.NONE,draw(speed));
        assertEquals(View.VISIBLE,speed.getVisibility());assertEquals(2,speed.state);
    }
    @Test public void systemHiddenIconRemainsHiddenAfterPullDownAndUsesTheLiveUserList() throws Exception {
        Set<String> hidden=new HashSet<>(Set.of("wifi"));setup(new NativeIconPolicy(List.of(hidden),true));
        adapter.keyguardFraction(1);assertEquals(0,draw(wifi).alpha(),0);assertEquals(20,draw(speed).dx(),0);
        hidden.clear();assertEquals(IconDrawPlan.Transform.NONE,draw(wifi));
        assertEquals(View.VISIBLE,wifi.getVisibility());
    }
    @Test public void bluetoothConditionsRemainPermanentAndDoNotAffectKeyguardWhenOptedOut() throws Exception {
        setup(new NativeIconPolicy(List.of(),true));register(wifi,"bluetooth");prefs.put("bluetooth_mode",2);
        adapter.bluetooth(new StatusIconConfig.BluetoothState(true,true,false));adapter.keyguardFraction(1);
        assertEquals(0,draw(wifi).alpha(),0);assertTrue(adapter.visible(wifi,"bluetooth",true));
        prefs.put("keyguard_follow",false);assertEquals(IconDrawPlan.Transform.NONE,draw(wifi));
        prefs.put("keyguard_follow",true);adapter.bluetooth(new StatusIconConfig.BluetoothState(true,true,true));
        assertEquals(IconDrawPlan.Transform.NONE,draw(wifi));
        adapter.bluetooth(StatusIconConfig.BluetoothState.unknown());assertEquals(IconDrawPlan.Transform.NONE,draw(wifi));
    }
    @Test public void unknownAndNonUserNativeExclusionsDoNotGrantExtraLockscreenOwnership() throws Exception {
        setup(new NativeIconPolicy(List.of(Set.of(),Set.of("network_speed")),true));
        assertEquals(IconDrawPlan.Transform.NONE,draw(speed));
        adapter.group(row,"KEYGUARD",new NativeIconPolicy(List.of(),false));assertEquals(IconDrawPlan.Transform.NONE,draw(speed));
    }
    @Test public void specialTopClockIsScopedToKeyguardAndDoesNotTouchTheLargeClock() {
        var top=new LinearLayout(context);View clock=new View(context),carrier=new View(context),largeClock=new View(context);
        top.addView(clock);top.addView(carrier);clock.layout(0,0,30,20);carrier.layout(30,0,80,20);
        prefs.put("shade_only.clock",true);adapter.special(clock,"clock","KEYGUARD");adapter.seamless(true);
        var frame=adapter.begin(top);assertEquals(0,adapter.transform(top,clock).alpha(),0);adapter.end(frame);
        assertEquals(IconDrawPlan.Transform.NONE,adapter.mirrored(largeClock));assertEquals(View.VISIBLE,largeClock.getVisibility());
        prefs.put("keyguard_follow",false);frame=adapter.begin(top);assertEquals(IconDrawPlan.Transform.NONE,adapter.transform(top,clock));adapter.end(frame);
    }
    @Test public void stockClockHideListDoesNotHideTheCarrierWithDefaultModuleSettings() {
        prefs.clear();
        prefs.put("enabled", true);
        var hidden = new HashSet<String>();
        adapter.group(row, "KEYGUARD", new NativeIconPolicy(List.of(hidden), true));
        var start = new LinearLayout(context);
        var shared = new RelativeLayout(context);
        var carrier = new TextView(context);
        var clock = new TextView(context);
        start.addView(shared);
        shared.addView(carrier);
        shared.addView(clock);
        shared.layout(0, 0, 180, 30);
        carrier.layout(0, 0, 180, 30);
        clock.layout(0, 0, 60, 30);
        clock.setVisibility(View.INVISIBLE);
        adapter.seamless(true);
        adapter.special(clock, "clock", "KEYGUARD");
        assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(shared));

        hidden.add("clock");
        for (boolean follow : new boolean[]{true, false, true}) {
            if (follow) prefs.remove("keyguard_follow");
            else prefs.put("keyguard_follow", false);
            adapter.refresh();
            for (int state : new int[]{View.INVISIBLE, View.VISIBLE}) {
                clock.setVisibility(state);
                assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(shared));
                assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(carrier));
                if (state == View.VISIBLE) assertEquals(follow ? 0 : 1, adapter.mirrored(clock).alpha(), 0);
            }
        }
        hidden.clear();
        assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(clock));
    }

    @Test public void overlayClockRulesNeverMoveOrFadeOtherLockscreenContent() {
        var start = new LinearLayout(context);
        var shared = new RelativeLayout(context);
        var clock = new TextView(context);
        var carrier = new TextView(context);
        start.addView(shared);
        shared.addView(clock);
        shared.addView(carrier);
        shared.layout(0, 0, 180, 30);
        clock.layout(0, 0, 60, 30);
        carrier.layout(12, 0, 180, 30);
        adapter.seamless(true);
        adapter.special(clock, "clock", "KEYGUARD");
        prefs.put("shade_only.clock", true);
        for (float progress : new float[]{0, .5f, 1, 0}) {
            adapter.keyguardFraction(progress);
            assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(shared));
            assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(carrier));
            assertEquals(progress, adapter.mirrored(clock).alpha(), 0);
        }
        prefs.put("hidden.clock", true);
        adapter.refresh();
        assertEquals(View.GONE, clock.getVisibility());
        assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(shared));
        assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(carrier));
        prefs.put("keyguard_follow", false);
        adapter.refresh();
        assertEquals(View.VISIBLE, clock.getVisibility());
        assertEquals(IconDrawPlan.Transform.NONE, adapter.mirrored(clock));
    }
    @Test public void separatelyWrappedLockscreenBatteryRespectsOptOutAndUsesTheSameProgress() {
        var parent=new FrameLayout(context);var icons=new LinearLayout(context);var wrapper=new FrameLayout(context);var battery=new View(context);
        parent.addView(icons);parent.addView(wrapper);wrapper.addView(battery);
        icons.layout(0,0,100,20);wrapper.layout(100,0,130,20);battery.layout(0,0,30,20);
        prefs.put("shade_only.battery",true);adapter.panelBattery(icons,battery,"KEYGUARD");adapter.seamless(true);adapter.keyguardFraction(.5f);
        var frame=adapter.begin(parent);assertEquals(.5f,adapter.transform(parent,wrapper).alpha(),0);adapter.end(frame);
        prefs.put("keyguard_follow",false);frame=adapter.begin(parent);assertEquals(IconDrawPlan.Transform.NONE,adapter.transform(parent,wrapper));adapter.end(frame);
        assertEquals(View.VISIBLE,battery.getVisibility());
    }
    @Test public void masterOffAndFallbackRetainLatestNativeVisibility() throws Exception {
        setup(new NativeIconPolicy(List.of(Set.of("wifi")),true));adapter.seamless(false);
        assertFalse(adapter.visible(wifi,"wifi",true));assertFalse(adapter.visible(speed,"network_speed",true));
        prefs.put("keyguard_follow",false);assertTrue(adapter.visible(wifi,"wifi",true));assertTrue(adapter.visible(speed,"network_speed",true));
        prefs.put("keyguard_follow",true);prefs.put("enabled",false);assertTrue(adapter.visible(wifi,"wifi",true));
        assertEquals(IconDrawPlan.Transform.NONE,draw(speed));
    }
    @Test public void fullHeightLockscreenWindowIsNotTreatedAsAnOpenedNotificationCenter() throws Exception {
        setup(new NativeIconPolicy(List.of(),true));adapter.fraction(1);
        assertEquals(0,draw(speed).alpha(),0);
        adapter.keyguardFraction(.6f);assertEquals(.6f,draw(speed).alpha(),0);
        adapter.fraction(0);assertEquals(.6f,draw(speed).alpha(),0);
        adapter.keyguardFraction(0);assertEquals(0,draw(speed).alpha(),0);
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void leftGlyphDrawsAfterCarrierAndOnlyUsesControlProgress() throws Exception {
        try (var screen = Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
            var root = new FrameLayout(screen.get());
            var start = new FrameLayout(screen.get());
            View carrier = new View(screen.get());
            root.addView(start);start.addView(carrier);root.addView(row);
            screen.get().setContentView(root);
            setup(new NativeIconPolicy(List.of(),true));
            root.layout(0,0,600,40);start.layout(10,0,250,40);carrier.layout(0,0,70,30);
            row.layout(350,0,500,40);speed.layout(0,0,28,20);wifi.layout(30,0,50,20);
            prefs.putAll(Map.of("order_enabled",true,"order_layout","v1|network_speed|wifi","shade_animation",1));
            speed.setBackgroundColor(android.graphics.Color.RED);
            adapter.lockOrder.register(root,start,carrier,null,null,null);
            adapter.fraction(1);
            var image=android.graphics.Bitmap.createBitmap(600,40,android.graphics.Bitmap.Config.ARGB_8888);
            var canvas=new android.graphics.Canvas(image);
            int left=Math.round(80+4*context.getResources().getDisplayMetrics().density);
            for(float p:new float[]{0,.5f,1,.5f,0}) {
                adapter.keyguardFraction(p);
                root.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(0,draw(speed).alpha(),0);
                assertEquals(130,wifi.getX()+draw(wifi).dx(),.1);
                image.eraseColor(0);
                adapter.drawOrderedLeft(root,canvas);
                assertEquals(Math.round(255*p),android.graphics.Color.alpha(image.getPixel(left+22,10)),1);
                assertEquals(p==1?255:0,android.graphics.Color.alpha(image.getPixel(left+5,10)));
            }
            prefs.put("keyguard_follow",false);
            adapter.refresh();
            root.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(adapter.reveal(speed));
            image.eraseColor(0);
            adapter.drawOrderedLeft(root,canvas);
            assertEquals(android.graphics.Color.RED,image.getPixel(left+4,10));
            prefs.put("keyguard_order",false);
            adapter.refresh();
            root.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(IconDrawPlan.Transform.NONE,draw(wifi));
            assertEquals(IconDrawPlan.Transform.NONE,draw(speed));
            image.recycle();
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void controlCenterMirrorKeepsLeftIconWhileLockContentIsTransparentInBothDirections() throws Exception {
        try (var screen = Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
            var root = new FrameLayout(screen.get());
            var content = new FrameLayout(screen.get());
            var start = new FrameLayout(screen.get());
            var carrier = new View(screen.get());
            var area = new FrameLayout(screen.get());
            var fake = new FrameLayout(screen.get());
            screen.get().setContentView(root);
            root.addView(content);
            content.addView(start);
            start.addView(carrier);
            content.addView(area);
            area.addView(row);
            setup(new NativeIconPolicy(List.of(), true));
            root.layout(0,0,600,40);
            content.layout(0,0,600,40);
            start.layout(10,0,250,40);
            carrier.layout(4,0,74,30);
            area.layout(350,0,500,40);
            row.layout(0,0,150,40);
            speed.layout(0,0,28,20);
            wifi.layout(30,0,50,20);
            prefs.putAll(Map.of("order_enabled",true,"order_layout","v1|wifi|network_speed"));
            wifi.setBackgroundColor(android.graphics.Color.RED);
            adapter.lockOrder.register(root,start,carrier,null,null,area);
            adapter.lockOrder.mirror(fake,carrier);
            var image=android.graphics.Bitmap.createBitmap(600,40,android.graphics.Bitmap.Config.ARGB_8888);
            var canvas=new android.graphics.Canvas(image);
            int x=Math.round(84+4*context.getResources().getDisplayMetrics().density)+5;
            for(float progress : new float[]{0,.05f,.35f,1,.35f,.05f,0}) {
                boolean handoff = progress > 0 && progress < 1;
                content.setAlpha(progress == 0 ? 1 : 0);
                adapter.keyguardFraction(progress);
                root.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(0,draw(wifi).alpha(),0);
                image.eraseColor(0);
                adapter.drawOrderedLeft(root,canvas);
                assertEquals(progress == 0 ? 255 : 0, android.graphics.Color.alpha(image.getPixel(x,10)));
                if (!handoff) continue;
                // The carrier copy starts at the original text origin, outside the faded container.
                image.eraseColor(0);
                adapter.drawOrderedLeft(fake,canvas);
                assertEquals(255,android.graphics.Color.alpha(image.getPixel(x-14,10)));
                row.setAlpha(.5f);
                wifi.setTransitionAlpha(.5f);
                image.eraseColor(0);
                adapter.drawOrderedLeft(fake,canvas);
                assertEquals(64,android.graphics.Color.alpha(image.getPixel(x-14,10)),1);
                row.setAlpha(1);
                wifi.setTransitionAlpha(1);
            }
            adapter.lockOrder.mirror(fake,null);
            image.eraseColor(0);
            adapter.drawOrderedLeft(fake,canvas);
            assertEquals(0,android.graphics.Color.alpha(image.getPixel(x-14,10)));
            image.recycle();
        }
    }

    @Test public void keyguardPositionsRespectCutoutAndFixedBatteryEdge() {
        var order=new IconOrder(List.of("volume","alarm_clock"),List.of("wifi","mobile"));
        var cells=List.of(new IconOrderPlan.Cell(0,"mobile",39,false),new IconOrderPlan.Cell(1,"wifi",30,false),
                new IconOrderPlan.Cell(2,"volume",23,false),new IconOrderPlan.Cell(3,"alarm_clock",21,false));
        var plan=KeyguardIconOrder.positions(order,cells,80,111,180,300);
        assertEquals(80,plan.get(2).left(),0);
        assertFalse(plan.containsKey(3));
        assertEquals(231,plan.get(1).left(),0);
        assertEquals(261,plan.get(0).left(),0);
    }

    public static class NativeIcon extends View {
        int state;
        NativeIcon(Context context){super(context);}
        public boolean isIconVisible(){return true;}
        public boolean isIconBlocked(){return false;}
        public int getVisibleState(){return state;}
    }
}
