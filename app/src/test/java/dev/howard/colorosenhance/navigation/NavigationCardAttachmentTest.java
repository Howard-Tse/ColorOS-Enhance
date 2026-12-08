package dev.howard.colorosenhance.navigation;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class NavigationCardAttachmentTest {
    @Test public void retiringAnAttachmentKeepsItsStagedLayerAvailableForExactlyOneCleanup() {
        var attachment = new NativeNavigationLaunch.CardAttachment(null, null, null, false);
        var staged = new NativeNavigationLaunch.StagedHandle(null, null, null, 1f);
        var lateFrame = new NativeNavigationLaunch.StagedHandle(null, null, null, 0f);

        assertTrue(attachment.stage(staged));
        assertTrue(attachment.beginRetirement());
        assertTrue(attachment.isRetired());
        assertFalse(attachment.stage(lateFrame));
        assertSame(staged, attachment.takeStagedHandle());
        assertNull(attachment.takeStagedHandle());
        assertFalse(attachment.beginRetirement());
    }

    @Test public void aSecondStagingCallbackCannotReplaceTheLayerWaitingForStart() {
        var attachment = new NativeNavigationLaunch.CardAttachment(null, null, null, false);
        var staged = new NativeNavigationLaunch.StagedHandle(null, null, null, 1f);
        var duplicate = new NativeNavigationLaunch.StagedHandle(null, null, null, 0f);

        assertTrue(attachment.stage(staged));
        assertFalse(attachment.stage(duplicate));
        assertSame(staged, attachment.takeStagedHandle());
        assertTrue(attachment.beginRetirement());
        assertFalse(attachment.stage(duplicate));
        assertNull(attachment.takeStagedHandle());
    }
}
