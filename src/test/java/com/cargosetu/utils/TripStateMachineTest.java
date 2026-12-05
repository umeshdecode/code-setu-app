package com.cargosetu.utils;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.cargosetu.model.TripStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class TripStateMachineTest {

    @Test
    void followsTheScreenFlow() {
        assertNull(TripStateMachine.validate(CREATED, DRIVER_ASSIGNED, List.of()));
        assertNull(TripStateMachine.validate(IN_TRANSIT, REACHED_DESTINATION, List.of()));
        assertNull(TripStateMachine.validate(UNLOADING, COMPLETED, List.of()));
    }

    @Test
    void refusesJumpsAndMovesBack() {
        assertNotNull(TripStateMachine.validate(CREATED, COMPLETED, List.of()));
        assertNotNull(TripStateMachine.validate(REACHED_DESTINATION, LOADING, List.of()));
        assertNotNull(TripStateMachine.validate(COMPLETED, IN_TRANSIT, List.of()));
        assertNotNull(TripStateMachine.validate(CANCELLED, CREATED, List.of()));
    }

    @Test
    void cannotCancelOnceLoaded() {
        assertNull(TripStateMachine.validate(STARTED, CANCELLED, List.of()));
        assertNotNull(TripStateMachine.validate(IN_TRANSIT, CANCELLED, List.of()));
    }

    @Test
    void resumesAfterInterruption() {
        List<String> history = List.of("BREAKDOWN", "IN_TRANSIT", "LOADING");
        assertNull(TripStateMachine.validate(BREAKDOWN, IN_TRANSIT, history));
        assertNull(TripStateMachine.validate(BREAKDOWN, STARTED, history));
        assertNull(TripStateMachine.validate(BREAKDOWN, CANCELLED, history));
        assertNotNull(TripStateMachine.validate(BREAKDOWN, COMPLETED, history));
    }

    @Test
    void sameStatusIsNotAChange() {
        assertNull(TripStateMachine.validate(LOADING, LOADING, List.of()));
    }
}
