package com.howard.simpinautounlock.core;

import com.howard.simpinautounlock.core.BootEnvironment.StartupCard;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tracks continuous SIM presence from the initial radio reports for this boot. */
public final class BootSimCards {
    public enum Presence { PRESENT, ABSENT, UNKNOWN }

    public record Port(int index, int phoneId, String iccid) { }
    private record Card(int physicalSlot, int port, String iccid, boolean startup) { }

    private final Card[] initial = new Card[2];
    private final boolean[] closed = new boolean[2];
    private final Set<Integer> absentSlots = new HashSet<>();
    private boolean available = true;

    public synchronized void observePort(int physicalSlot, Port port, Presence presence, boolean startupEvidence) {
        if (!available || physicalSlot < 0 || port.index < 0 || !validPhone(port.phoneId)) return;
        int phone = port.phoneId;
        // A different logical owner on the same port invalidates the old assignment.
        for (int previous = 0; previous < initial.length; previous++) {
            Card card = initial[previous];
            if (previous != phone && card != null && card.physicalSlot == physicalSlot && card.port == port.index)
                close(previous);
        }
        Card card = initial[phone];
        if (presence == Presence.ABSENT || (presence == Presence.UNKNOWN && card != null)) {
            close(phone);
            return;
        }
        if (closed[phone] || presence != Presence.PRESENT) return;
        String identity = normalized(port.iccid);
        if (card == null) {
            if (!absentSlots.contains(physicalSlot))
                initial[phone] = new Card(physicalSlot, port.index, identity, startupEvidence);
            else close(phone);
        } else if (card.physicalSlot != physicalSlot || card.port != port.index
                || card.iccid != null && identity != null && !card.iccid.equals(identity)) {
            close(phone);
        } else if (card.iccid == null && identity != null || startupEvidence && !card.startup) {
            initial[phone] = new Card(physicalSlot, port.index, card.iccid != null ? card.iccid : identity,
                    card.startup || startupEvidence);
        }
    }

    public synchronized void observeSlot(int physicalSlot, List<Port> ports, Presence presence, boolean booting) {
        if (!available || physicalSlot < 0) return;
        if (presence == Presence.ABSENT) absentSlots.add(physicalSlot);
        for (int phone = 0; phone < initial.length; phone++) {
            Card card = initial[phone];
            if (card == null || card.physicalSlot != physicalSlot) continue;
            int owner = phone;
            if (presence != Presence.PRESENT
                    || ports.stream().noneMatch(port -> port.index == card.port && port.phoneId == owner))
                close(phone);
        }
        for (Port port : ports) observePort(physicalSlot, port, presence, booting);
    }

    public synchronized StartupCard claim(int phone, String iccid) {
        if (!available) return StartupCard.UNAVAILABLE;
        if (!validPhone(phone) || closed[phone]) return StartupCard.NOT_STARTUP_CARD;
        Card card = initial[phone];
        String identity = normalized(iccid);
        if (card == null || !card.startup || identity == null) return StartupCard.NOT_STARTUP_CARD;
        close(phone);
        return card.iccid == null || card.iccid.equals(identity) ? StartupCard.ELIGIBLE : StartupCard.NOT_STARTUP_CARD;
    }

    public synchronized void finishRequest(int phone, String iccid, boolean nativePin) {
        if (!validPhone(phone) || normalized(iccid) == null) return;
        Card card = initial[phone];
        if (nativePin || card != null && card.startup) close(phone);
    }

    public synchronized void interrupt(int phone) {
        if (validPhone(phone) && initial[phone] != null) close(phone);
    }

    public synchronized void close(int phone) {
        if (!validPhone(phone)) return;
        initial[phone] = null;
        closed[phone] = true;
    }

    public synchronized void unavailable() {
        available = false;
        for (int phone = 0; phone < initial.length; phone++) close(phone);
    }

    private boolean validPhone(int phone) { return phone >= 0 && phone < initial.length; }

    private static String normalized(String iccid) {
        if (iccid == null) return null;
        int end = iccid.length();
        while (end > 0 && (iccid.charAt(end - 1) == 'F' || iccid.charAt(end - 1) == 'f')) end--;
        if (end == 0) return null;
        for (int index = 0; index < end; index++)
            if (iccid.charAt(index) < '0' || iccid.charAt(index) > '9') return null;
        return iccid.substring(0, end);
    }
}
