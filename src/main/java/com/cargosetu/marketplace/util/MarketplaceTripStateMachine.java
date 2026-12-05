package com.cargosetu.marketplace.util;

import com.cargosetu.marketplace.enums.MarketplaceTripStatus;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Rules for moving a marketplace trip between statuses.
 *
 * <p>The main stages run in one direction. A stage may be skipped (drivers do not always
 * record every milestone), but a trip never moves back to an earlier stage. Exceptions
 * (delayed, breakdown, accident) can be raised once the truck is at or after the loading
 * point and before delivery, and the trip then resumes at the stage it had reached.
 */
public final class MarketplaceTripStateMachine {

    /** Main stages, in order. */
    public static final List<MarketplaceTripStatus> MAIN_SEQUENCE = List.of(
            MarketplaceTripStatus.BOOKED,
            MarketplaceTripStatus.DRIVER_ASSIGNED,
            MarketplaceTripStatus.VEHICLE_ASSIGNED,
            MarketplaceTripStatus.DRIVER_ACCEPTED,
            MarketplaceTripStatus.REACHED_LOADING,
            MarketplaceTripStatus.LOADING_STARTED,
            MarketplaceTripStatus.LOADING_COMPLETED,
            MarketplaceTripStatus.IN_TRANSIT,
            MarketplaceTripStatus.REACHED_DESTINATION,
            MarketplaceTripStatus.UNLOADING_STARTED,
            MarketplaceTripStatus.DELIVERED,
            MarketplaceTripStatus.POD_UPLOADED,
            MarketplaceTripStatus.PAYMENT_COMPLETED,
            MarketplaceTripStatus.COMPLETED);

    public static final Set<MarketplaceTripStatus> EXCEPTION_STATUSES = EnumSet.of(
            MarketplaceTripStatus.DELAYED,
            MarketplaceTripStatus.BREAKDOWN,
            MarketplaceTripStatus.ACCIDENT);

    public static final Set<MarketplaceTripStatus> TERMINAL_STATUSES = EnumSet.of(
            MarketplaceTripStatus.COMPLETED,
            MarketplaceTripStatus.CANCELLED);

    /** Statuses only the transporter (the company running the truck) may set. */
    private static final Set<MarketplaceTripStatus> SHIPPER_ALLOWED = EnumSet.of(
            MarketplaceTripStatus.COMPLETED,
            MarketplaceTripStatus.DISPUTED);

    private MarketplaceTripStateMachine() {
    }

    public static int stageIndex(MarketplaceTripStatus status) {
        return status == null ? -1 : MAIN_SEQUENCE.indexOf(status);
    }

    /** True once the truck has reached the loading point (cargo is now in the transporter's hands). */
    public static boolean hasStarted(MarketplaceTripStatus status) {
        return EXCEPTION_STATUSES.contains(status)
                || stageIndex(status) >= stageIndex(MarketplaceTripStatus.REACHED_LOADING);
    }

    /** True once delivery is proven with a POD. */
    public static boolean isDeliveryProven(MarketplaceTripStatus status) {
        return stageIndex(status) >= stageIndex(MarketplaceTripStatus.POD_UPLOADED);
    }

    /**
     * Returns null when the move is allowed, otherwise the reason it is refused.
     *
     * @param current         the trip's status now
     * @param lastMainStage   the furthest main stage the trip has reached (used to resume after an exception)
     * @param target          the requested status
     * @param actorIsTransporter whether the caller's company runs the truck
     */
    public static String validate(MarketplaceTripStatus current, MarketplaceTripStatus lastMainStage,
                                  MarketplaceTripStatus target, boolean actorIsTransporter) {
        if (target == null || target == current) {
            return null; // no status change: a checkpoint or remark
        }
        if (current != null && TERMINAL_STATUSES.contains(current)) {
            return "Trip is already " + current + " and cannot change status";
        }
        if (target == MarketplaceTripStatus.CANCELLED) {
            return "Cancel the booking to cancel its trip";
        }
        if (!actorIsTransporter && !SHIPPER_ALLOWED.contains(target)) {
            return "Only the transporter can set trip status " + target;
        }
        if (target == MarketplaceTripStatus.PAYMENT_COMPLETED && !actorIsTransporter) {
            return "Only the transporter (who receives the payment) can confirm payment";
        }

        if (target == MarketplaceTripStatus.DISPUTED) {
            return null;
        }
        if (current == MarketplaceTripStatus.DISPUTED) {
            return target == MarketplaceTripStatus.COMPLETED && isDeliveryProven(lastMainStage)
                    ? null
                    : "Trip is under dispute; it can only be completed once the POD is uploaded";
        }

        if (EXCEPTION_STATUSES.contains(target)) {
            int at = stageIndex(lastMainStage);
            if (at < stageIndex(MarketplaceTripStatus.REACHED_LOADING)
                    || at >= stageIndex(MarketplaceTripStatus.DELIVERED)) {
                return target + " can only be reported between reaching the loading point and delivery";
            }
            return null;
        }

        int from = stageIndex(lastMainStage);
        int to = stageIndex(target);
        if (to < 0) {
            return "Unknown trip status " + target;
        }
        if (to < from) {
            return "Trip cannot move back from " + lastMainStage + " to " + target;
        }
        if (target == MarketplaceTripStatus.COMPLETED && !isDeliveryProven(lastMainStage)) {
            return "Upload the POD before completing the trip";
        }
        if (target == MarketplaceTripStatus.PAYMENT_COMPLETED && !isDeliveryProven(lastMainStage)) {
            return "Payment can be confirmed only after the POD is uploaded";
        }
        return null;
    }
}
