package dev.howard.colorosenhance;
import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class ScopeRestartTest {
    private static final String LAUNCHER="COLOROS_SCOPE_OK launcher 103 204\n";
    private static final String SUCCESS=LAUNCHER+"COLOROS_SCOPE_OK systemui 100 201\nCOLOROS_SCOPE_OK phone 101 202\nCOLOROS_SCOPE_OK settings 102 203\nCOLOROS_SCOPES_DONE\n";
    @Test public void successRequiresAllVerifiedReplacements() {
        assertEquals(ScopeRestarter.Code.SUCCESS,ScopeRestarter.parse(0,SUCCESS).code());
        for(String invalid:List.of(SUCCESS.replace("100 201","100 100"),SUCCESS.replace("101 202","1 202"),
                SUCCESS.replace(LAUNCHER,""),SUCCESS.replace("COLOROS_SCOPE_OK phone 101 202\n",""),SUCCESS.replace("systemui","unknown"),
                SUCCESS.replace("COLOROS_SCOPES_DONE","")))
            assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,invalid).code());
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(1,SUCCESS).code());
        assertEquals(ScopeRestarter.Code.SUCCESS,ScopeRestarter.parse(0,SUCCESS.replace("settings 102","settings 0")).code());
    }
    @Test public void errorsRetainPartialCompletionAndDeniedRootCannotClaimSuccess() {
        var result=ScopeRestarter.parse(13,LAUNCHER+"COLOROS_SCOPE_OK systemui 100 201\nCOLOROS_SCOPE_ERROR phone TIMEOUT\n");
        assertEquals(ScopeRestarter.Code.TIMEOUT,result.code()); assertEquals(List.of("launcher","systemui"),result.completed());
        assertEquals("phone",result.target());
        assertEquals(ScopeRestarter.Code.ROOT_DENIED,ScopeRestarter.parse(1,"Permission denied").code());
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,"COLOROS_SCOPE_ERROR phone TIMEOUT").code());
    }
    @Test public void pageAndAllModesRequireOnlyTheirAllowlistedTargets() {
        var ui=ScopeRestarter.Action.forPage("cloud_notifications");
        assertEquals(ScopeRestarter.Action.SYSTEM_UI,ui);
        assertEquals(ScopeRestarter.Action.PHONE,ScopeRestarter.Action.forPage("sim"));
        assertNull(ScopeRestarter.Action.forPage("sim_slots"));
        assertNull(ScopeRestarter.Action.forPage("installer"));
        String one="COLOROS_SCOPE_OK systemui 100 201\nCOLOROS_SCOPES_DONE\n";
        assertEquals(ScopeRestarter.Code.SUCCESS,ScopeRestarter.parse(0,one,ui).code());
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,SUCCESS,ui).code());
        String engine="COLOROS_SCOPE_OK engine 104 0\n";
        var all=ScopeRestarter.Action.ALL;
        var result=ScopeRestarter.parse(0,engine+SUCCESS,all);
        assertEquals(ScopeRestarter.Code.SUCCESS,result.code());
        assertEquals(List.of("engine","launcher","systemui","phone","settings"),result.completed());
        assertTrue(all.confirmation().contains("系统桌面"));
        assertTrue(result.message().contains("系统桌面"));
        assertTrue(ScopeRestarter.Action.STANDARD.confirmation().contains("系统桌面"));
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,engine+SUCCESS.replace(LAUNCHER,""),all).code());
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,SUCCESS,all).code());
        assertEquals(ScopeRestarter.Code.FAILED,ScopeRestarter.parse(0,engine+SUCCESS).code());
    }
    @Test public void navigationPageRestartsLauncherBeforeSystemUiAndChecksBothNewPids() {
        var navigation = ScopeRestarter.Action.forPage("navigation");
        assertEquals(ScopeRestarter.Action.NAVIGATION, navigation);
        assertTrue(ScopeRestarter.Action.menu("navigation").contains(navigation));
        assertTrue(navigation.confirmation().contains("系统桌面、系统界面"));
        String launcher = "COLOROS_SCOPE_OK launcher 103 204\n";
        String ui = "COLOROS_SCOPE_OK systemui 100 201\n";
        String done = "COLOROS_SCOPES_DONE\n";
        var success = ScopeRestarter.parse(0, launcher + ui + done, navigation);
        assertEquals(ScopeRestarter.Code.SUCCESS, success.code());
        assertEquals(List.of("launcher", "systemui"), success.completed());
        assertEquals(ScopeRestarter.Code.FAILED, ScopeRestarter.parse(0, ui + done, navigation).code());
        assertEquals(ScopeRestarter.Code.FAILED, ScopeRestarter.parse(0, ui + launcher + done, navigation).code());
        assertEquals(ScopeRestarter.Code.FAILED,
                ScopeRestarter.parse(0, launcher.replace("103 204", "103 103") + ui + done, navigation).code());
        var timeout = ScopeRestarter.parse(12, launcher + "COLOROS_SCOPE_ERROR systemui TIMEOUT\n", navigation);
        assertEquals(ScopeRestarter.Code.TIMEOUT, timeout.code());
        assertEquals(List.of("launcher"), timeout.completed());
    }
    @Test public void repeatedClicksShareOneJobAndOnlyCompletionPublishesResult() {
        ArrayDeque<Runnable> worker=new ArrayDeque<>(),main=new ArrayDeque<>();
        var controller=new ScopeRestartController(worker::add,main::add,()->ScopeRestarter.parse(0,SUCCESS),()->{});
        assertTrue(controller.start()); assertFalse(controller.start()); assertTrue(controller.running());
        assertNull(controller.result()); assertEquals(1,worker.size());
        worker.remove().run(); assertTrue(controller.running()); assertNull(controller.result());
        main.remove().run(); assertFalse(controller.running()); assertEquals(ScopeRestarter.Code.SUCCESS,controller.result().code());
        assertTrue(controller.start());
    }
    @Test public void workerFailureReleasesBusyStateWithoutReportingSuccess() {
        var controller=new ScopeRestartController(Runnable::run,Runnable::run,()->{throw new IllegalStateException();},()->{});
        assertTrue(controller.start()); assertFalse(controller.running()); assertEquals(ScopeRestarter.Code.FAILED,controller.result().code());
    }
    @Test public void outerTimeoutRetainsOnlyCompleteVerifiedRecordsAndNeverReportsSuccess() {
        var timeout=ScopeRestarter.interrupted(ScopeRestarter.Code.TIMEOUT,LAUNCHER+"COLOROS_SCOPE_OK systemui 100 201\nCOLOROS_SCOPE_OK phone 101 202\nCOLOROS_SCOPE_OK settings 0 ");
        assertEquals(List.of("launcher","systemui","phone"),timeout.completed()); assertEquals("settings",timeout.target());
        assertEquals(ScopeRestarter.Code.TIMEOUT,timeout.code());
        assertEquals(ScopeRestarter.Code.TIMEOUT,ScopeRestarter.interrupted(ScopeRestarter.Code.TIMEOUT,SUCCESS).code());
        assertTrue(ScopeRestarter.interrupted(ScopeRestarter.Code.TIMEOUT,"COLOROS_SCOPE_OK systemui 100 100\n").completed().isEmpty());
    }
}
