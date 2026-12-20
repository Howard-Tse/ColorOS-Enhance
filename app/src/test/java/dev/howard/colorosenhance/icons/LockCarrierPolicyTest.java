package dev.howard.colorosenhance.icons;

import android.app.Application;
import android.widget.TextView;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static dev.howard.colorosenhance.icons.LockCarrierPolicy.*;
import static dev.howard.colorosenhance.icons.LockCarrierPolicy.Form.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class)
public class LockCarrierPolicyTest {
    @Test public void dualSimOnlyShortensKnownNames() {
        assertEquals("移动|联通", compact("中国移动 | 中国联通"));
        assertEquals("电信｜广电", compact("中国电信｜中国广电"));
        assertEquals("Work SIM", compact("Work SIM"));
        assertEquals(DEFAULT, from(Map.of("enabled",true)));
        assertEquals(DEFAULT, from(Map.of("enabled",false,MODE,HIDE)));
    }
    @Test public void reserveRelocatedIconsBeforePickingCarrierLength() {
        assertEquals(FULL, DEFAULT.choose(false,false,10,50,120,60));
        assertEquals(FULL, DEFAULT.choose(true,false,170,50,120,60));
        assertEquals(SHORT, DEFAULT.choose(true,false,150,50,120,60));
        assertEquals(HIDDEN, DEFAULT.choose(true,false,100,50,120,60));
        assertEquals(FULL, new LockCarrierPolicy(AUTO,false).choose(true,false,150,50,120,60));
        assertEquals(SHORT, new LockCarrierPolicy(COMPACT,true).choose(false,false,150,50,120,60));
        assertEquals(FULL, new LockCarrierPolicy(WITH_CLOUD,true).choose(false,false,30,10,120,60));
        assertEquals(HIDDEN, new LockCarrierPolicy(WITH_CLOUD,true).choose(true,false,200,10,120,60));
        for(int mode=0;mode<MODES.size();mode++)
            assertEquals(FULL, new LockCarrierPolicy(mode,true).choose(true,true,0,50,120,60));
    }
    @Test public void overflowPreservesTheConfiguredPrefixAndDoesNotMoveIconsToTheOtherSide() {
        var order = new IconOrder(List.of("bluetooth","alarm_clock","wifi"),List.of("mobile"));
        var cells = List.of(new IconOrderPlan.Cell(1,"bluetooth",20,false),
                new IconOrderPlan.Cell(2,"alarm_clock",25,false),
                new IconOrderPlan.Cell(3,"wifi",10,false),
                new IconOrderPlan.Cell(4,"mobile",40,false));
        var plan = KeyguardIconOrder.positions(order,cells,8,42,160,240);
        assertTrue(plan.get(1).onLeft());
        assertEquals(8,plan.get(1).left(),0);
        assertFalse(plan.containsKey(2));
        assertFalse(plan.containsKey(3));
        assertEquals(200,plan.get(4).left(),0);
    }
    @Test public void hidingPreservesUpdatesAndSystemPromptsEvenDuringAnOverride() {
        var view = new TextView(RuntimeEnvironment.getApplication());
        view.setText("中国移动 | 中国联通");
        var label = new LockCarrierLabel(view);
        var before = view.getTransformationMethod();
        assertTrue(label.update(new LockCarrierPolicy(HIDE,true),true,50,0,4,false));
        assertEquals("",view.getTransformationMethod().getTransformation(view.getText(),view));
        view.setText("仅限紧急呼叫");
        assertEquals("仅限紧急呼叫", view.getTransformationMethod().getTransformation(view.getText(),view).toString());
        view.setText("中国电信");
        label.reset();
        assertEquals("中国电信",view.getText().toString());
        assertSame(before,view.getTransformationMethod());
    }

    @Test public void briefSpaceChangesDoNotFlashTheCarrierAndPromptsOverrideTheDelay() {
        var view = new TextView(RuntimeEnvironment.getApplication());
        view.setText("中国移动 | 中国联通");
        var label = new LockCarrierLabel(view);
        assertTrue(label.update(DEFAULT,true,0,40,4,true));
        assertTrue(label.hidden());
        assertFalse(label.update(DEFAULT,false,500,0,4,true));
        var looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
        looper.idleFor(java.time.Duration.ofMillis(160));
        assertFalse(label.update(DEFAULT,true,0,40,4,true));
        assertFalse(label.update(DEFAULT,false,500,0,4,true));
        looper.idleFor(java.time.Duration.ofMillis(100));
        assertFalse(label.update(DEFAULT,false,500,0,4,true));
        assertTrue(label.hidden());
        looper.idleFor(java.time.Duration.ofMillis(121));
        assertTrue(label.update(DEFAULT,false,500,0,4,true));
        assertFalse(label.active());
        assertTrue(label.update(DEFAULT,true,0,40,4,true));
        view.setText("无卡");
        assertTrue(label.update(DEFAULT,true,0,40,4,true));
        assertFalse(label.active());
        assertNull(view.getTransformationMethod());
    }
}
