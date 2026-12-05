package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.LocationUpdateRequest;
import com.cargosetu.marketplace.dto.TripEventRequest;
import com.cargosetu.marketplace.entity.LoadPost;
import com.cargosetu.marketplace.entity.MarketplaceBooking;
import com.cargosetu.marketplace.entity.MarketplaceListing;
import com.cargosetu.marketplace.entity.MarketplaceTrip;
import com.cargosetu.marketplace.entity.MktTripLocationHistory;
import com.cargosetu.marketplace.entity.TripEvent;
import com.cargosetu.marketplace.entity.TruckPost;
import com.cargosetu.marketplace.mapper.MarketplaceTripMapper;
import com.cargosetu.marketplace.mapper.TripEventMapper;
import com.cargosetu.marketplace.repository.MarketplaceBookingRepository;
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
            if (trip != null) {
                if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), trip)) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Unauthorized to update this trip");
                    return response;
                }
                MarketplaceTripStatus oldStatus = trip.getStatus();
                MarketplaceTripStatus resolvedStatus = request.getNewStatus();
                if (resolvedStatus == null && request.getEventType() != null) {
                    resolvedStatus = EVENT_TYPE_TO_STATUS.get(request.getEventType().trim().toUpperCase());
                    if (resolvedStatus == null) {
                        log.warn("No status mapping for eventType '{}' on trip {}, status unchanged", request.getEventType(), tripId);
                    }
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

                response.setResponseCode(CommonStatusCode.SUCCESS);
            }
        } catch (Exception e) {
            log.error("Error adding trip event", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    /**
     * Notifies staff of every other company registered in the trip's start city,
     * since a truck now moving through/out of that city may be relevant to them
     * (e.g. for a return load).
     */
    private void notifyTripStarted(MarketplaceTrip trip) {
        if (trip.getStartCity() == null || trip.getStartCity().isBlank()) {
            log.warn("Trip {} started with no startCity set, skipping city-based notification", trip.getId());
            return;
        }

        List<Company> companiesInCity = companyRepository.findAllByCityIgnoreCaseAndCompanyIdNotAndIsDeletedFalse(
                trip.getStartCity().trim(), trip.getCompanyId());
        if (companiesInCity.isEmpty()) {
            return;
        }

        List<String> recipients = new ArrayList<>();
        for (Company company : companiesInCity) {
            for (Staff staff : staffRepository.findAllByCompanyIdAndIsDeletedFalse(company.getCompanyId())) {
                recipients.add("STAFF:" + staff.getStaffId());
            }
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
