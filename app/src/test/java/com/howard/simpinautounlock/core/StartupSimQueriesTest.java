package com.howard.simpinautounlock.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class StartupSimQueriesTest {
    private final StartupSimQueries<Object> queries = new StartupSimQueries<>();

    @Test public void lateRepliesMustMatchTheOriginalQueryAndSlot() {
        queries.start(20_000);
        Object first = new Object();
        Object second = new Object();
        assertTrue(queries.firstRadioRead(0, 20_500));
        assertTrue(queries.firstRadioRead(1, 22_000));
        assertTrue(queries.record(first, 0, 20_500));
        assertTrue(queries.record(second, 1, 22_000));
        assertFalse(queries.take(new Object(), 0, 22_500));
        assertTrue(queries.take(second, 1, 23_200));
        assertTrue(queries.take(first, 0, 23_500));
        assertFalse(queries.take(first, 0, 23_500));
        assertFalse(queries.firstRadioRead(0, 23_500));
    }

    @Test public void staleRepliesAndRadioReconnectsDoNotReopenTheStartupQuery() {
        Object first = new Object();
        Object second = new Object();
        assertFalse(queries.record(first, 0, 20_000));
        queries.start(20_000);
        assertTrue(queries.record(first, 0, 20_500));
        queries.radioLost(0);
        assertFalse(queries.take(first, 0, 21_000));
        assertFalse(queries.firstRadioRead(0, 21_500));
        assertTrue(queries.firstRadioRead(1, 22_000));
        assertTrue(queries.record(second, 1, 22_000));
        assertFalse(queries.take(second, 1, 32_000));
        assertFalse(queries.record(second, 1, 32_000));
    }

    @Test public void aReplyForTheWrongSlotCannotBeReused() {
        queries.start(20_000);
        Object reply = new Object();
        assertTrue(queries.record(reply, 0, 21_000));
        assertFalse(queries.take(reply, 1, 22_000));
        assertFalse(queries.take(reply, 0, 22_100));
    }
}
