package com.cargosetu.marketplace.util;

import com.cargosetu.marketplace.enums.MarketplaceTripStatus;

import java.util.List;

/**
 * The six steps an owner and a shipper see for a trip, built from the 19 detailed trip statuses:
 * Order confirmed, Reached loading, Loading completed, In transit, Reached unloading, Delivered.
 */
public final class TripSteps {

    public static final String CONFIRMED = "ORDER_CONFIRMED";
    public static final String REACHED_LOADING = "REACHED_LOADING";
    public static final String LOADED = "LOADING_COMPLETED";
    public static final String IN_TRANSIT = "IN_TRANSIT";
    public static final String REACHED_UNLOADING = "REACHED_UNLOADING";
    public static final String DELIVERED = "DELIVERED";

    public static final List<String> ORDER = List.of(CONFIRMED, REACHED_LOADING, LOADED, IN_TRANSIT, REACHED_UNLOADING, DELIVERED);

    private TripSteps() {
    }

    /** Step number 1..6 a status belongs to, or 0 for cancelled / unknown. Exceptions and disputes return 0. */
    public static int stepOf(MarketplaceTripStatus s) {
        if (s == null) return 0;
        return switch (s) {
            case BOOKED, DRIVER_ASSIGNED, VEHICLE_ASSIGNED, DRIVER_ACCEPTED -> 1;
            case REACHED_LOADING, LOADING_STARTED -> 2;
            case LOADING_COMPLETED -> 3;
            case IN_TRANSIT -> 4;
            case REACHED_DESTINATION, UNLOADING_STARTED -> 5;
            case DELIVERED, POD_UPLOADED, PAYMENT_COMPLETED, COMPLETED -> 6;
            default -> 0;
        };
    }

    /** The trip status a step moves the trip to. */
    public static MarketplaceTripStatus statusFor(String step) {
        if (step == null) return null;
        return switch (step.trim().toUpperCase()) {
            case REACHED_LOADING -> MarketplaceTripStatus.REACHED_LOADING;
            case LOADED -> MarketplaceTripStatus.LOADING_COMPLETED;
            case IN_TRANSIT -> MarketplaceTripStatus.IN_TRANSIT;
            case REACHED_UNLOADING -> MarketplaceTripStatus.REACHED_DESTINATION;
            case DELIVERED -> MarketplaceTripStatus.DELIVERED;
            default -> null;
        };
    }

    /** Location is shared with the shipper from loading completed until delivery (as on other load apps). */
    public static boolean shipperSeesLocation(int step) {
        return step >= 3 && step < 6;
    }

    /** The driver's phone should send its location while the truck heads to loading or is on the road. */
    public static boolean phoneShouldTrack(int step) {
        return step >= 1 && step < 6;
    }

    /** Distance in metres between two points (haversine). */
    public static double metres(double lat1, double lng1, double lat2, double lng2) {
        double r = 6_371_000d;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
