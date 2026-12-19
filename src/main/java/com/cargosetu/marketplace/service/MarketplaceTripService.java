package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.LocationUpdateRequest;
import com.cargosetu.marketplace.dto.TripEventRequest;
import com.cargosetu.marketplace.dto.TripLocationResponse;
import com.cargosetu.marketplace.entity.LoadPost;
import com.cargosetu.marketplace.entity.MarketplaceBooking;
import com.cargosetu.marketplace.entity.MarketplaceListing;
import com.cargosetu.marketplace.entity.MarketplaceTrip;
import com.cargosetu.marketplace.entity.MktTripLocationHistory;
import com.cargosetu.marketplace.entity.TripEvent;
import com.cargosetu.marketplace.entity.TruckPost;
import com.cargosetu.marketplace.mapper.MarketplaceTripMapper;
import com.cargosetu.marketplace.mapper.TripEventMapper;
import com.cargosetu.marketplace.enums.BookingStatus;
import com.cargosetu.marketplace.enums.ListingStatus;
import com.cargosetu.marketplace.enums.ListingType;
import com.cargosetu.marketplace.repository.MarketplaceBookingRepository;
import com.cargosetu.marketplace.repository.MarketplaceListingRepository;
import com.cargosetu.marketplace.util.MarketplaceTripStateMachine;
import com.cargosetu.marketplace.repository.MarketplaceTripRepository;
import com.cargosetu.marketplace.repository.MktTripLocationHistoryRepository;
import com.cargosetu.marketplace.repository.TripEventRepository;
import com.cargosetu.model.Company;
import com.cargosetu.model.Driver;
import com.cargosetu.model.Staff;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.cargosetu.marketplace.enums.MarketplaceTripStatus;

@Service
@Slf4j
@RequiredArgsConstructor
public class MarketplaceTripService {

    private static final Map<String, MarketplaceTripStatus> EVENT_TYPE_TO_STATUS = Map.ofEntries(
            Map.entry("TRIP_CREATED", MarketplaceTripStatus.BOOKED),
            Map.entry("DRIVER_ASSIGNED", MarketplaceTripStatus.DRIVER_ASSIGNED),
            Map.entry("VEHICLE_ASSIGNED", MarketplaceTripStatus.VEHICLE_ASSIGNED),
            Map.entry("DRIVER_ACCEPTED", MarketplaceTripStatus.DRIVER_ACCEPTED),
            Map.entry("REACHED_LOADING", MarketplaceTripStatus.REACHED_LOADING),
            Map.entry("LOADING_STARTED", MarketplaceTripStatus.LOADING_STARTED),
            Map.entry("LOADING_COMPLETED", MarketplaceTripStatus.LOADING_COMPLETED),
            Map.entry("LOADING_COMPLETE", MarketplaceTripStatus.LOADING_COMPLETED),
            Map.entry("UNLOADING_COMPLETE", MarketplaceTripStatus.DELIVERED),
            Map.entry("UNLOADING_COMPLETED", MarketplaceTripStatus.DELIVERED),
            Map.entry("IN_TRANSIT_CHECKPOINT", MarketplaceTripStatus.IN_TRANSIT),
            Map.entry("IN_TRANSIT", MarketplaceTripStatus.IN_TRANSIT),
            Map.entry("REACHED_DESTINATION", MarketplaceTripStatus.REACHED_DESTINATION),
            Map.entry("UNLOADING_STARTED", MarketplaceTripStatus.UNLOADING_STARTED),
            Map.entry("REACHED_UNLOADING", MarketplaceTripStatus.UNLOADING_STARTED),
            Map.entry("DELIVERED", MarketplaceTripStatus.DELIVERED),
            Map.entry("POD_UPLOADED", MarketplaceTripStatus.POD_UPLOADED),
            Map.entry("PAYMENT_COMPLETED", MarketplaceTripStatus.PAYMENT_COMPLETED),
            Map.entry("COMPLETED", MarketplaceTripStatus.COMPLETED),
            Map.entry("DELAYED", MarketplaceTripStatus.DELAYED),
            Map.entry("BREAKDOWN", MarketplaceTripStatus.BREAKDOWN),
            Map.entry("ACCIDENT", MarketplaceTripStatus.ACCIDENT),
            Map.entry("CANCELLED", MarketplaceTripStatus.CANCELLED),
            Map.entry("DISPUTED", MarketplaceTripStatus.DISPUTED)
    );

    private static final List<MarketplaceTripStatus> ACTIVE_STATUSES = List.of(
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
            MarketplaceTripStatus.DELAYED);

    private final MarketplaceTripRepository tripRepository;
    private final TripEventRepository eventRepository;
    private final MktTripLocationHistoryRepository locationHistoryRepository;
    private final MarketplaceTripMapper tripMapper;
    private final TripEventMapper eventMapper;
    private final MarketplaceAuditService auditService;
    private final CompanyRepository companyRepository;
    private final StaffRepository staffRepository;
    private final DriverRepository driverRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final MarketplaceBookingRepository bookingRepository;
    private final MarketplaceListingRepository listingRepository;

    /**
     * A trip is visible to the transporter (trip.companyId) and to the
     * shipper on the underlying booking, since both sides track the same trip.
     */
    private boolean isParticipant(Integer companyId, MarketplaceTrip trip) {
        if (companyId == null || trip == null) return false;
        if (companyId.equals(trip.getCompanyId())) return true;
        if (trip.getBookingId() == null) return false;
        MarketplaceBooking booking = bookingRepository.findById(trip.getBookingId()).orElse(null);
        return booking != null
                && (companyId.equals(booking.getShipperCompanyId()) || companyId.equals(booking.getTransporterCompanyId()));
    }

    /**
     * Creates the trip once the booking has both a vehicle and a driver (trip columns are NOT NULL).
     * A load booked through an accepted offer has neither yet: the trip is then created later,
     * when the transporter assigns them (BookingService#assignVehicleDriver). Idempotent.
     */
    @Transactional
    public MarketplaceTrip createTripIfReady(MarketplaceBooking booking) {
        if (booking == null || booking.getId() == null
                || booking.getVehicleId() == null || booking.getDriverId() == null) {
            return null;
        }
        if (tripRepository.findByBookingId(booking.getId()).isPresent()) {
            return null;
        }
        return createTripFromBooking(booking);
    }

    @Transactional
    public MarketplaceTrip createTripFromBooking(MarketplaceBooking booking) {
        MarketplaceTrip trip = new MarketplaceTrip();
        trip.setTripNumber(com.cargosetu.marketplace.util.MarketplaceNumbers.next("MT"));
        trip.setBookingId(booking.getId());
        trip.setVehicleId(booking.getVehicleId());
        trip.setDriverId(booking.getDriverId());
        trip.setCompanyId(booking.getTransporterCompanyId());
        trip.setStatus(MarketplaceTripStatus.BOOKED);

        MarketplaceListing listing = booking.getListing();
        if (listing != null) {
            LoadPost loadPost = listing.getLoadPost();
            TruckPost truckPost = listing.getTruckPost();
            if (loadPost != null) {
                trip.setStartCity(loadPost.getOriginCity());
                trip.setStartAddress(loadPost.getOriginAddress());
                trip.setStartLat(loadPost.getOriginLat());
                trip.setStartLng(loadPost.getOriginLng());
                trip.setEndCity(loadPost.getDestinationCity());
                trip.setEndAddress(loadPost.getDestinationAddress());
                trip.setEndLat(loadPost.getDestinationLat());
                trip.setEndLng(loadPost.getDestinationLng());
            } else if (truckPost != null) {
                String startCity = truckPost.getCurrentCity() != null ? truckPost.getCurrentCity() : truckPost.getRouteFrom();
                trip.setStartCity(startCity);
                trip.setStartAddress(truckPost.getCurrentAddress());
                trip.setStartLat(truckPost.getCurrentLat() != null ? truckPost.getCurrentLat() : truckPost.getRouteFromLat());
                trip.setStartLng(truckPost.getCurrentLng() != null ? truckPost.getCurrentLng() : truckPost.getRouteFromLng());
                trip.setEndCity(truckPost.getRouteTo());
                trip.setEndLat(truckPost.getRouteToLat());
                trip.setEndLng(truckPost.getRouteToLng());
            }
        }

        trip = tripRepository.save(trip);

        TripEvent event = new TripEvent();
        event.setTripId(trip.getId());
        event.setEventType("TRIP_CREATED");
        event.setEventTime(LocalDateTime.now());
        event.setNewStatus(MarketplaceTripStatus.BOOKED.name());
        eventRepository.save(event);

        return trip;
    }

    public GenericDataDTO getTrip(LoggedInUser user, Long tripId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findById(tripId).orElse(null);
            if (trip == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to view this trip");
                return response;
            }
            response.setData(tripMapper.toDto(trip));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getTripByBooking(LoggedInUser user, Long bookingId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findByBookingId(bookingId).orElse(null);
            if (trip == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to view this trip");
                return response;
            }
            response.setData(tripMapper.toDto(trip));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    @Transactional
    public GenericDataDTO addTripEvent(LoggedInUser user, Long tripId, TripEventRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findById(tripId).orElse(null);
            if (trip == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Trip not found");
                return response;
            }
            if (user == null || user.getCompanyId() == null || !isParticipant(user.getCompanyId(), trip)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to update this trip");
                return response;
            }
            {
                MarketplaceTripStatus oldStatus = trip.getStatus();
                MarketplaceTripStatus resolvedStatus = request.getNewStatus();
                if (resolvedStatus == null && request.getEventType() != null) {
                    resolvedStatus = EVENT_TYPE_TO_STATUS.get(request.getEventType().trim().toUpperCase());
                    if (resolvedStatus == null) {
                        log.warn("No status mapping for eventType '{}' on trip {}, status unchanged", request.getEventType(), tripId);
                    }
                }

                boolean actorIsTransporter = user.getCompanyId().equals(trip.getCompanyId());
                MarketplaceTripStatus lastMainStage = lastMainStage(trip);
                String refusal = MarketplaceTripStateMachine.validate(oldStatus, lastMainStage, resolvedStatus, actorIsTransporter);
                if (refusal != null) {
                    response.setResponseCode(CommonStatusCode.FAIL);
                    response.setResponseMessege(refusal);
                    return response;
                }

                if (resolvedStatus != null) {
                    trip.setStatus(resolvedStatus);
                }

                boolean tripJustStarted = MarketplaceTripStatus.IN_TRANSIT == trip.getStatus() && trip.getActualStartTime() == null;
                if (tripJustStarted) {
                    trip.setActualStartTime(LocalDateTime.now());
                } else if (MarketplaceTripStatus.DELIVERED == trip.getStatus()) {
                    trip.setActualEndTime(LocalDateTime.now());
                }

                tripRepository.save(trip);

                if (tripJustStarted) {
                    notifyTripStarted(trip);
                }

                String oldName = oldStatus != null ? oldStatus.name() : null;
                String newName = trip.getStatus() != null ? trip.getStatus().name() : null;

                TripEvent event = new TripEvent();
                event.setTripId(trip.getId());
                event.setEventType(request.getEventType());
                event.setEventTime(LocalDateTime.now());
                event.setLocation(request.getLocation());
                event.setLat(request.getLat());
                event.setLng(request.getLng());
                event.setEvidenceFileRef(request.getEvidenceFileRef());
                event.setActorStaffId(user.getStaffId());
                event.setPreviousStatus(oldName);
                event.setNewStatus(newName);
                event.setRemarks(request.getRemarks());
                eventRepository.save(event);

                auditService.logEvent(user.getCompanyId(), user.getStaffId(), "MarketplaceTrip", tripId, "UPDATE_STATUS", oldName, newName);

                if (oldStatus != trip.getStatus()) {
                    syncBookingWithTrip(trip);
                }

                response.setResponseCode(CommonStatusCode.SUCCESS);
            }
        } catch (Exception e) {
            log.error("Error adding trip event", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    /** The furthest main stage this trip has reached, looking through its event history when it is in an exception or dispute. */
    private MarketplaceTripStatus lastMainStage(MarketplaceTrip trip) {
        MarketplaceTripStatus best = MarketplaceTripStateMachine.stageIndex(trip.getStatus()) >= 0 ? trip.getStatus() : null;
        for (TripEvent e : eventRepository.findByTripIdOrderByCreatedAtAsc(trip.getId())) {
            if (e.getNewStatus() == null) continue;
            MarketplaceTripStatus s;
            try {
                s = MarketplaceTripStatus.valueOf(e.getNewStatus());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (MarketplaceTripStateMachine.stageIndex(s) > MarketplaceTripStateMachine.stageIndex(best)) {
                best = s;
            }
        }
        return best != null ? best : MarketplaceTripStatus.BOOKED;
    }

    /**
     * Keeps the booking (and its listing) in step with the trip:
     * truck at the loading point = booking IN_PROGRESS, POD uploaded = booking COMPLETED,
     * trip disputed = booking DISPUTED.
     */
    private void syncBookingWithTrip(MarketplaceTrip trip) {
        if (trip.getBookingId() == null) return;
        MarketplaceBooking booking = bookingRepository.findById(trip.getBookingId()).orElse(null);
        if (booking == null) return;
        BookingStatus before = booking.getStatus();
        MarketplaceTripStatus ts = trip.getStatus();

        if (ts == MarketplaceTripStatus.DISPUTED) {
            booking.setStatus(BookingStatus.DISPUTED);
        } else if (MarketplaceTripStateMachine.isDeliveryProven(ts) || ts == MarketplaceTripStatus.COMPLETED) {
            booking.setStatus(BookingStatus.COMPLETED);
        } else if (MarketplaceTripStateMachine.hasStarted(ts)
                && (before == BookingStatus.CONFIRMED || before == BookingStatus.ACCEPTED)) {
            booking.setStatus(BookingStatus.IN_PROGRESS);
        }
        if (booking.getStatus() == before) return;

        booking.setUpdatedAt(LocalDateTime.now());
        bookingRepository.save(booking);
        auditService.logEvent(trip.getCompanyId(), null, "MarketplaceBooking", booking.getId(), "TRIP_SYNC",
                before != null ? before.name() : null, booking.getStatus().name());

        MarketplaceListing listing = booking.getListing();
        if (listing == null) return;
        if (booking.getStatus() == BookingStatus.IN_PROGRESS && listing.getStatus() == ListingStatus.BOOKED
                && listing.getType() == ListingType.LOAD_POST) {
            listing.setStatus(ListingStatus.IN_PROGRESS);
            listingRepository.save(listing);
        } else if (booking.getStatus() == BookingStatus.COMPLETED) {
            boolean othersOpen = bookingRepository.findByListingIdAndStatusIn(listing.getId(), List.of(
                            BookingStatus.REQUESTED, BookingStatus.PENDING_APPROVAL, BookingStatus.COUNTERED,
                            BookingStatus.ACCEPTED, BookingStatus.PENDING_PAYMENT, BookingStatus.CONFIRMED,
                            BookingStatus.IN_PROGRESS, BookingStatus.DISPUTED))
                    .stream().anyMatch(b -> !b.getId().equals(booking.getId()));
            if (!othersOpen && listing.getStatus() != ListingStatus.CANCELLED && listing.getStatus() != ListingStatus.CLOSED) {
                listing.setStatus(ListingStatus.COMPLETED);
                listingRepository.save(listing);
            }
        }
    }

    /** The booking's trip, if a truck and driver have been assigned. */
    public java.util.Optional<MarketplaceTrip> findByBooking(Long bookingId) {
        return bookingId == null ? java.util.Optional.empty() : tripRepository.findByBookingId(bookingId);
    }

    /** True when the booking's trip has reached the loading point, so the cargo is in the transporter's hands. */
    public boolean hasTripStarted(Long bookingId) {
        return bookingId != null && tripRepository.findByBookingId(bookingId)
                .map(t -> MarketplaceTripStateMachine.hasStarted(t.getStatus()))
                .orElse(false);
    }

    /** Cancels the booking's trip, if one exists and it is not finished. Called when the booking is cancelled. */
    @Transactional
    public void cancelTripForBooking(Long bookingId, LoggedInUser user, String reason) {
        if (bookingId == null) return;
        tripRepository.findByBookingId(bookingId).ifPresent(trip -> {
            if (MarketplaceTripStateMachine.TERMINAL_STATUSES.contains(trip.getStatus())) return;
            MarketplaceTripStatus old = trip.getStatus();
            trip.setStatus(MarketplaceTripStatus.CANCELLED);
            tripRepository.save(trip);
            TripEvent event = new TripEvent();
            event.setTripId(trip.getId());
            event.setEventType("CANCELLED");
            event.setEventTime(LocalDateTime.now());
            event.setActorStaffId(user != null ? user.getStaffId() : null);
            event.setPreviousStatus(old != null ? old.name() : null);
            event.setNewStatus(MarketplaceTripStatus.CANCELLED.name());
            event.setRemarks(reason);
            eventRepository.save(event);
        });
    }

    /**
     * Tells the shipper on this trip's booking that their cargo is on the move.
     * Only the booking's own shipper is notified: trip details are not shared with other companies.
     */
    private void notifyTripStarted(MarketplaceTrip trip) {
        if (trip.getBookingId() == null) {
            return;
        }
        Integer shipperCompanyId = bookingRepository.findById(trip.getBookingId())
                .map(MarketplaceBooking::getShipperCompanyId)
                .orElse(null);
        if (shipperCompanyId == null || shipperCompanyId.equals(trip.getCompanyId())) {
            return;
        }

        List<String> recipients = new ArrayList<>();
        for (Staff staff : staffRepository.findAllByCompanyIdAndIsDeletedFalse(shipperCompanyId)) {
            recipients.add("STAFF:" + staff.getStaffId());
        }
        if (recipients.isEmpty()) {
            return;
        }

        String driverName = trip.getDriverId() != null
                ? driverRepository.findById(trip.getDriverId()).map(Driver::getName).orElse("")
                : "";

        Map<String, Object> variables = new HashMap<>();
        variables.put("tripNumber", trip.getTripNumber());
        variables.put("driverName", driverName);
        variables.put("sourceCity", trip.getStartCity());
        variables.put("destinationCity", trip.getEndCity());

        eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.TRIP_START, recipients, NotificationChannel.PUSH, variables));
    }

    @Transactional
    public GenericDataDTO updateLocation(LoggedInUser user, Long tripId, LocationUpdateRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findById(tripId).orElse(null);
            if (trip != null) {
                if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Unauthorized to update this trip");
                    return response;
                }
                MktTripLocationHistory location = new MktTripLocationHistory();
                location.setTripId(trip.getId());
                location.setVehicleId(trip.getVehicleId());
                location.setLat(request.getLat());
                location.setLng(request.getLng());
                location.setAccuracy(request.getAccuracy());
                location.setSource(request.getSource());
                location.setCapturedAt(LocalDateTime.now());
                locationHistoryRepository.save(location);
                response.setResponseCode(CommonStatusCode.SUCCESS);
            }
        } catch (Exception e) {
            log.error("Error updating trip location", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getLatestLocation(LoggedInUser user, Long tripId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findById(tripId).orElse(null);
            if (trip == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to view this trip");
                return response;
            }
            MktTripLocationHistory location = locationHistoryRepository
                    .findFirstByTripIdOrderByCapturedAtDesc(tripId).orElse(null);
            if (location == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("No location recorded for this trip yet");
                return response;
            }
            response.setData(TripLocationResponse.builder()
                    .tripId(location.getTripId())
                    .vehicleId(location.getVehicleId())
                    .lat(location.getLat())
                    .lng(location.getLng())
                    .accuracy(location.getAccuracy())
                    .source(location.getSource())
                    .capturedAt(location.getCapturedAt())
                    .build());
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error fetching latest trip location", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getTripTimeline(LoggedInUser user, Long tripId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceTrip trip = tripRepository.findById(tripId).orElse(null);
            if (trip == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to view this trip");
                return response;
            }
            response.setDataList(eventMapper.toResponseList(eventRepository.findByTripIdOrderByCreatedAtAsc(tripId)));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getActiveTrips(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            response.setDataList(tripRepository.findByCompanyIdAndStatusIn(user.getCompanyId(), ACTIVE_STATUSES).stream().map(tripMapper::toDto).toList());
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }
}
