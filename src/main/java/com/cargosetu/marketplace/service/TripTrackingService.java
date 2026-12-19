package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.DriverLocationBatchRequest;
import com.cargosetu.marketplace.dto.DriverStepRequest;
import com.cargosetu.marketplace.dto.TripEventRequest;
import com.cargosetu.marketplace.dto.TripTrackingResponse;
import com.cargosetu.marketplace.entity.MarketplaceBooking;
import com.cargosetu.marketplace.entity.MarketplaceTrip;
import com.cargosetu.marketplace.entity.MktTripLocationHistory;
import com.cargosetu.marketplace.entity.TripEvent;
import com.cargosetu.marketplace.enums.MarketplaceTripStatus;
import com.cargosetu.marketplace.repository.MarketplaceBookingRepository;
import com.cargosetu.marketplace.repository.MarketplaceTripRepository;
import com.cargosetu.marketplace.repository.MktTripLocationHistoryRepository;
import com.cargosetu.marketplace.repository.TripEventRepository;
import com.cargosetu.marketplace.util.TripSteps;
import com.cargosetu.model.Driver;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tracking a marketplace trip from the driver's own phone (no GPS device):
 * the driver app sends its location in the background and marks the six steps,
 * the shipper and the transporter follow the truck on the order screen.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TripTrackingService {

    public static final String SOURCE_DRIVER_PHONE = "DRIVER_PHONE";
    static final String GEOFENCE_METRES = "tracking.geofence.metres";
    static final String STALE_MINUTES = "tracking.stale.minutes";

    /** Trips a driver still has work on. */
    private static final List<MarketplaceTripStatus> DRIVER_OPEN = List.of(
            MarketplaceTripStatus.BOOKED, MarketplaceTripStatus.DRIVER_ASSIGNED, MarketplaceTripStatus.VEHICLE_ASSIGNED,
            MarketplaceTripStatus.DRIVER_ACCEPTED, MarketplaceTripStatus.REACHED_LOADING, MarketplaceTripStatus.LOADING_STARTED,
            MarketplaceTripStatus.LOADING_COMPLETED, MarketplaceTripStatus.IN_TRANSIT, MarketplaceTripStatus.REACHED_DESTINATION,
            MarketplaceTripStatus.UNLOADING_STARTED, MarketplaceTripStatus.DELAYED, MarketplaceTripStatus.BREAKDOWN,
            MarketplaceTripStatus.ACCIDENT);

    private final MarketplaceTripRepository tripRepository;
    private final TripEventRepository eventRepository;
    private final MktTripLocationHistoryRepository locationRepository;
    private final MarketplaceBookingRepository bookingRepository;
    private final DriverRepository driverRepository;
    private final VehicleRepository vehicleRepository;
    private final MarketplaceTripService tripService;
    private final MarketplaceSettings settings;

    // ─── Shipper / transporter view ───

    public GenericDataDTO trackingForBooking(LoggedInUser user, Long bookingId) {
        GenericDataDTO response = new GenericDataDTO();
        MarketplaceBooking booking = bookingId == null ? null : bookingRepository.findById(bookingId).orElse(null);
        if (booking == null || user == null || user.getCompanyId() == null
                || !(user.getCompanyId().equals(booking.getShipperCompanyId())
                || user.getCompanyId().equals(booking.getTransporterCompanyId()))) {
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("Booking not found");
            return response;
        }
        MarketplaceTrip trip = tripRepository.findByBookingId(bookingId).orElse(null);
        if (trip == null) {
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("The trip starts once a truck and driver are assigned");
            return response;
        }
        boolean transporter = user.getCompanyId().equals(trip.getCompanyId())
                || user.getCompanyId().equals(booking.getTransporterCompanyId());
        response.setData(build(trip, booking, transporter));
        response.setResponseCode(CommonStatusCode.SUCCESS);
        return response;
    }

    /** Step number of a booking's trip (0 = no trip), for booking lists. */
    public Optional<MarketplaceTrip> tripOf(Long bookingId) {
        return bookingId == null ? Optional.empty() : tripRepository.findByBookingId(bookingId);
    }

    TripTrackingResponse build(MarketplaceTrip trip, MarketplaceBooking booking, boolean transporterView) {
        int step = currentStep(trip);
        List<TripEvent> events = eventRepository.findByTripIdOrderByCreatedAtAsc(trip.getId());
        List<TripTrackingResponse.Step> steps = new ArrayList<>();
        for (int i = 1; i <= TripSteps.ORDER.size(); i++) {
            final int n = i;
            LocalDateTime at = n == 1 ? trip.getCreatedAt() : events.stream()
                    .filter(e -> e.getNewStatus() != null && stepOfName(e.getNewStatus()) == n)
                    .map(e -> e.getEventTime() != null ? e.getEventTime() : e.getCreatedAt())
                    .findFirst().orElse(null);
            steps.add(TripTrackingResponse.Step.builder()
                    .number(n).code(TripSteps.ORDER.get(n - 1))
                    .done(n < step || (n == step && n == 6))
                    .current(n == step && n != 6)
                    .at(at).build());
        }

        TripTrackingResponse.TripTrackingResponseBuilder b = TripTrackingResponse.builder()
                .tripId(trip.getId()).tripNumber(trip.getTripNumber())
                .bookingId(trip.getBookingId()).bookingNumber(booking != null ? booking.getBookingNumber() : null)
                .status(trip.getStatus() != null ? trip.getStatus().name() : null)
                .step(step)
                .exception(TripSteps.stepOf(trip.getStatus()) == 0 && trip.getStatus() != null ? trip.getStatus().name() : null)
                .steps(steps)
                .startCity(trip.getStartCity()).startAddress(trip.getStartAddress())
                .startLat(trip.getStartLat()).startLng(trip.getStartLng())
                .endCity(trip.getEndCity()).endAddress(trip.getEndAddress())
                .endLat(trip.getEndLat()).endLng(trip.getEndLng())
                .transporterView(transporterView);

        if (trip.getVehicleId() != null && vehicleRepository != null) {
            vehicleRepository.findById(trip.getVehicleId()).ifPresent(v -> b.vehicleNumber(
                    v.getRegistrationNumber() != null ? v.getRegistrationNumber() : v.getVehicleNo()));
        }
        if (trip.getDriverId() != null) {
            driverRepository.findById(trip.getDriverId()).ifPresent(d -> {
                b.driverName(d.getName());
                b.driverPhone(d.getPhoneNumber() == null ? null
                        : (d.getPhoneCountryCode() != null ? d.getPhoneCountryCode() : "") + d.getPhoneNumber());
            });
        }

        boolean shared = transporterView || TripSteps.shipperSeesLocation(step) || isException(trip.getStatus());
        b.locationShared(shared);
        if (shared) {
            locationRepository.findFirstByTripIdOrderByCapturedAtDesc(trip.getId()).ifPresent(l -> {
                long minutes = l.getCapturedAt() == null ? 0 : Math.max(0, Duration.between(l.getCapturedAt(), LocalDateTime.now()).toMinutes());
                b.lat(l.getLat()).lng(l.getLng()).accuracy(l.getAccuracy()).locationSource(l.getSource())
                        .locationAt(l.getCapturedAt()).minutesSinceLocation(minutes)
                        .locationStale(TripSteps.phoneShouldTrack(step) && minutes > settings.integer(STALE_MINUTES, 30));
            });
        }
        return b.build();
    }

    // ─── Driver app ───

    /** The marketplace trips assigned to the logged-in driver that are not finished. */
    public GenericDataDTO driverTrips(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        Driver driver = driverOf(user);
        if (driver == null) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege("This account is not a driver login.");
            return response;
        }
        List<TripTrackingResponse> list = tripRepository.findByDriverIdInAndStatusIn(List.of(driver.getId()), DRIVER_OPEN).stream()
                .sorted(Comparator.comparing(MarketplaceTrip::getId))
                .map(t -> build(t, t.getBookingId() == null ? null : bookingRepository.findById(t.getBookingId()).orElse(null), true))
                .toList();
        response.setDataList(list);
        response.setResponseCode(CommonStatusCode.SUCCESS);
        return response;
    }

    @Transactional
    public GenericDataDTO driverStep(LoggedInUser user, Long tripId, DriverStepRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        MarketplaceTrip trip = driverTrip(user, tripId, response);
        if (trip == null) return response;
        MarketplaceTripStatus target = TripSteps.statusFor(request.getStep());
        if (target == null) {
            response.setResponseCode(CommonStatusCode.FAIL);
            response.setResponseMessege("Choose a trip step");
            return response;
        }
        TripEventRequest event = TripEventRequest.builder()
                .eventType(target.name()).newStatus(target)
                .lat(request.getLat()).lng(request.getLng())
                .remarks(request.getRemarks()).build();
        GenericDataDTO result = tripService.addTripEvent(user, tripId, event);
        if (CommonStatusCode.SUCCESS.equals(result.getResponseCode())) {
            MarketplaceTrip saved = tripRepository.findById(tripId).orElse(trip);
            result.setData(build(saved, saved.getBookingId() == null ? null
                    : bookingRepository.findById(saved.getBookingId()).orElse(null), true));
        }
        return result;
    }

    /**
     * Saves the points the driver's phone collected. When the truck arrives near the loading or
     * unloading point, or leaves the loading point after loading, the step moves on by itself.
     */
    @Transactional
    public GenericDataDTO driverLocations(LoggedInUser user, Long tripId, DriverLocationBatchRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        MarketplaceTrip trip = driverTrip(user, tripId, response);
        if (trip == null) return response;
        int step = currentStep(trip);
        if (!TripSteps.phoneShouldTrack(step)) {
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setData(Map.of("track", false, "step", step));
            return response;
        }
        LocalDateTime now = LocalDateTime.now();
        List<MktTripLocationHistory> rows = new ArrayList<>();
        for (DriverLocationBatchRequest.Point p : request.getPoints()) {
            if (p == null || p.getLat() == null || p.getLng() == null) continue;
            LocalDateTime at = p.getAt() == null ? now
                    : LocalDateTime.ofInstant(Instant.ofEpochMilli(p.getAt()), ZoneId.systemDefault());
            if (at.isAfter(now)) at = now; // phone clock ahead
            MktTripLocationHistory row = new MktTripLocationHistory();
            row.setTripId(trip.getId());
            row.setVehicleId(trip.getVehicleId());
            row.setLat(p.getLat());
            row.setLng(p.getLng());
            row.setAccuracy(p.getAccuracy());
            row.setSource(SOURCE_DRIVER_PHONE);
            row.setCapturedAt(at);
            rows.add(row);
        }
        rows.sort(Comparator.comparing(MktTripLocationHistory::getCapturedAt));
        locationRepository.saveAll(rows);

        if (!rows.isEmpty()) {
            MktTripLocationHistory last = rows.get(rows.size() - 1);
            autoStep(user, trip, step, last.getLat(), last.getLng());
        }
        MarketplaceTrip saved = tripRepository.findById(tripId).orElse(trip);
        int newStep = currentStep(saved);
        response.setResponseCode(CommonStatusCode.SUCCESS);
        response.setData(Map.of("track", TripSteps.phoneShouldTrack(newStep), "step", newStep, "saved", rows.size()));
        return response;
    }

    private void autoStep(LoggedInUser user, MarketplaceTrip trip, int step, double lat, double lng) {
        double radius = settings.integer(GEOFENCE_METRES, 1000);
        MarketplaceTripStatus target = null;
        String why = null;
        boolean nearStart = trip.getStartLat() != null && trip.getStartLng() != null
                && TripSteps.metres(lat, lng, trip.getStartLat(), trip.getStartLng()) <= radius;
        boolean nearEnd = trip.getEndLat() != null && trip.getEndLng() != null
                && TripSteps.metres(lat, lng, trip.getEndLat(), trip.getEndLng()) <= radius;
        if (step == 1 && nearStart) {
            target = MarketplaceTripStatus.REACHED_LOADING;
            why = "Auto: driver's phone reached the loading point";
        } else if (step == 3 && trip.getStartLat() != null && !nearStart
                && TripSteps.metres(lat, lng, trip.getStartLat(), trip.getStartLng()) > radius * 3) {
            target = MarketplaceTripStatus.IN_TRANSIT;
            why = "Auto: truck left the loading point";
        } else if (step == 4 && nearEnd) {
            target = MarketplaceTripStatus.REACHED_DESTINATION;
            why = "Auto: driver's phone reached the unloading point";
        }
        if (target == null) return;
        try {
            tripService.addTripEvent(user, trip.getId(), TripEventRequest.builder()
                    .eventType(target.name()).newStatus(target).lat(lat).lng(lng).remarks(why).build());
        } catch (Exception e) {
            log.warn("Auto step {} failed for trip {}: {}", target, trip.getId(), e.getMessage());
        }
    }

    // ─── Helpers ───

    private Driver driverOf(LoggedInUser user) {
        if (user == null || user.getStaffId() == null) return null;
        return driverRepository.findByLoginStaffId(user.getStaffId()).orElse(null);
    }

    /** The trip, when it is assigned to the logged-in driver; otherwise null with the response filled in. */
    private MarketplaceTrip driverTrip(LoggedInUser user, Long tripId, GenericDataDTO response) {
        Driver driver = driverOf(user);
        if (driver == null) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege("This account is not a driver login.");
            return null;
        }
        MarketplaceTrip trip = tripId == null ? null : tripRepository.findById(tripId).orElse(null);
        if (trip == null || !driver.getId().equals(trip.getDriverId())) {
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("Trip not found");
            return null;
        }
        return trip;
    }

    /** Current step; during an exception or dispute, the step the trip had reached. */
    int currentStep(MarketplaceTrip trip) {
        int step = TripSteps.stepOf(trip.getStatus());
        if (step > 0 || trip.getStatus() == MarketplaceTripStatus.CANCELLED) return step;
        int best = 1;
        for (TripEvent e : eventRepository.findByTripIdOrderByCreatedAtAsc(trip.getId())) {
            best = Math.max(best, stepOfName(e.getNewStatus()));
        }
        return best;
    }

    private static boolean isException(MarketplaceTripStatus s) {
        return s == MarketplaceTripStatus.DELAYED || s == MarketplaceTripStatus.BREAKDOWN || s == MarketplaceTripStatus.ACCIDENT;
    }

    private static int stepOfName(String status) {
        if (status == null) return 0;
        try {
            return TripSteps.stepOf(MarketplaceTripStatus.valueOf(status));
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }
}
