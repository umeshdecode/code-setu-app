package com.cargosetu.quotation;

import com.cargosetu.quotation.service.TruckSuggestionService;
import com.cargosetu.service.TestOptionLists;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class TruckSuggestionServiceTest {

    private final TruckSuggestionService service = new TruckSuggestionService(TestOptionLists.service());

    @Test
    void picksSmallestTruckThatFitsVolumePlusMargin() {
        var s = service.suggest(new BigDecimal("300"), new BigDecimal("800"));
        assertEquals("TRUCK_14FT", s.truckCode()); // 300 + 20% = 360 cft
        assertEquals(1, s.trips());
        assertEquals(0, new BigDecimal("360").compareTo(s.neededCft()));
    }

    @Test
    void heavyLoadMovesUpASize() {
        var s = service.suggest(new BigDecimal("100"), new BigDecimal("3000"));
        assertEquals("TRUCK_17FT", s.truckCode());
    }

    @Test
    void tooBigForOneTruckNeedsSeveralTrips() {
        var s = service.suggest(new BigDecimal("1000"), null);
        assertEquals("TRUCK_17FT", s.truckCode());
        assertEquals(2, s.trips()); // 1200 cft over 650
    }

    @Test
    void noVolumeNoSuggestion() {
        assertNull(service.suggest(BigDecimal.ZERO, null));
        assertEquals(0, new BigDecimal("45").compareTo(service.defaultCft("SOFA_3")));
    }
}
