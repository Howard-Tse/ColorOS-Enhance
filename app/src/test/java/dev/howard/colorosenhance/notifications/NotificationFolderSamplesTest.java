package dev.howard.colorosenhance.notifications;

import static dev.howard.colorosenhance.notifications.NotificationFolderSamples.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.BuildConfig;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="zh-rCN")
public class NotificationFolderSamplesTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final NotificationManager manager=app.getSystemService(NotificationManager.class);

    private List<StatusBarNotification> items() {
        return Arrays.asList(manager.getActiveNotifications());
    }
    private StatusBarNotification item(int index) {
        return items().stream().filter(it -> it.getId()==FIRST+index && identify(it)!=null).findFirst().orElseThrow();
    }
    private Result execute(Mode mode, Action action) {
        return NotificationFolderSamples.run(app,mode,action,0);
    }

    @Test public void railPreviewDoesNotChangeSavedConfigurationOrTakeOrdinaryNotifications() {
        var saved=NotificationFolders.DEFAULT;
        String before=saved.encode();
        assertEquals(Result.STARTED,execute(Mode.RAIL,Action.START));
        assertEquals(4,items().size());
        assertEquals(Mode.RAIL,current(app));
        var folders=overlay(saved,current(app));
        assertTrue(folders.rail());
        assertNull(exampleDestination(folders,item(0)));
        assertEquals("preview.work",exampleDestination(folders,item(1)));
        assertEquals("preview.work",exampleDestination(folders,item(2)));
        assertEquals("preview.delivery",exampleDestination(folders,item(3)));
        assertEquals(before,saved.encode());
        var quiet=manager.getNotificationChannel(CHANNEL);
        assertNull(quiet.getSound());
        assertFalse(quiet.shouldVibrate());
        for (var n:items()) {
            assertEquals(TIMEOUT,n.getNotification().getTimeoutAfter());
            assertEquals(Notification.VISIBILITY_SECRET,n.getNotification().visibility);
        }
        assertEquals(Result.CLEARED,execute(Mode.RAIL,Action.CLEAR));
        assertSame(saved,overlay(saved,current(app)));
        assertTrue(items().isEmpty());
    }

    @Test public void updateAndMoveKeepTheKeyThenWithdrawAndRepostOneSample() {
        assertEquals(Result.STARTED,execute(Mode.LIST,Action.START));
        var folders=overlay(NotificationFolders.DEFAULT,Mode.LIST);
        assertFalse(folders.rail());
        var key=item(3).getKey();
        assertEquals(Result.UPDATED,execute(Mode.LIST,Action.UPDATE));
        assertEquals(85,item(2).getNotification().extras.getInt(Notification.EXTRA_PROGRESS));
        assertEquals(Result.UPDATED,execute(Mode.LIST,Action.MOVE));
        assertEquals(key,item(3).getKey());
        assertEquals("preview.work",exampleDestination(folders,item(3)));
        assertEquals(4,items().size());
        assertEquals(Result.WITHDRAWN,execute(Mode.LIST,Action.WITHDRAW));
        assertEquals(3,items().size());
        assertEquals(Result.UPDATED,execute(Mode.LIST,Action.REPOST));
        assertEquals(key,item(3).getKey());
        assertEquals("preview.delivery",exampleDestination(folders,item(3)));
    }

    @Test public void stressAndGroupAreBoundedAndRestartCanUseSavedRules() {
        assertEquals(Result.NOT_RUNNING,execute(Mode.RAIL,Action.PIN));
        execute(Mode.RAIL,Action.START);
        execute(Mode.RAIL,Action.GROUP);
        execute(Mode.RAIL,Action.PIN);
        assertEquals(item(5).getGroupKey(),item(6).getGroupKey());
        assertNotEquals(0,item(4).getNotification().flags & Notification.FLAG_GROUP_SUMMARY);
        assertFalse(item(7).isClearable());
        for (int i=0;i<6;i++) assertEquals(Result.UPDATED,NotificationFolderSamples.run(app,Mode.RAIL,Action.MORE,i));
        assertEquals(30,items().size());
        var demo=overlay(NotificationFolders.DEFAULT,Mode.RAIL);
        assertEquals("preview.1",exampleDestination(demo,item(8)));
        assertEquals("preview.22",exampleDestination(demo,item(29)));
        assertEquals(Result.STARTED,execute(Mode.RULES,Action.START));
        assertEquals(4,items().size());
        assertEquals(Mode.RULES,current(app));
        assertSame(NotificationFolders.DEFAULT,overlay(NotificationFolders.DEFAULT,current(app)));
        assertNull(exampleDestination(demo,item(2)));
    }

    @Test @Config(qualifiers="en-rUS")
    public void englishSamplesUseTheSameFolderIdsAndLocalizedTitles() {
        assertEquals(Result.STARTED,execute(Mode.RAIL,Action.START));
        var overlay=overlay(NotificationFolders.DEFAULT,current(app));
        assertEquals("Work meeting",item(1).getNotification().extras.getString(Notification.EXTRA_TITLE));
        assertEquals("Work · Sample",overlay.get(WORK).displayName(app));
        assertEquals("Delivery · Sample",overlay.get(DELIVERY).displayName(app));
        assertEquals(WORK,exampleDestination(overlay,item(1)));
        assertEquals(DELIVERY,exampleDestination(overlay,item(3)));
        assertEquals(Result.UPDATED,execute(Mode.RAIL,Action.MOVE));
        assertEquals(WORK,exampleDestination(overlay,item(3)));
        assertEquals(Result.UPDATED,execute(Mode.RAIL,Action.MORE));
        assertEquals("preview.1", exampleDestination(overlay,item(8)));
    }

    @Test public void temporaryFoldersNeverEnterStorageAndMyRulesMatchTheSameContent() {
        var mine=new NotificationFolders.Folder("mine","工作","",true,NotificationFolders.Summary.COUNT,
            new NotificationFolders.Rule(NotificationFolders.Field.TITLE,NotificationFolders.Op.STARTS,false,List.of("工作"),List.of()));
        var saved=new NotificationFolders(false,List.of(mine,NotificationFolders.BUILTIN),NotificationFolders.NONE);
        var overlay=overlay(saved,Mode.RAIL);
        assertNotNull(overlay.get(mine.id()));
        assertNull(NotificationFolders.parse(overlay.encode()));
        assertEquals(saved,NotificationFolders.parse(saved.encode()));
        execute(Mode.RULES,Action.START);
        var source=item(1);
        String title=source.getNotification().extras.getString(Notification.EXTRA_TITLE);
        assertEquals("mine",saved.route(f -> f==NotificationFolders.Field.TITLE?title:null,false,NotificationCloudRules.Original.KEEP));
        assertNull(exampleDestination(overlay,source));
        assertSame(saved,overlay(saved,current(app)));
    }

    @Test public void existingAlertingChannelIsNeverSilencedOrUsedByPreview() {
        var alert=new android.app.NotificationChannel(CHANNEL,"test",NotificationManager.IMPORTANCE_HIGH);
        alert.enableVibration(true);
        manager.createNotificationChannel(alert);
        assertEquals(Result.LOUD,execute(Mode.LIST,Action.START));
        assertTrue(manager.getNotificationChannel(CHANNEL).shouldVibrate());
        assertTrue(items().isEmpty());
    }

    @Test public void conflictingIdsAndOtherSendersAreNeverPartOfTheSession() {
        execute(Mode.LIST,Action.START);
        var source=item(1);
        var other=new StatusBarNotification(BuildConfig.APPLICATION_ID+".other",BuildConfig.APPLICATION_ID+".other",
                FIRST+1,TAG+"LIST",12346,0,0,source.getNotification(),android.os.Process.myUserHandle(),9);
        assertNull(identify(other));
        assertNull(exampleDestination(overlay(NotificationFolders.DEFAULT,Mode.LIST),other));
        manager.notify("other",source.getId(),source.getNotification());
        execute(Mode.LIST,Action.CLEAR);
        assertEquals(1,items().size());
        assertEquals("other",items().getFirst().getTag());
        execute(Mode.LIST,Action.CLEAR);
        assertEquals(1,items().size());
    }
}
