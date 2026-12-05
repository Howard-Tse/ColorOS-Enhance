package com.howard.simpinautounlock.core;

import java.util.WeakHashMap;

/** Ties late card reports to the initial radio query of a single boot. */
public final class StartupSimQueries<T> {
    private static final long MAX_STARTUP_QUERY_AGE_MS = 12_000;
    private final boolean[] initialRadioSeen = new boolean[2];
    private final WeakHashMap<T, Integer> outstanding = new WeakHashMap<>();
    private long startedAt = -1;

    public synchronized void start(long now) {
        if (startedAt < 0) startedAt = now;
    }

    public synchronized boolean firstRadioRead(int phone, long now) {
        if (!validSlot(phone) || initialRadioSeen[phone]) return false;
        initialRadioSeen[phone] = true;
        return starting(now);
    }

    public synchronized boolean record(T reply, int phone, long now) {
        if (!validSlot(phone) || !starting(now)) return false;
        outstanding.put(reply, phone);
        return true;
    }

    public synchronized boolean take(T reply, int phone, long now) {
        Integer expected = outstanding.remove(reply);
        return expected != null && expected == phone && starting(now);
    }

    public synchronized void radioLost(int phone) {
        if (!validSlot(phone)) return;
        if (outstanding.values().removeIf(slot -> slot == phone)) initialRadioSeen[phone] = true;
    }

    private boolean starting(long now) {
        return startedAt >= 0 && now >= startedAt && now - startedAt < MAX_STARTUP_QUERY_AGE_MS;
    }

    private boolean validSlot(int phone) {
        return phone >= 0 && phone < initialRadioSeen.length;
    }
}
