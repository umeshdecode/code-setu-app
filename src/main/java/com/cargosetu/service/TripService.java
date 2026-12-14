package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.dto.TripDTO;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.mapper.TripMapper;
import com.cargosetu.model.*;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.repo.*;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.SecurityUtils;
import com.cargosetu.utils.TripStateMachine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class TripService {

    /** Which status transitions push a lifecycle notification, and under which event type. */
    private static final Map<TripStatus, NotificationEventType> STATUS_LIFECYCLE_EVENTS = Map.of(
            TripStatus.STARTED, NotificationEventType.TRIP_START,
            TripStatus.REACHED_PICKUP, NotificationEventType.TRIP_REACHED_PICKUP,
            TripStatus.LOADING, NotificationEventType.TRIP_LOADING,
            TripStatus.IN_TRANSIT, NotificationEventType.TRIP_IN_TRANSIT,
            TripStatus.REACHED_DESTINATION, NotificationEventType.TRIP_REACHED_DESTINATION,
            TripStatus.UNLOADING, NotificationEventType.TRIP_UNLOADING,
            TripStatus.COMPLETED, NotificationEventType.TRIP_END,
            TripStatus.CLOSED, NotificationEventType.TRIP_CLOSED
    );

    private final TripRepository tripRepository;
    private final TripMapper tripMapper;
    private final ShiftingRepository shiftingRepository;
    private final DriverRepository driverRepository;
    private final VehicleRepository vehicleRepository;
    private final TripStatusHistoryRepository tripStatusHistoryRepository;
    private final StaffRepository staffRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final DriverVehicleAssignmentRepository driverVehicleAssignmentRepository;
    public TripService(TripRepository tripRepository,
                       TripMapper tripMapper,
                       ShiftingRepository shiftingRepository,
                       DriverRepository driverRepository,
                       VehicleRepository vehicleRepository,
                       TripStatusHistoryRepository tripStatusHistoryRepository,
                       StaffRepository staffRepository,
                       ApplicationEventPublisher eventPublisher,
                       DriverVehicleAssignmentRepository driverVehicleAssignmentRepository) {
        this.tripRepository = tripRepository;
        this.tripMapper = tripMapper;
        this.shiftingRepository = shiftingRepository;
        this.driverRepository = driverRepository;
        this.vehicleRepository = vehicleRepository;
        this.tripStatusHistoryRepository = tripStatusHistoryRepository;
        this.staffRepository = staffRepository;
        this.eventPublisher = eventPublisher;
        this.driverVehicleAssignmentRepository = driverVehicleAssignmentRepository;
    }

    /**
     * Trip.companyId is not reliably populated by the create/update flow;
     * the Shifting a trip is linked to always carries the real company.
     */
    private Integer effectiveCompanyId(Trip trip) {
        return trip.getCompanyId() != null
                ? trip.getCompanyId()
                : (trip.getShifting() != null ? trip.getShifting().getCompanyId() : null);
    }

    /**
     * Pushes a "trip assigned" notification to the trip's company staff.
     *
     * Drivers cannot be notified directly: Driver (model/Driver.java) is pure
     * operational master data (name/phone/email/license) with no link to a
     * Staff login account, so it cannot own a push token. Until a driver-login
     * feature exists, this notifies the company's staff/dispatchers instead.
     */
    private void publishTripAssignedNotification(Trip trip) {
        Integer companyId = effectiveCompanyId(trip);
        if (companyId == null) {
            return;
        }
        List<Staff> staff = staffRepository.findAllByCompanyIdAndIsDeletedFalse(companyId);
        if (staff.isEmpty()) {
            return;
        }
        List<String> recipients = staff.stream()
                .map(s -> "STAFF:" + s.getStaffId())
                .toList();

        Map<String, Object> variables = new HashMap<>();
        variables.put("tripNumber", trip.getTripNumber());
        variables.put("driverName", trip.getDriver() != null ? trip.getDriver().getName() : "");
        variables.put("vehicleId", trip.getVehicle() != null ? trip.getVehicle().getId() : "");
        variables.put("sourceCity", trip.getShifting() != null ? trip.getShifting().getShiftFromCity() : "");
        variables.put("destinationCity", trip.getShifting() != null ? trip.getShifting().getShiftToCity() : "");

        eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.TRIP_ASSIGNED_STAFF, recipients, NotificationChannel.PUSH, variables));
    }

    /**
     * Pushes a TRIP_START/TRIP_END notification to the trip's company staff (PUSH)
     * and to the trip's customer (EMAIL), when their contact info is available.
     */
    private void publishTripLifecycleNotification(Trip trip, NotificationEventType eventType) {
        Integer companyId = effectiveCompanyId(trip);

        Map<String, Object> variables = new HashMap<>();
        variables.put("tripNumber", trip.getTripNumber());
        variables.put("driverName", trip.getDriver() != null ? trip.getDriver().getName() : "");
        variables.put("driverPhone", trip.getDriver() != null ? trip.getDriver().getPhoneNumber() : "");
        variables.put("sourceCity", trip.getShifting() != null ? trip.getShifting().getShiftFromCity() : "");
        variables.put("destinationCity", trip.getShifting() != null ? trip.getShifting().getShiftToCity() : "");

        if (companyId != null) {
            List<Staff> staff = staffRepository.findAllByCompanyIdAndIsDeletedFalse(companyId);
            if (!staff.isEmpty()) {
                List<String> staffRecipients = staff.stream()
                        .map(s -> "STAFF:" + s.getStaffId())
                        .toList();
                eventPublisher.publishEvent(new GenericNotificationEvent(
                        eventType, staffRecipients, NotificationChannel.PUSH, variables));
            }
        }

        if (trip.getShifting() != null && trip.getShifting().getCustomer() != null) {
            Customer customer = trip.getShifting().getCustomer();
            if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
                Map<String, Object> customerVariables = new HashMap<>(variables);
                customerVariables.put("name", customer.getFirstName() != null ? customer.getFirstName() : "");
                eventPublisher.publishEvent(new GenericNotificationEvent(
                        eventType, List.of(customer.getEmail()), NotificationChannel.EMAIL, customerVariables,
                        customer.getPreferredLanguage()));
            }
        }
    }

    /** A business rule a trip change breaks; reported to the caller as FAIL with its message. */
    static class TripRuleViolation extends RuntimeException {
        TripRuleViolation(String message) {
            super(message);
        }
    }

    /**
     * Refuses a driver/vehicle that cannot take this trip: another company's, inactive or in the workshop,
     * already on another live trip, or with an expired licence, insurance or pollution certificate.
     */
    private void checkAssignment(Trip trip, Long excludeTripId) {
        Integer companyId = effectiveCompanyId(trip);
        LocalDate today = LocalDate.now();
        Driver driver = trip.getDriver();
        if (driver != null) {
            if (companyId != null && driver.getCompanyId() != null && !companyId.equals(driver.getCompanyId())) {
                throw new TripRuleViolation("Driver belongs to another company");
            }
            if ("INACTIVE".equalsIgnoreCase(driver.getStatus()) || "SUSPENDED".equalsIgnoreCase(driver.getStatus())) {
                throw new TripRuleViolation("Driver " + driver.getName() + " is " + driver.getStatus());
            }
            if (driver.getLicenseExpiryDate() != null && driver.getLicenseExpiryDate().isBefore(today)) {
                throw new TripRuleViolation("Driver " + driver.getName() + "'s licence expired on " + driver.getLicenseExpiryDate());
            }
            List<Trip> busy = tripRepository.findLiveTripsForDriver(driver.getId(), TripStateMachine.FINISHED, excludeTripId);
            if (busy != null && !busy.isEmpty()) {
                throw new TripRuleViolation("Driver " + driver.getName() + " is already on trip " + busy.get(0).getTripNumber());
            }
        }
        Vehicle vehicle = trip.getVehicle();
        if (vehicle != null) {
            if (companyId != null && vehicle.getCompanyId() != null && !companyId.equals(vehicle.getCompanyId())) {
                throw new TripRuleViolation("Vehicle belongs to another company");
            }
            if ("MAINTENANCE".equalsIgnoreCase(vehicle.getStatus()) || "OUT_OF_SERVICE".equalsIgnoreCase(vehicle.getStatus())) {
                throw new TripRuleViolation("Vehicle " + vehicle.getVehicleNo() + " is " + vehicle.getStatus());
            }
            if (vehicle.getInsuranceExpiryDate() != null && vehicle.getInsuranceExpiryDate().isBefore(today)) {
                throw new TripRuleViolation("Vehicle " + vehicle.getVehicleNo() + "'s insurance expired on " + vehicle.getInsuranceExpiryDate());
            }
            if (vehicle.getPollutionExpiryDate() != null && vehicle.getPollutionExpiryDate().isBefore(today)) {
                throw new TripRuleViolation("Vehicle " + vehicle.getVehicleNo() + "'s pollution certificate expired on " + vehicle.getPollutionExpiryDate());
            }
            List<Trip> busy = tripRepository.findLiveTripsForVehicle(vehicle.getId(), TripStateMachine.FINISHED, excludeTripId);
            if (busy != null && !busy.isEmpty()) {
                throw new TripRuleViolation("Vehicle " + vehicle.getVehicleNo() + " is already on trip " + busy.get(0).getTripNumber());
            }
        }
    }

    /** Marks the vehicle ON_TRIP while the trip is on the road and AVAILABLE again once it is finished. */
    private void syncVehicleStatus(Trip trip) {
        Vehicle vehicle = trip.getVehicle();
        if (vehicle == null || trip.getStatus() == null) return;
        String wanted = null;
        if (TripStateMachine.VEHICLE_ON_ROAD.contains(trip.getStatus())) {
            wanted = "ON_TRIP";
        } else if (TripStateMachine.FINISHED.contains(trip.getStatus()) && "ON_TRIP".equals(vehicle.getStatus())) {
            wanted = "AVAILABLE";
        }
        if (wanted != null && !wanted.equals(vehicle.getStatus())) {
            vehicle.setStatus(wanted);
            vehicleRepository.save(vehicle);
        }
        if (wanted != null) {
            syncAssignmentStatus(vehicle, wanted);
        }
    }

    /** Keeps the active DriverVehicleAssignment's lifecycle status in step with the trip. */
    private void syncAssignmentStatus(Vehicle vehicle, String wantedVehicleStatus) {
        driverVehicleAssignmentRepository.findByVehicleIdAndActiveTrue(vehicle.getId())
                .stream().findFirst().ifPresent(a -> {
                    if ("ON_TRIP".equals(wantedVehicleStatus) && "ASSIGNED".equals(a.getStatus())) {
                        a.setStatus("ON_TRIP");
                        driverVehicleAssignmentRepository.save(a);
                    } else if ("AVAILABLE".equals(wantedVehicleStatus) && "ON_TRIP".equals(a.getStatus())) {
                        a.setStatus("ASSIGNED");
                        driverVehicleAssignmentRepository.save(a);
                    }
                });
    }

    @Transactional
    public GenericDataDTO createTrip(LoggedInUser user, TripDTO tripDTO) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Trip trip = tripMapper.toEntity(tripDTO);

            if (tripDTO.getShiftingId() != null) {
                shiftingRepository.findById(tripDTO.getShiftingId())
                        .ifPresent(trip::setShifting);
            }
            if (tripDTO.getDriverId() != null) {
                driverRepository.findById(tripDTO.getDriverId())
                        .ifPresent(trip::setDriver);
            }
            if (tripDTO.getVehicleId() != null) {
                vehicleRepository.findById(tripDTO.getVehicleId())
                        .ifPresent(trip::setVehicle);
            }

            if (trip.getCompanyId() == null) {
                trip.setCompanyId(effectiveCompanyId(trip) != null ? effectiveCompanyId(trip) : user.getCompanyId());
            } else {
                SecurityUtils.verifyCompanyAccess(trip.getCompanyId());
            }

            if (trip.getStatus() == null) {
                trip.setStatus(TripStatus.CREATED);
            }
            checkAssignment(trip, null);

            trip.setCreatedAt(LocalDateTime.now());
            trip.setUpdatedAt(LocalDateTime.now());
            if (trip.getActive() == null) {
                trip.setActive(true);
            }

            Trip savedTrip = tripRepository.save(trip);
            syncVehicleStatus(savedTrip);
            TripStatusHistory tripStatusHistory = new TripStatusHistory();
            tripStatusHistory.setOldStatus(savedTrip.getStatus().toString());
            tripStatusHistory.setNewStatus(savedTrip.getStatus().toString());
            tripStatusHistory.setTrip(savedTrip);
            tripStatusHistory.setChangedBy(user.getUsername());
            tripStatusHistory.setChangedAt(LocalDateTime.now());
            tripStatusHistoryRepository.save(tripStatusHistory);

            if (savedTrip.getDriver() != null && savedTrip.getVehicle() != null) {
                publishTripAssignedNotification(savedTrip);
            }

            response.setResponseCode(CommonStatusCode.CREATED);
            response.setResponseMessege("Trip created successfully!");
            response.setData(tripMapper.toDto(savedTrip));

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (TripRuleViolation e) {
            response.setResponseCode(CommonStatusCode.FAIL);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error creating trip: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while creating the trip.");
            response.setErrors(new Object[]{e.getMessage()});
        }
        return response;
    }

    public GenericDataDTO getTrip(LoggedInUser user, Long tripId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Optional<Trip> tripOptional = tripRepository.findById(tripId);
            if (tripOptional.isPresent()) {
                SecurityUtils.verifyCompanyAccess(effectiveCompanyId(tripOptional.get()));
                response.setResponseCode(CommonStatusCode.SUCCESS);
                response.setResponseMessege("Trip found successfully!");
                response.setData(tripMapper.toDto(tripOptional.get()));
            } else {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Trip not found with ID: " + tripId);
            }
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error getting trip with ID {}: {}", tripId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while retrieving the trip.");
        }
        return response;
    }

    public GenericDataDTO getAllTrips(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            boolean isSuperAdmin = Objects.equals(user.getStaffId(), 1L);
            List<Trip> trips = isSuperAdmin
                    ? tripRepository.findAll()
                    : tripRepository.findAll().stream()
                        .filter(t -> Objects.equals(effectiveCompanyId(t), user.getCompanyId()))
                        .toList();
            List<TripDTO> tripDTOs = trips.stream()
                    .map(tripMapper::toDto)
                    .toList();
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Trips fetched successfully!");
            response.setData(tripDTOs);
        } catch (Exception e) {
            log.error("Error fetching all trips: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while fetching trips.");
        }
        return response;
    }

    @Transactional
    public GenericDataDTO updateTrip(LoggedInUser user, Long tripId, TripDTO tripDTO) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Optional<Trip> existingTripOptional = tripRepository.findById(tripId);
            if (existingTripOptional.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Trip not found with ID: " + tripId);
                return response;
            }

            Trip existingTrip = existingTripOptional.get();
            SecurityUtils.verifyCompanyAccess(effectiveCompanyId(existingTrip));
            Long oldDriverId = existingTrip.getDriver() != null ? existingTrip.getDriver().getId() : null;
            Long oldVehicleId = existingTrip.getVehicle() != null ? existingTrip.getVehicle().getId() : null;
            TripStatus oldStatus = existingTrip.getStatus();

            if (tripDTO.getTripNumber() != null) {
                existingTrip.setTripNumber(tripDTO.getTripNumber());
            }
            if (tripDTO.getPlannedStartTime() != null) {
                existingTrip.setPlannedStartTime(tripDTO.getPlannedStartTime());
            }
            if (tripDTO.getActualStartTime() != null) {
                existingTrip.setActualStartTime(tripDTO.getActualStartTime());
            }
            if (tripDTO.getActualEndTime() != null) {
                existingTrip.setActualEndTime(tripDTO.getActualEndTime());
            }
            if (tripDTO.getPlannedDistanceKm() != null) {
                existingTrip.setPlannedDistanceKm(tripDTO.getPlannedDistanceKm());
            }
            if (tripDTO.getActualDistanceKm() != null) {
                existingTrip.setActualDistanceKm(tripDTO.getActualDistanceKm());
            }
            if (tripDTO.getStatus() != null && !Objects.equals(oldStatus, tripDTO.getStatus())) {
                List<String> history = tripStatusHistoryRepository.findByTripTripIdOrderByChangedAtDesc(tripId).stream()
                        .map(TripStatusHistory::getNewStatus)
                        .toList();
                String refusal = TripStateMachine.validate(oldStatus, tripDTO.getStatus(), history);
                if (refusal != null) {
                    throw new TripRuleViolation(refusal);
                }
            }
            if (tripDTO.getStatus() != null) {
                existingTrip.setStatus(tripDTO.getStatus());
            }
            if (tripDTO.getRemarks() != null) {
                existingTrip.setRemarks(tripDTO.getRemarks());
            }
            if (tripDTO.getActive() != null) {
                existingTrip.setActive(tripDTO.getActive());
            }
            boolean becameStarted = tripDTO.getStatus() != null && tripDTO.getStatus().equals(TripStatus.STARTED)
                    && !TripStatus.STARTED.equals(oldStatus);
            boolean becameCompleted = tripDTO.getStatus() != null && tripDTO.getStatus().equals(TripStatus.COMPLETED)
                    && !TripStatus.COMPLETED.equals(oldStatus);
            if (becameStarted) {
                existingTrip.setActualStartTime(LocalDateTime.now());
            }
            if (becameCompleted) {
                existingTrip.setActualEndTime(LocalDateTime.now());
            }

            if (tripDTO.getShiftingId() != null) {
                shiftingRepository.findById(tripDTO.getShiftingId())
                        .ifPresent(existingTrip::setShifting);
            }
            if (tripDTO.getDriverId() != null) {
                driverRepository.findById(tripDTO.getDriverId())
                        .ifPresent(existingTrip::setDriver);
            }
            if (tripDTO.getVehicleId() != null) {
                vehicleRepository.findById(tripDTO.getVehicleId())
                        .ifPresent(existingTrip::setVehicle);
            }

            Long changedDriverId = existingTrip.getDriver() != null ? existingTrip.getDriver().getId() : null;
            Long changedVehicleId = existingTrip.getVehicle() != null ? existingTrip.getVehicle().getId() : null;
            boolean crewChanged = !Objects.equals(oldDriverId, changedDriverId) || !Objects.equals(oldVehicleId, changedVehicleId);
            boolean dispatching = existingTrip.getStatus() == TripStatus.STARTED && oldStatus != TripStatus.STARTED;
            if (crewChanged || dispatching) {
                checkAssignment(existingTrip, tripId);
            }

            existingTrip.setUpdatedAt(LocalDateTime.now());

            if (tripDTO.getStatus() != null && !Objects.equals(oldStatus, tripDTO.getStatus())) {
                TripStatusHistory tripStatusHistory = new TripStatusHistory();
                tripStatusHistory.setOldStatus(oldStatus != null ? oldStatus.toString() : null);
                tripStatusHistory.setNewStatus(tripDTO.getStatus().toString());
                tripStatusHistory.setTrip(existingTrip);
                tripStatusHistory.setChangedBy(user.getUsername());
                tripStatusHistory.setChangedAt(LocalDateTime.now());
                tripStatusHistoryRepository.save(tripStatusHistory);
            }

            Trip savedTrip = tripRepository.save(existingTrip);
            syncVehicleStatus(savedTrip);

            Long newDriverId = savedTrip.getDriver() != null ? savedTrip.getDriver().getId() : null;
            Long newVehicleId = savedTrip.getVehicle() != null ? savedTrip.getVehicle().getId() : null;
            boolean becameAssigned = newDriverId != null && newVehicleId != null
                    && (!Objects.equals(oldDriverId, newDriverId) || !Objects.equals(oldVehicleId, newVehicleId));
            if (becameAssigned) {
                publishTripAssignedNotification(savedTrip);
            }
            boolean statusChanged = tripDTO.getStatus() != null && !Objects.equals(oldStatus, tripDTO.getStatus());
            if (statusChanged) {
                NotificationEventType lifecycleEvent = STATUS_LIFECYCLE_EVENTS.get(tripDTO.getStatus());
                if (lifecycleEvent != null) {
                    publishTripLifecycleNotification(savedTrip, lifecycleEvent);
                }
            }

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Trip updated successfully!");
            response.setData(tripMapper.toDto(savedTrip));

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (TripRuleViolation e) {
            response.setResponseCode(CommonStatusCode.FAIL);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error updating trip with ID {}: {}", tripId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while updating the trip.");
            response.setErrors(new Object[]{e.getMessage()});
        }
        return response;
    }

    @Transactional
    public GenericDataDTO deleteTrip(Long tripId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Optional<Trip> tripOptional = tripRepository.findById(tripId);
            if (tripOptional.isPresent()) {
                Trip trip = tripOptional.get();
                SecurityUtils.verifyCompanyAccess(effectiveCompanyId(trip));
                trip.setActive(false);
                trip.setUpdatedAt(LocalDateTime.now());
                tripRepository.save(trip);
                response.setResponseCode(CommonStatusCode.SUCCESS);
                response.setResponseMessege("Trip deleted successfully!");
            } else {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Trip not found with ID: " + tripId);
            }
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error deleting trip with ID {}: {}", tripId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while deleting the trip.");
        }
        return response;
    }
}
