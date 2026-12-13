package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static dev.howard.colorosenhance.icons.DynamicStatusEvents.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36, qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DynamicStatusEventsTest {
    private final Context context = RuntimeEnvironment.getApplication();
    public record Source(Drawable getIconDrawable) {}
    public record Model(Source getIconSource) {}

    @Test public void visibleTipUsesTheSameArtworkEvenWithoutContainerState() {
        var host = new ImageView(context) {
            public int getVisibleState() { return 2; }
        };
        var signals = new StatusSignals(new android.os.Handler(android.os.Looper.getMainLooper()), () -> {});
        var painter = new StatusIconPainter(new IconArtwork(null), signals, new StackedSignalState());
        painter.styles = IconStyles.STOCK.preset(true);
        var item = new StatusIconPainter.Item(VOICE);
        var plan = painter.prepared(host,item,24);
        var out = Bitmap.createBitmap(plan.width(),24,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        assertFalse(painter.draw(canvas,host,item,plan));
        var tip = new com.oplus.systemui.statusbar.phone.dynamic.DynamicContentLayout(context);
        tip.addView(host);
        assertTrue(painter.draw(canvas,host,item,plan));
        tip.removeView(host);
        new LinearLayout(context).addView(host);
        assertFalse(painter.draw(canvas,host,item,plan));
    }

    @Test public void exactSenderAndSourceFollowBothViewsWithoutStickingToTheSlot() {
        assertEquals(VOICE,identify(MANAGER,2,"privacy_noise"));
        assertNull(identify(MANAGER,2,null));
        assertNull(identify("other",2,"privacy_noise"));
        assertNull(identify(MANAGER,1,"privacy_noise"));
        assertNull(identify(MANAGER,2,"privacy_call"));
        Drawable icon = new ColorDrawable(Color.WHITE);
        remember(icon,VOICE);
        Model tip = new Model(new Source(icon)), persistent = new Model(new Source(icon));
        Model other = new Model(new Source(new ColorDrawable(Color.WHITE)));
        assertEquals(VOICE,resolve(tip));
        assertNull(resolve(other));
        var first = new ImageView(context);
        var second = new ImageView(context);
        assertEquals(VOICE,bind(first,GROUP,resolve(tip)));
        assertEquals(VOICE,bind(second,GROUP,resolve(persistent)));
        var cfg = StatusIconConfig.from(Map.of("enabled",true,"hidden."+VOICE,true));
        assertTrue(suppressTip(cfg,GROUP,resolve(tip)));
        assertFalse(suppressTip(cfg,GROUP,resolve(other)));
        assertFalse(suppressTip(cfg,"privacy_call",resolve(tip)));
        assertEquals(GROUP,bind(first,GROUP,resolve(other)));
        assertFalse(cfg.hidden(first,GROUP,"HOME"));
        assertTrue(cfg.hidden(second,GROUP,"HOME"));
        assertFalse(cfg.hidden(second,"privacy_call","HOME"));
        assertEquals(VOICE,artwork(second,GROUP));
        assertEquals(GROUP,artwork(first,GROUP));
        var only = StatusIconConfig.from(Map.of("enabled",true,"shade_only."+VOICE,true,"shade_animation",1));
        assertTrue(only.shade(second,GROUP));
        assertTrue(only.reveals(second,GROUP));
        assertFalse(only.shade(first,GROUP));
        assertFalse(only.hidden(second,GROUP,"QS"));
        assertTrue(suppressTip(only,GROUP,VOICE));
        assertFalse(suppressTip(only,GROUP,null));
        var all = StatusIconConfig.from(Map.of("enabled",true,"hidden."+GROUP,true));
        assertTrue(all.hidden(first,GROUP,"QS"));
        assertTrue(all.hidden(second,GROUP,"KEYGUARD"));
        assertTrue(suppressTip(all,GROUP,null));
    }

    @Test public void everyKnownDynamicSymbolHasARealMaskAndKeepsItsOwnImports() throws Exception {
        var art = new IconArtwork(null);
        var ios = IconStyles.STOCK.preset(true);
        for (String key : List.of(VOICE,"privacy_call","scenario_assistant","secure_pay","stealth_mode")) {
            assertTrue(ios.style(key).ios());
            var mark = art.mark(context,ios,key,"default",false);
            assertNotNull(key,mark);
            var out = Bitmap.createBitmap(80,48,Bitmap.Config.ARGB_8888);
            mark.draw(new Canvas(out),new RectF(0,0,40*mark.aspect(),40),Color.WHITE);
            int visible = 0;
            for (int i=0;i<80;i++) for (int j=0;j<48;j++) if (Color.alpha(out.getPixel(i,j))>120) visible++;
            assertTrue(key+" "+visible,visible>250 && visible<2300);
            assertTrue(suppressTip(StatusIconConfig.from(Map.of("enabled",true,"hidden."+key,true)),key,null));
        }
        assertNull(art.mark(context,ios,GROUP,"default",false));
        assertTrue(IconStyleCatalog.matches(GROUP,"人声突显"));
        try (var input = getClass().getResourceAsStream("/icon-parts/bluetooth-main.svg")) {
            var svg = IconImport.read(input,false);
            var options = ios.withImage(VOICE,"default",svg).withStyle(VOICE,new IconStyles.Style(true,133,1,2,-1));
            assertEquals(options,IconStyles.from(Map.of(IconStyles.KEY,options.encode())));
            assertEquals("已导入 SVG",IconStyleCatalog.source(options,VOICE,"default"));
            assertNull(options.image(GROUP,"default"));
            assertEquals(133,options.style(VOICE).size());
            assertEquals(100,options.style(GROUP).size());
            assertSame(art.mark(context,options,VOICE,"default",false),
                    art.mark(context,options.preset(false),VOICE,"default",false));
        }
    }

    @Test public void hiddenIsPermanentAcrossPanelsAndOnlySuppressesNativeVisibility() throws Exception {
        var prefs = new HashMap<String,Object>(Map.of("enabled",true,"hidden.network_speed",true,
                "shade_only.network_speed",true,"hidden.clock",true,"hidden.battery",true));
        var cfg = StatusIconConfig.from(prefs);
        assertEquals(2,cfg.display("network_speed"));
        assertFalse(cfg.shadeOnly().contains("network_speed"));
        assertFalse(StatusIconConfig.validValue("hidden.",true));
        assertFalse(StatusIconConfig.validValue("hidden.clock",1));
        var visibility = new IconVisibility(() -> StatusIconConfig.from(prefs));
        var group = new LinearLayout(context);
        var icon = new IconVisibilityCloudSpaceTest.NativeIcon(context);
        group.addView(icon);
        visibility.icon(icon,"network_speed",IconReflection.method(icon.getClass(),"isIconVisible"),
                IconReflection.method(icon.getClass(),"isIconBlocked"));
        for (String location : List.of("HOME","QS","SHADE_CARRIER_GROUP","KEYGUARD")) {
            visibility.group(group,location);
            for (boolean seamless : List.of(false,true)) {
                visibility.seamless(seamless);
                for (float p : new float[]{0,.5f,1}) {
                    visibility.fraction(p);
                    visibility.keyguardFraction(p);
                    assertFalse(visibility.visible(icon,"network_speed",true));
                    assertEquals(0,visibility.mirrored(icon).alpha(),0);
                }
            }
        }
        prefs.put("keyguard_follow",false);
        assertTrue(visibility.visible(icon,"network_speed",true));
        assertFalse(visibility.visible(icon,"network_speed",false));
        var clock = new TextView(context);
        var battery = new ImageView(context);
        visibility.panelClock(clock);
        visibility.special(battery,"battery","HOME");
        assertEquals(View.GONE,clock.getVisibility());
        assertEquals(View.GONE,battery.getVisibility());
        assertEquals(View.GONE,visibility.visibility(battery,View.INVISIBLE));
        prefs.put("enabled",false);
        visibility.refresh();
        assertEquals(View.VISIBLE,clock.getVisibility());
        assertEquals(View.INVISIBLE,battery.getVisibility());
    }
}
