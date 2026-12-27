package dev.lsposed.fluidcloud;

import static dev.howard.colorosenhance.notifications.NotificationFolders.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.app.Notification;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class,qualifiers="zh-rCN")
public class NotificationFolderIndexTest {
    private final Application context=RuntimeEnvironment.getApplication();
    private final Folder a=new Folder("a","物流","",true,Summary.APP_COUNT,NONE);
    private final Folder b=new Folder("b","工作","",true,Summary.COUNT,NONE);
    private final NotificationFolders config=new NotificationFolders(true,List.of(BUILTIN,b,a),NONE);
    private StatusBarNotification item(int id,String group,boolean summary) {
        Notification n=new Notification.Builder(context,"channel")
            .setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle("包裹通知")
            .setGroup(group).setGroupSummary(summary).build();
        return new StatusBarNotification(context.getPackageName(),context.getPackageName(),id,null,12345,0,0,n,
            android.os.Process.myUserHandle(),id);
    }
    private Folder always(Folder folder, boolean enabled) {
        return new Folder(folder.id(),folder.name(),folder.glyph(),enabled,folder.summary(),folder.rule(),
                folder.includeNonClearable(),folder.icon(),true);
    }

    @Test public void sidebarCanConsistEntirelyOfEmptyDestinations() {
        var folders = new NotificationFolders(true,List.of(always(b,false),always(a,true),always(BUILTIN,true)),NONE);
        var empty = NotificationFolderIndex.partition(folders,List.of(),Map.of(),Map.of());
        assertEquals(List.of("a",CLOUD),empty.sections().stream().map(NotificationFolderIndex.Section::id).toList());
        assertNull(empty.section("b"));
        assertEquals("0 个应用",empty.section("a").label(context));
        assertTrue(empty.section(CLOUD).sources().isEmpty());
        assertTrue(empty.destinations().isEmpty());
        assertTrue(empty.mixedGroups().isEmpty());
        assertSame(NotificationFolderIndex.EMPTY, NotificationFolderIndex.partition(
                new NotificationFolders(false, folders.folders(), NONE),List.of(),Map.of(),Map.of()));
        assertSame(NotificationFolderIndex.EMPTY, NotificationFolderIndex.partition(config,List.of(),Map.of(),Map.of()));
    }

    @Test public void lastRemovalKeepsPositionAndAnEmptyPageCannotClearOtherFolders() {
        var folders = new NotificationFolders(true,List.of(always(b,true),BUILTIN,a),NONE);
        var x = item(1,"g",false);
        var y = item(2,"g",false);
        var summary = item(3,"g",true);
        var live = List.of(x,y,summary);
        var before = NotificationFolderIndex.partition(folders,live,Map.of("a",List.of(x),"b",List.of(y)),
                Map.of(x.getKey(),"a",y.getKey(),"b"));
        var after = NotificationFolderIndex.partition(folders,List.of(x,summary),Map.of("a",List.of(x)),
                Map.of(x.getKey(),"a"));
        assertEquals(before.sections().stream().map(NotificationFolderIndex.Section::id).toList(),
                after.sections().stream().map(NotificationFolderIndex.Section::id).toList());
        assertEquals("1 条",before.section("b").label(context));
        var empty = after.section("b");
        assertEquals("0 条",empty.label(context));
        assertTrue(empty.keys().isEmpty() && empty.groups().isEmpty());
        assertTrue(NotificationScopedClear.allowedKeys(live,empty.keys(),true).isEmpty());
        assertEquals(Map.of(x.getKey(),"a"),after.destinations());
        assertNull(after.section(CLOUD));
    }

    @Test public void mixedGroupKeepsNoCrossPageSummaryAndCountsOnlyChildren() {
        var x=item(1,"g",false); var y=item(2,"g",false); var z=item(3,null,false); var summary=item(4,"g",true);
        var result=NotificationFolderIndex.partition(config,List.of(x,y,z,summary),
                Map.of("a",List.of(x,z),"b",List.of(y)),Map.of(x.getKey(),"a",y.getKey(),"b",z.getKey(),"a"));
        assertEquals(List.of("b","a"),result.sections().stream().map(NotificationFolderIndex.Section::id).toList());
        assertEquals(Set.of(x.getGroupKey()),result.mixedGroups());
        assertTrue(result.section("a").groups().isEmpty());
        assertEquals(Set.of(x.getKey(),z.getKey()),result.section("a").keys());
        assertEquals("1 个应用",result.section("a").label(context));
        assertEquals("1 条",result.section("b").label(context));
        assertSame(z,result.section("a").members().getFirst());
        assertFalse(result.destinations().containsKey(summary.getKey()));
    }
    @Test public void noGlobalClearThroughSummaryWhenChildMovesOrIsReposted() {
        var x=item(1,"g",false); var y=item(2,"g",false); var summary=item(3,"g",true);
        var original=Map.of(x.getKey(),x,y.getKey(),y,summary.getKey(),summary);
        var partition=Set.of(x.getKey(),y.getKey());
        var live=List.of(x,y,summary);
        var allowed=NotificationScopedClear.allowedKeys(live,partition,true);
        assertTrue(allowed.contains(summary.getKey()));
        assertEquals(Set.of(x.getKey()),NotificationScopedClear.remaining(allowed,original,live,Set.of(x.getKey()),true));
        assertEquals(Set.of(x.getKey()),NotificationScopedClear.remaining(allowed,original,
                List.of(x,item(2,"g",false),summary),partition,true));
        assertEquals(partition,NotificationScopedClear.remaining(allowed,original,
                List.of(x,y,item(4,"g",false),summary),partition,true));
    }
    @Test public void mainPageCannotClearOtherPagesOrNewArrivals() {
        var x=item(1,null,false); var y=item(2,null,false); var z=item(3,null,false);
        var allowed=NotificationScopedClear.allowedKeys(List.of(x,y),Set.of(y.getKey()),false);
        assertEquals(Set.of(x.getKey()),allowed);
        assertTrue(NotificationScopedClear.remaining(allowed,Map.of(x.getKey(),x,y.getKey(),y),
                List.of(x,y,z),Set.of(x.getKey()),false).isEmpty());
    }
    private String match(StatusBarNotification item,Field field,int serial,String... values) {
        var folder=new Folder("a","夹","",true,Summary.COUNT,
                new Rule(field,Op.EQUALS,false,List.of(values),List.of()));
        return NotificationFolderIndex.resolve(new NotificationFolders(false,List.of(BUILTIN,folder),NONE),
                item,serial,2,2,false, NotificationCloudRules.Original.KEEP,item.getPostTime());
    }
    @Test public void ordinaryRoutingHonorsClonesChannelsAndProtectedNotifications() {
        var x=item(1,null,false);
        assertEquals("a",match(x,Field.CHANNEL,5,"5:"+context.getPackageName()+"/channel"));
        assertNull(match(x,Field.CHANNEL,-1,"5:"+context.getPackageName()+"/channel"));
        assertEquals("a",match(x,Field.CHANNEL,-1,"channel"));
        assertEquals("a",match(x,Field.CLONE,5));
        assertNull(match(x,Field.CLONE,-1));
        assertEquals("a",match(x,Field.SILENT,-1));
        assertEquals("a",match(x,Field.TITLE,-1,"包裹通知"));
        for(String category:List.of(Notification.CATEGORY_CALL,Notification.CATEGORY_ALARM,
                Notification.CATEGORY_TRANSPORT,Notification.CATEGORY_SYSTEM)) {
            x.getNotification().category=category;
            assertNull(match(x,Field.ALWAYS,-1));
        }
        x.getNotification().category=null;
        x.getNotification().extras.putString("oplusLiveAlertOptions","{}");
        assertNull(match(x,Field.ALWAYS,-1));
    }
    @Test public void nonClearableNotificationsRequirePerFolderOptInAndRemainProtected() {
        var item=item(7,null,false);
        item.getNotification().flags |= Notification.FLAG_NO_CLEAR;
        assertNull(match(item,Field.ALWAYS,-1));
        Rule all=new Rule(Field.ALWAYS,Op.EQUALS,false,List.of(),List.of());
        var first=new Folder("other","其他","",true,Summary.COUNT,all);
        var second=new Folder("pinned","常驻","",true,Summary.COUNT,all,true);
        var folders=new NotificationFolders(false,List.of(BUILTIN,first,second),NONE);
        assertEquals(folders,parse(folders.encode()));
        assertEquals("pinned",NotificationFolderIndex.resolve(folders,item,-1,2,2,false,
                NotificationCloudRules.Original.KEEP,item.getPostTime()));
        assertTrue(NotificationScopedClear.allowedKeys(List.of(item),Set.of(item.getKey()),true).isEmpty());
        item.getNotification().category=Notification.CATEGORY_CALL;
        assertNull(NotificationFolderIndex.resolve(folders,item,-1,2,2,false,
                NotificationCloudRules.Original.KEEP,item.getPostTime()));
    }
    @Test public void progressKeepsFirstArrivalButRepostingAnIdStartsANewClock() {
        var session=new NotificationFolderIndex.Session();
        Object original=new Object(), repost=new Object();
        assertEquals(10L,session.time("a",original,10));
        assertEquals(10L,session.time("a",original,15));
        session.invalidate();
        assertEquals(10L,session.time("a",original,19));
        assertEquals(30L,session.time("a",repost,30));
        session.remove("a");
        assertEquals(50L,session.time("a",repost,50));
        session.retain(List.of());
        assertEquals(60L,session.time("a",repost,60));
    }
    static class Legacy {
        String buildNodeSpec(Object node,List<?> entries,List<?> sections) { return ""; }
        List<?> includeOplusAutoGroupToDismiss(List<?> rows,java.util.Collection<?> children) { return rows; }
    }
    static class Current extends Legacy {
        String buildNodeSpec(Object node,List<?> entries,Map<?,?> sections) { return ""; }
        List<?> includeOplusAutoGroupToDismiss(List<?> rows,java.util.Collection<?> children,Map<?,?> groups) { return rows; }
    }
    @Test public void selectOneRenderAndClearContractForEachLayout() throws Exception {
        assertEquals(List.class,NotificationCloudPresentation.renderMethod(Legacy.class,String.class,Object.class).getParameterTypes()[2]);
        assertEquals(Map.class,NotificationCloudPresentation.renderMethod(Current.class,String.class,Object.class).getParameterTypes()[2]);
        assertEquals(2,NotificationScopedClear.expandMethod(Legacy.class).getParameterCount());
        assertEquals(3,NotificationScopedClear.expandMethod(Current.class).getParameterCount());
        assertThrows(NoSuchMethodException.class,()->NotificationScopedClear.expandMethod(Object.class));
        assertThrows(NoSuchMethodException.class,()->NotificationCloudPresentation.renderMethod(Object.class,String.class,Object.class));
    }
    @Test public void railNeverReturnsAnOutOfBoundsSelection() {
        assertEquals(0,NotificationFolderGesture.slot(-20,46,4));
        assertEquals(1,NotificationFolderGesture.slot(46,46,4));
        assertEquals(3,NotificationFolderGesture.slot(160,46,4));
        assertEquals(4,NotificationFolderGesture.slot(350,46,4));
    }
    @Test public void expansionFollowsThePanelBeforeFocusAndOnReversal() {
        class State { float mExpansionFraction; }
        class Stack extends View {
            final State mAmbientState = new State();
            Stack() { super(context); }
        }
        var stack = new Stack();
        var surface = new NotificationFolderSurface(stack);
        for (float fraction : new float[]{0f,.25f,.64f,.49f,1f}) {
            stack.mAmbientState.mExpansionFraction = fraction;
            assertEquals(fraction,surface.progress(false),0f);
        }
        stack.mAmbientState.mExpansionFraction = Float.NaN;
        assertEquals(0f,surface.progress(false),0f);
        assertEquals(1f,surface.progress(true),0f);
        var legacy = new NotificationFolderSurface(new View(context));
        assertEquals(0f,legacy.progress(false),0f);
        assertEquals(1f,legacy.progress(true),0f);
    }
    @Test public void edgeMaterialDoesNotWidenTheTouchTarget() {
        var strip = new FrameLayout(context);
        NotificationFolderSurface.background(strip,true);
        int width = Math.round(14*context.getResources().getDisplayMetrics().density);
        strip.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY));
        strip.layout(0,0,width,320);
        var surface = strip.getChildAt(0);
        assertNotNull(surface.getBackground());
        assertTrue(surface.getLeft()<0);
        assertEquals(width,surface.getRight());
        assertEquals(width,strip.getWidth());
        assertFalse(surface.isClickable());
    }
    @Test @Config(qualifiers="en-rUS")
    public void englishFolderDetailsCountAppsAndKeepCustomNames() {
        var detail = new NotificationFolderDetail(context,true);
        detail.setLayoutParams(new FrameLayout.LayoutParams(900,270));
        var items = List.of(item(1,null,false),item(2,null,false));
        var section = new NotificationFolderIndex.Section(b,items,Set.of(),Set.of());
        detail.bind(section,2);
        assertEquals("2 notifications", section.label(context));
        var views = new java.util.ArrayList<View>();
        detail.findViewsWithText(views, "工作", View.FIND_VIEWS_WITH_TEXT);
        detail.findViewsWithText(views, "2 notifications · 1 app", View.FIND_VIEWS_WITH_TEXT);
        assertEquals(2, views.size());
        detail.bind(null,1);
        assertEquals("Notification Panel", ((TextView)views.get(0)).getText().toString());
        assertEquals("1 folder", ((TextView)views.get(1)).getText().toString());
    }

    @Test public void previewCountsUniqueAppsAndDropsFolderContentsOnReturn() {
        var card = new NotificationFolderDetail(context,true);
        card.setLayoutParams(new FrameLayout.LayoutParams(900,270));
        var items = List.of(item(1,null,false),item(2,null,false));
        card.bind(new NotificationFolderIndex.Section(b,items,Set.of(),Set.of()),2);
        var labels = new java.util.ArrayList<View>();
        card.findViewsWithText(labels,"工作",View.FIND_VIEWS_WITH_TEXT);
        card.findViewsWithText(labels,"2 条通知 · 1 个应用",View.FIND_VIEWS_WITH_TEXT);
        assertEquals(2,labels.size());
        card.bind(null,2);
        assertEquals("通知中心",((TextView)labels.get(0)).getText().toString());
        assertEquals("2 个收纳夹",((TextView)labels.get(1)).getText().toString());
        assertFalse(card.isClickable());
    }
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void iconsFitAvailableSpaceAndCountSurvivesRebinding() {
        var items=java.util.stream.IntStream.range(0,10).mapToObj(i->item(i,null,false)).toList();
        var icons=new Folder("i","测试","",true,Summary.ICONS,NONE);
        var title=new TextView(context);
        title.setText("很长的收纳夹名称".repeat(4));
        var view=new NativeNotificationCollectionEntry.SummaryView(context,title,0);
        view.bind(new NotificationFolderIndex.Section(icons,items,Set.of(),Set.of()));
        int cell=Math.round(26*context.getResources().getDisplayMetrics().density);
        view.measure(View.MeasureSpec.makeMeasureSpec(cell*6,View.MeasureSpec.AT_MOST),0);
        assertTrue(view.getMeasuredWidth()<=cell*3);
        TextView overflow=(TextView)view.getChildAt(view.getChildCount()-1);
        assertTrue(overflow.getText().toString().contains("+"));
        int longLabelWidth=view.getMeasuredWidth();
        title.setText("包");
        view.forceLayout();
        view.measure(View.MeasureSpec.makeMeasureSpec(cell*6,View.MeasureSpec.AT_MOST),0);
        assertTrue(view.getMeasuredWidth()>longLabelWidth);
        view.bind(new NotificationFolderIndex.Section(a,items,Set.of(),Set.of()));
        assertEquals(1,view.getChildCount());
        assertEquals("1 个应用",overflow.getText().toString());
    }
}
