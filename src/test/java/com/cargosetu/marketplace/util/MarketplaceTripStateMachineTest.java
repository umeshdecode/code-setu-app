package com.cargosetu.marketplace.util;

import com.cargosetu.marketplace.enums.MarketplaceTripStatus;
import org.junit.jupiter.api.Test;

import static com.cargosetu.marketplace.enums.MarketplaceTripStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class MarketplaceTripStateMachineTest {

    private static String v(MarketplaceTripStatus cur, MarketplaceTripStatus target, boolean transporter) {
        return MarketplaceTripStateMachine.validate(cur, cur, target, transporter);
    }

    @Test
    void forwardMovesAndSkipsAreAllowed() {
        assertNull(v(BOOKED, REACHED_LOADING, true));
        assertNull(v(REACHED_LOADING, IN_TRANSIT, true));
        assertNull(v(IN_TRANSIT, IN_TRANSIT, true)); // checkpoint, no status change
    }

    @Test
    void backwardMovesAreRefused() {
        assertNotNull(v(DELIVERED, LOADING_STARTED, true));
        assertNotNull(v(IN_TRANSIT, BOOKED, true));
    }

    @Test
    void terminalTripsCannotChange() {
        assertNotNull(v(COMPLETED, IN_TRANSIT, true));
        assertNotNull(v(CANCELLED, BOOKED, true));
    }

    @Test
    void completionNeedsPod() {
        assertNotNull(v(DELIVERED, COMPLETED, true));
        assertNull(v(POD_UPLOADED, COMPLETED, true));
        assertNull(v(POD_UPLOADED, COMPLETED, false)); // shipper may confirm
    }

    @Test
    void shipperCannotDriveStagesOrConfirmPayment() {
        assertNotNull(v(IN_TRANSIT, DELIVERED, false));
        assertNotNull(v(POD_UPLOADED, PAYMENT_COMPLETED, false));
        assertNull(v(POD_UPLOADED, PAYMENT_COMPLETED, true));
        assertNull(v(IN_TRANSIT, DISPUTED, false));
    }

    @Test
    void cancellationGoesThroughTheBooking() {
        assertNotNull(v(BOOKED, CANCELLED, true));
    }

    @Test
    void exceptionsOnlyWhileCargoIsMovingAndTripResumesWhereItWas() {
        assertNotNull(v(BOOKED, BREAKDOWN, true));
        assertNull(v(IN_TRANSIT, BREAKDOWN, true));
        assertNull(MarketplaceTripStateMachine.validate(BREAKDOWN, IN_TRANSIT, IN_TRANSIT, true));
        assertNull(MarketplaceTripStateMachine.validate(BREAKDOWN, IN_TRANSIT, REACHED_DESTINATION, true));
        assertNotNull(MarketplaceTripStateMachine.validate(BREAKDOWN, IN_TRANSIT, LOADING_STARTED, true));
    }

    @Test
    void startedMeansAtOrPastLoadingPoint() {
        assertFalse(MarketplaceTripStateMachine.hasStarted(DRIVER_ACCEPTED));
        assertTrue(MarketplaceTripStateMachine.hasStarted(REACHED_LOADING));
        assertTrue(MarketplaceTripStateMachine.hasStarted(DELAYED));
    }
}
