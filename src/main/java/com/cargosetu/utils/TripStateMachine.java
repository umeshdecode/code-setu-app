package com.cargosetu.utils;

import com.cargosetu.model.TripStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Allowed status changes for a fleet (ERP) trip. Mirrors the transition table the web app
 * already shows (code-setu-app-ui trip.component.ts), so the server now enforces what the
 * screens offer.
 */
public final class TripStateMachine {

    public static final Set<TripStatus> INTERRUPTIONS = EnumSet.of(
            TripStatus.ON_HOLD, TripStatus.BREAKDOWN, TripStatus.DELAYED);

    public static final Set<TripStatus> FINISHED = EnumSet.of(
            TripStatus.COMPLETED, TripStatus.CLOSED, TripStatus.CANCELLED);

    /** Statuses in which the vehicle is out on the job. */
    public static final Set<TripStatus> VEHICLE_ON_ROAD = EnumSet.of(
            TripStatus.STARTED, TripStatus.IN_PROGRESS, TripStatus.REACHED_PICKUP, TripStatus.LOADING,
            TripStatus.IN_TRANSIT, TripStatus.REACHED_DESTINATION, TripStatus.UNLOADING,
            TripStatus.ON_HOLD, TripStatus.BREAKDOWN, TripStatus.DELAYED);

    private static final Map<TripStatus, Set<TripStatus>> NEXT = new EnumMap<>(TripStatus.class);

    static {
        NEXT.put(TripStatus.CREATED, EnumSet.of(TripStatus.DRIVER_ASSIGNED, TripStatus.CANCELLED));
        NEXT.put(TripStatus.DRIVER_ASSIGNED, EnumSet.of(TripStatus.VEHICLE_ASSIGNED, TripStatus.CANCELLED));
        NEXT.put(TripStatus.VEHICLE_ASSIGNED, EnumSet.of(TripStatus.READY_FOR_DISPATCH, TripStatus.CANCELLED));
        NEXT.put(TripStatus.READY_FOR_DISPATCH, EnumSet.of(TripStatus.STARTED, TripStatus.ON_HOLD, TripStatus.CANCELLED));
        NEXT.put(TripStatus.STARTED, EnumSet.of(TripStatus.REACHED_PICKUP, TripStatus.ON_HOLD, TripStatus.BREAKDOWN, TripStatus.DELAYED, TripStatus.CANCELLED));
        NEXT.put(TripStatus.REACHED_PICKUP, EnumSet.of(TripStatus.LOADING, TripStatus.ON_HOLD, TripStatus.BREAKDOWN));
        NEXT.put(TripStatus.LOADING, EnumSet.of(TripStatus.IN_TRANSIT, TripStatus.ON_HOLD));
        NEXT.put(TripStatus.IN_TRANSIT, EnumSet.of(TripStatus.REACHED_DESTINATION, TripStatus.ON_HOLD, TripStatus.BREAKDOWN, TripStatus.DELAYED));
        NEXT.put(TripStatus.REACHED_DESTINATION, EnumSet.of(TripStatus.UNLOADING));
        NEXT.put(TripStatus.UNLOADING, EnumSet.of(TripStatus.COMPLETED));
        NEXT.put(TripStatus.COMPLETED, EnumSet.of(TripStatus.CLOSED));
        NEXT.put(TripStatus.CLOSED, EnumSet.noneOf(TripStatus.class));
        NEXT.put(TripStatus.CANCELLED, EnumSet.noneOf(TripStatus.class));
        // Older statuses still found on existing rows.
        NEXT.put(TripStatus.ASSIGNED, EnumSet.of(TripStatus.READY_FOR_DISPATCH, TripStatus.STARTED, TripStatus.CANCELLED));
        NEXT.put(TripStatus.IN_PROGRESS, EnumSet.of(TripStatus.REACHED_DESTINATION, TripStatus.UNLOADING, TripStatus.COMPLETED,
                TripStatus.ON_HOLD, TripStatus.BREAKDOWN, TripStatus.DELAYED));
    }

    private TripStateMachine() {
    }

    /**
     * Returns null when the move is allowed, otherwise the reason it is refused.
     *
     * @param history newest-first list of statuses the trip has had, used to resume after an interruption
     */
    public static String validate(TripStatus current, TripStatus target, List<String> history) {
        if (target == null || target == current) {
            return null;
        }
        if (current == null) {
            return null; // legacy row with no status: accept the first one set
        }
        if (INTERRUPTIONS.contains(current)) {
            TripStatus resumeTo = lastActive(history);
            if (target == TripStatus.CANCELLED || target == TripStatus.STARTED || target == resumeTo) {
                return null;
            }
            return "Trip is " + current + ": it can resume to " + (resumeTo != null ? resumeTo : TripStatus.STARTED)
                    + " or be cancelled";
        }
        Set<TripStatus> allowed = NEXT.getOrDefault(current, EnumSet.noneOf(TripStatus.class));
        if (!allowed.contains(target)) {
            return "Trip cannot move from " + current + " to " + target
                    + (allowed.isEmpty() ? "" : ". Allowed next: " + allowed);
        }
        return null;
    }

    private static TripStatus lastActive(List<String> history) {
        if (history == null) return null;
        for (String s : history) {
            if (s == null) continue;
            try {
                TripStatus st = TripStatus.valueOf(s);
                if (!INTERRUPTIONS.contains(st) && st != TripStatus.CANCELLED) return st;
            } catch (IllegalArgumentException ignored) {
                // unknown legacy value
            }
        }
        return null;
    }
}
