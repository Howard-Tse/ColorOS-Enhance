package com.howard.simpinautounlock.ui;

import android.content.Context;
import androidx.annotation.StringRes;
import com.howard.simpinautounlock.core.SlotState;
import com.howard.simpinautounlock.core.SlotStatus;
import com.howard.simpinautounlock.pending.PendingPinState;
import com.howard.simpinautounlock.pending.PendingPinStatus;
import dev.howard.colorosenhance.R;

public record SlotPresentation(
        String displayText,
        boolean toggleEnabled,
        boolean toggleState,
        boolean clearEnabled,
        boolean pendingWarningVisible) {
    public String pinActionTitle() { return pinActionTitle(clearEnabled); }

    public static String pinActionTitle(boolean configured) { return configured ? "修改 PIN" : "配置 PIN"; }

    @StringRes
    public int pinActionTitleResource() { return pinActionTitleResource(clearEnabled); }

    @StringRes
    public static int pinActionTitleResource(boolean configured) {
        return configured ? R.string.sim_edit_pin : R.string.sim_configure_pin;
    }

    public static SlotPresentation create(
            Context context,
            SaveRoutingPolicy.Availability availability,
            SlotStatus phoneStatus,
            PendingPinStatus pendingStatus) {
        PendingPinState pendingState = pendingState(pendingStatus);
        boolean phoneAvailable = availability == SaveRoutingPolicy.Availability.AVAILABLE;
        return new SlotPresentation(
                UiTextFormatter.mergedStatus(context, availability, phoneStatus, pendingStatus),
                SlotActionPolicy.canToggle(availability, phoneStatus),
                phoneAvailable
                        && phoneStatus != null
                        && phoneStatus.state() == SlotState.ARMED,
                SlotActionPolicy.canClear(availability, phoneStatus, pendingStatus),
                pendingState == PendingPinState.STAGED
                        || pendingState == PendingPinState.CLAIMED);
    }

    private static PendingPinState pendingState(PendingPinStatus pendingStatus) {
        return pendingStatus == null || pendingStatus.state() == null
                ? PendingPinState.EMPTY
                : pendingStatus.state();
    }
}
