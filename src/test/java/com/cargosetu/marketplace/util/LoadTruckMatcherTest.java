package com.cargosetu.marketplace.util;

import com.cargosetu.marketplace.dto.MatchScoreBreakdown;
import com.cargosetu.marketplace.entity.LoadPost;
import com.cargosetu.marketplace.entity.TruckPost;
import com.cargosetu.marketplace.enums.CapacityUnit;
import com.cargosetu.model.Vehicle;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class LoadTruckMatcherTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 10, 9, 0);

    private static LoadPost delhiToMumbai(double tonnes) {
        LoadPost l = new LoadPost();
        l.setOriginCity("Delhi");
        l.setOriginLat(28.61);
        l.setOriginLng(77.21);
        l.setDestinationCity("Mumbai");
        l.setDestinationLat(19.08);
        l.setDestinationLng(72.88);
        l.setPickupFrom(T0);
        l.setPickupTo(T0.plusHours(12));
        l.setWeight(tonnes);
        l.setWeightUnit(CapacityUnit.TONNE);
        return l;
    }

    private static TruckPost truck(String from, double lat, double lng, String to, Double toLat, Double toLng, double tonnes) {
        TruckPost t = new TruckPost();
        t.setCurrentCity(from);
        t.setCurrentLat(lat);
        t.setCurrentLng(lng);
        t.setRouteTo(to);
        t.setRouteToLat(toLat);
        t.setRouteToLng(toLng);
        t.setAvailableCapacity(tonnes);
        t.setCapacityUnit(CapacityUnit.TONNE);
        t.setAvailableFrom(T0.minusHours(2));
        return t;
    }

    @Test
    void sameRouteTruckMatches() {
        MatchScoreBreakdown b = LoadTruckMatcher.score(delhiToMumbai(10), truck("Delhi", 28.6, 77.2, "Mumbai", 19.07, 72.87, 15), null);
        assertNotNull(b);
        assertTrue(LoadTruckMatcher.total(b) > 60);
    }

    @Test
    void truckOnAnotherRouteDoesNotMatch() {
        assertNull(LoadTruckMatcher.score(delhiToMumbai(10), truck("Chennai", 13.08, 80.27, "Kolkata", 22.57, 88.36, 15), null));
    }

    @Test
    void truckGoingElsewhereDoesNotMatch() {
        assertNull(LoadTruckMatcher.score(delhiToMumbai(10), truck("Delhi", 28.6, 77.2, "Kolkata", 22.57, 88.36, 15), null));
    }

    @Test
    void tooSmallTruckDoesNotMatchAndUnitsAreConverted() {
        assertNull(LoadTruckMatcher.score(delhiToMumbai(20), truck("Delhi", 28.6, 77.2, "Mumbai", 19.07, 72.87, 15), null));
        LoadPost kg = delhiToMumbai(9000);
        kg.setWeightUnit(CapacityUnit.KG);
        assertNotNull(LoadTruckMatcher.score(kg, truck("Delhi", 28.6, 77.2, "Mumbai", 19.07, 72.87, 15), null));
    }

    @Test
    void truckArrivingAfterPickupWindowDoesNotMatch() {
        TruckPost late = truck("Delhi", 28.6, 77.2, "Mumbai", 19.07, 72.87, 15);
        late.setAvailableFrom(T0.plusDays(3));
        assertNull(LoadTruckMatcher.score(delhiToMumbai(10), late, null));
    }

    @Test
    void wrongBodyTypeDoesNotMatch() {
        LoadPost l = delhiToMumbai(10);
        l.setRequiredBodyType("CLOSED_CONTAINER");
        Vehicle open = new Vehicle();
        open.setBodyType("OPEN_FULL_BODY");
        assertNull(LoadTruckMatcher.score(l, truck("Delhi", 28.6, 77.2, "Mumbai", 19.07, 72.87, 15), open));
    }

    @Test
    void cityNamesAreUsedWhenCoordinatesAreMissing() {
        LoadPost l = delhiToMumbai(10);
        l.setOriginLat(null);
        TruckPost t = truck("delhi", 0, 0, "Mumbai", null, null, 15);
        t.setCurrentLat(null);
        t.setCurrentLng(null);
        assertNotNull(LoadTruckMatcher.score(l, t, null));
    }
}
