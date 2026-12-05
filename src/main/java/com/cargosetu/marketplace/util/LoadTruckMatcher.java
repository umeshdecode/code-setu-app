package com.cargosetu.marketplace.util;

import com.cargosetu.marketplace.dto.MatchScoreBreakdown;
import com.cargosetu.marketplace.entity.LoadPost;
import com.cargosetu.marketplace.entity.TruckPost;
import com.cargosetu.marketplace.enums.CapacityUnit;
import com.cargosetu.model.Vehicle;

import java.time.LocalDateTime;

/**
 * Decides whether a truck post can carry a load post, and how good the fit is.
 *
 * <p>Hard rules (any one fails = not a match): the truck starts near the load's pickup,
 * it is heading towards the load's destination (when it has declared a route), it is
 * available inside the pickup window, it has room for the load's weight, and its body
 * type / truck type / length fit what the load asks for.
 *
 * <p>Score out of 100: route 40, date 20, capacity 20, truck fit 10, trust 10.
 */
public final class LoadTruckMatcher {

    /** How far (km) the truck may start from the pickup point, or end from the drop point. */
    public static final double MAX_PICKUP_KM = 150;
    public static final double MAX_DROP_KM = 150;
    /** A truck free this many hours after the pickup window closes can still be offered. */
    public static final long PICKUP_GRACE_HOURS = 24;

    private LoadTruckMatcher() {
    }

    /** Returns the score breakdown, or null when the truck cannot take this load. */
    public static MatchScoreBreakdown score(LoadPost load, TruckPost truck, Vehicle vehicle) {
        if (load == null || truck == null) return null;

        // ── Route ──
        Double pickupKm = distanceKm(load.getOriginLat(), load.getOriginLng(),
                firstNonNull(truck.getCurrentLat(), truck.getRouteFromLat()),
                firstNonNull(truck.getCurrentLng(), truck.getRouteFromLng()));
        boolean pickupCityMatch = sameCity(load.getOriginCity(), truck.getCurrentCity())
                || sameCity(load.getOriginCity(), truck.getRouteFrom());
        if (pickupKm != null ? pickupKm > MAX_PICKUP_KM : !pickupCityMatch) {
            return null;
        }
        double pickupScore = pickupKm != null ? 20.0 * (1 - pickupKm / MAX_PICKUP_KM) : 20.0;

        boolean truckHasDestination = !isBlank(truck.getRouteTo()) || truck.getRouteToLat() != null;
        double dropScore;
        if (truckHasDestination) {
            Double dropKm = distanceKm(load.getDestinationLat(), load.getDestinationLng(),
                    truck.getRouteToLat(), truck.getRouteToLng());
            boolean dropCityMatch = sameCity(load.getDestinationCity(), truck.getRouteTo());
            if (dropKm != null ? dropKm > MAX_DROP_KM : !dropCityMatch) {
                return null;
            }
            dropScore = dropKm != null ? 20.0 * (1 - dropKm / MAX_DROP_KM) : 20.0;
        } else {
            dropScore = 10.0; // truck is open to any destination
        }
        double routeScore = pickupScore + dropScore;

        // ── Date ──
        LocalDateTime truckFrom = firstNonNull(truck.getAvailableFrom(), truck.getExpectedEta());
        LocalDateTime truckTo = truck.getAvailableTo();
        LocalDateTime pickupFrom = load.getPickupFrom();
        LocalDateTime pickupTo = load.getPickupTo() != null ? load.getPickupTo() : pickupFrom;
        double dateScore = 10.0; // dates unknown on one side
        if (pickupFrom != null) {
            if (truckTo != null && truckTo.isBefore(pickupFrom)) {
                return null; // truck is gone before the load is ready
            }
            if (truckFrom != null && truckFrom.isAfter(pickupTo.plusHours(PICKUP_GRACE_HOURS))) {
                return null; // truck arrives after the pickup window
            }
            dateScore = truckFrom == null || !truckFrom.isAfter(pickupTo) ? 20.0 : 12.0;
        }

        // ── Capacity ──
        Double loadTonnes = toTonnes(load.getWeight(), load.getWeightUnit());
        Double truckTonnes = toTonnes(truck.getAvailableCapacity(), truck.getCapacityUnit());
        double capacityScore = 10.0;
        if (loadTonnes != null && truckTonnes != null) {
            if (truckTonnes + 1e-9 < loadTonnes) {
                return null;
            }
            // Best when the load fills the truck: less empty space, better price for both.
            double fill = truckTonnes <= 0 ? 0 : loadTonnes / truckTonnes;
            capacityScore = 8.0 + 12.0 * Math.min(1.0, fill);
        }

        // ── Truck fit ──
        double truckScore = 5.0;
        if (vehicle != null) {
            if (!fits(load.getRequiredBodyType(), vehicle.getBodyType())
                    || !fits(load.getRequiredTruckType(), vehicle.getTruckType(), vehicle.getVehicleType())) {
                return null;
            }
            if (load.getRequiredTruckLength() != null && vehicle.getTruckLengthFeet() != null
                    && vehicle.getTruckLengthFeet() + 1e-9 < load.getRequiredTruckLength()) {
                return null;
            }
            truckScore = 10.0;
        }

        // ── Trust ──
        double trustScore = 0;
        if (Boolean.TRUE.equals(truck.getIsVerified())) trustScore += 5.0;
        if (truck.getRating() != null) trustScore += Math.max(0, Math.min(5.0, truck.getRating()));

        MatchScoreBreakdown b = new MatchScoreBreakdown();
        b.setRouteScore(round(routeScore));
        b.setDateScore(round(dateScore));
        b.setCapacityScore(round(capacityScore));
        b.setTruckScore(round(truckScore));
        b.setTrustScore(round(trustScore));
        return b;
    }

    public static double total(MatchScoreBreakdown b) {
        return round(nz(b.getRouteScore()) + nz(b.getDateScore()) + nz(b.getCapacityScore())
                + nz(b.getTruckScore()) + nz(b.getTrustScore()));
    }

    /** Converts a weight to tonnes. Volume and area units cannot be compared with weight, so they return null. */
    public static Double toTonnes(Double value, CapacityUnit unit) {
        if (value == null) return null;
        if (unit == null || unit == CapacityUnit.TONNE) return value;
        switch (unit) {
            case KG:
                return value / 1000.0;
            case POUND:
                return value * 0.00045359237;
            default:
                return null;
        }
    }

    /** Great-circle distance in km, or null when either point is missing. */
    public static Double distanceKm(Double lat1, Double lng1, Double lat2, Double lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) return null;
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static boolean fits(String required, String... offered) {
        if (isBlank(required) || "ANY".equalsIgnoreCase(required.trim())) return true;
        boolean anyKnown = false;
        for (String o : offered) {
            if (isBlank(o)) continue;
            anyKnown = true;
            if (normalise(o).equals(normalise(required))) return true;
        }
        return !anyKnown; // vehicle does not say: do not exclude it
    }

    private static String normalise(String s) {
        return s.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    private static boolean sameCity(String a, String b) {
        return !isBlank(a) && !isBlank(b) && a.trim().equalsIgnoreCase(b.trim());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static <T> T firstNonNull(T a, T b) {
        return a != null ? a : b;
    }

    private static double nz(Double d) {
        return d == null ? 0 : d;
    }

    private static double round(double d) {
        return Math.round(d * 10.0) / 10.0;
    }
}
