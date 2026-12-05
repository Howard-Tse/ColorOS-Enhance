package com.howard.simpinautounlock.core;

import static com.howard.simpinautounlock.core.BootEnvironment.StartupCard.ELIGIBLE;
import static com.howard.simpinautounlock.core.BootEnvironment.StartupCard.NOT_STARTUP_CARD;
import static com.howard.simpinautounlock.core.BootEnvironment.StartupCard.UNAVAILABLE;
import static com.howard.simpinautounlock.core.BootSimCards.Presence.ABSENT;
import static com.howard.simpinautounlock.core.BootSimCards.Presence.PRESENT;
import static com.howard.simpinautounlock.core.BootSimCards.Presence.UNKNOWN;
import static org.junit.Assert.assertEquals;

import com.howard.simpinautounlock.core.BootSimCards.Port;
import java.util.List;
import org.junit.Test;

public class BootSimCardsTest {
    private static final String CARD_ONE = "8901000000000001234";
    private static final String CARD_TWO = "8901000000000005678";
    private final BootSimCards cards = new BootSimCards();

    @Test public void bothCardsCanRequestTheirPinIndependentlyAfterBoot() {
        var first = new Port(0, 0, CARD_ONE + "F");
        var secondUnidentified = new Port(0, 1, null);
        cards.observePort(0, first, PRESENT, true);
        cards.observeSlot(1, List.of(secondUnidentified), PRESENT, true);

        assertEquals(ELIGIBLE, cards.claim(0, CARD_ONE));
        cards.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
        cards.observePort(1, new Port(0, 1, CARD_TWO), PRESENT, false);
        assertEquals(ELIGIBLE, cards.claim(1, CARD_TWO));
        assertEquals(NOT_STARTUP_CARD, cards.claim(1, CARD_TWO));
    }

    @Test public void emptyPhysicalSlotCannotQualifyWhenCardIsInserted() {
        var first = new Port(0, 0, CARD_ONE);
        cards.observeSlot(0, List.of(), ABSENT, true);
        cards.observePort(0, first, PRESENT, true);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
    }

    @Test public void lateFirstPresenceCannotQualifyIncludingAfterPhoneRestart() {
        var first = new Port(0, 0, CARD_ONE);
        cards.observePort(0, first, UNKNOWN, true);
        cards.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
        var restartedPhone = new BootSimCards();
        restartedPhone.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, restartedPhone.claim(0, CARD_ONE));
    }

    @Test public void reinsertedIdenticalCardDoesNotRecoverLostEligibility() {
        var first = new Port(0, 0, CARD_ONE);
        cards.observePort(0, first, PRESENT, true);
        cards.observeSlot(0, List.of(), ABSENT, false);
        cards.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
    }

    @Test public void remapAndChangedIdentityDoNotMoveEligibilityToAnotherCard() {
        cards.observePort(0, new Port(0, 0, CARD_ONE), PRESENT, true);
        cards.observePort(1, new Port(0, 1, CARD_TWO), PRESENT, true);
        cards.observeSlot(1, List.of(new Port(0, 0, CARD_TWO)), PRESENT, false);
        cards.observePort(0, new Port(0, 1, CARD_ONE), PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_TWO));
        assertEquals(NOT_STARTUP_CARD, cards.claim(1, CARD_ONE));
    }

    @Test public void radioLossRevokesOnlyTheAffectedCard() {
        var first = new Port(0, 0, CARD_ONE);
        cards.observePort(0, first, PRESENT, true);
        cards.observePort(1, new Port(0, 1, CARD_TWO), PRESENT, true);
        cards.interrupt(0);
        cards.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
        assertEquals(ELIGIBLE, cards.claim(1, CARD_TWO));
    }

    @Test public void aNativePinRequestOrUnreadableEvidenceClosesTheOpportunity() {
        cards.observePort(0, new Port(0, 0, CARD_ONE), PRESENT, true);
        cards.finishRequest(0, CARD_ONE, true);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));

        cards.observePort(1, new Port(0, 1, CARD_TWO), PRESENT, true);
        cards.unavailable();
        assertEquals(UNAVAILABLE, cards.claim(1, CARD_TWO));
    }

    @Test public void aLateStartupReplyCanConfirmTheSameCardAfterAnOrdinaryReport() {
        var first = new Port(0, 0, CARD_ONE);
        cards.observePort(0, first, PRESENT, false);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
        cards.finishRequest(0, CARD_ONE, false);
        cards.observePort(0, first, PRESENT, true);
        assertEquals(ELIGIBLE, cards.claim(0, CARD_ONE));
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));
    }

    @Test public void nativePinAndChangedCardCannotBeRequalifiedByALateStartupReply() {
        cards.observePort(0, new Port(0, 0, CARD_ONE), PRESENT, false);
        cards.finishRequest(0, CARD_ONE, true);
        cards.observePort(0, new Port(0, 0, CARD_ONE), PRESENT, true);
        assertEquals(NOT_STARTUP_CARD, cards.claim(0, CARD_ONE));

        cards.observePort(1, new Port(0, 1, CARD_TWO), PRESENT, false);
        cards.observePort(1, new Port(0, 1, CARD_ONE), PRESENT, true);
        assertEquals(NOT_STARTUP_CARD, cards.claim(1, CARD_ONE));
    }
}
