package com.howard.simpinautounlock.ui;

import android.content.Context;
import com.howard.simpinautounlock.core.SlotState;
import com.howard.simpinautounlock.core.SlotRecord;
import com.howard.simpinautounlock.core.SlotStatus;
import com.howard.simpinautounlock.pending.PendingPinState;
import com.howard.simpinautounlock.pending.PendingPinStatus;

import dev.howard.colorosenhance.R;

public final class UiTextFormatter {
    private static final String MASK = "•••• ";

    private UiTextFormatter() {}

    public static String status(Context context, SlotStatus status) {
        if (status == null || status.state() == null) {
            return context.getString(R.string.sim_status_unavailable);
        }
        StringBuilder text = new StringBuilder();
        int stateLabel = switch (status.state()) {
            case EMPTY -> R.string.sim_state_empty;
            case ARMED -> R.string.sim_state_armed;
            case DISABLED -> R.string.sim_state_disabled;
            case PENDING_RESULT -> R.string.sim_state_pending;
            case NEEDS_CONFIRMATION -> R.string.sim_state_needs_confirmation;
            case SIM_MISMATCH -> R.string.sim_state_mismatch;
        };
        text.append(context.getString(R.string.sim_status_line, context.getString(stateLabel)));

        String bound = maskedSuffix(status.boundIccidSuffix());
        String current = maskedSuffix(status.currentIccidSuffix());
        if (!bound.isEmpty()) {
            text.append('\n').append(context.getString(R.string.sim_status_bound, bound));
        }
        if ((status.state() == SlotState.SIM_MISMATCH
                || status.state() == SlotState.EMPTY) && !current.isEmpty()) {
            text.append('\n').append(context.getString(R.string.sim_status_current, current));
        }

        if (status.state() == SlotState.SIM_MISMATCH) {
            text.append('\n').append(context.getString(R.string.sim_status_mismatch));
        } else if (status.state() != SlotState.EMPTY) {
            text.append('\n').append(context.getString(status.simMatches()
                    ? R.string.sim_status_match : R.string.sim_status_current_unavailable));
        }

        if (status.lastResultCode() == SlotRecord.RESULT_SUCCESS) {
            text.append('\n').append(context.getString(R.string.sim_status_success));
        } else if (status.lastResultCode() == SlotRecord.RESULT_FAILURE) {
            text.append('\n').append(context.getString(R.string.sim_status_failure));
        } else {
            text.append('\n').append(context.getString(R.string.sim_status_unknown));
        }
        if (status.remainingAttempts() >= 0) {
            text.append('\n').append(context.getString(R.string.sim_status_attempts, status.remainingAttempts()));
        }
        return text.toString();
    }

    public static String mergedStatus(
            Context context,
            SaveRoutingPolicy.Availability availability,
            SlotStatus phoneStatus,
            PendingPinStatus pendingStatus) {
        PendingPinState pendingState = pendingState(pendingStatus);
        if (availability != SaveRoutingPolicy.Availability.AVAILABLE) {
            return pendingText(context, pendingState);
        }

        String formalText = status(context, phoneStatus);
        if (pendingState == PendingPinState.EMPTY) {
            return formalText;
        }
        String overlay = pendingState == PendingPinState.STAGED
                ? context.getString(R.string.sim_status_staged_overlay)
                : pendingText(context, pendingState);
        return formalText + "\n" + overlay;
    }

    private static String pendingText(Context context, PendingPinState state) {
        return context.getString(switch (state) {
            case EMPTY -> R.string.sim_status_pending_empty;
            case STAGED -> R.string.sim_status_pending_staged;
            case CLAIMED -> R.string.sim_status_pending_claimed;
        });
    }

    private static PendingPinState pendingState(PendingPinStatus pendingStatus) {
        return pendingStatus == null || pendingStatus.state() == null
                ? PendingPinState.EMPTY
                : pendingStatus.state();
    }

    private static String maskedSuffix(String suffix) {
        if (suffix == null || suffix.length() != 4) {
            return "";
        }
        for (int index = 0; index < suffix.length(); index++) {
            char value = suffix.charAt(index);
            if (value < '0' || value > '9') {
                return "";
            }
        }
        return MASK + suffix;
    }
}
