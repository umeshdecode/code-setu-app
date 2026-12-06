package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.DriverSelfProfileDto;
import com.cargosetu.dto.DriverSelfTripDto;
import com.cargosetu.dto.DriverSelfVehicleDto;
import com.cargosetu.dto.TripDTO;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Company;
import com.cargosetu.model.Driver;
import com.cargosetu.model.DriverVehicleAssignment;
import com.cargosetu.model.Trip;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.DriverVehicleAssignmentRepository;
import com.cargosetu.repo.TripRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.TripStateMachine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

/**
 * Self-service surface for a logged-in DRIVER-role account: own profile, assigned vehicle,
 * and current trip(s) — scoped entirely to "whichever Driver row links to my staffId",
 * never a client-supplied driver/trip/vehicle id. Deliberately separate from the general
 * TripController/VehicleController/DriverController, which return every record a company
 * has and must stay unreachable to a DRIVER-role token.
 */
@Service
@Slf4j
public class DriverSelfService {

    private final DriverRepository driverRepository;
    private final DriverVehicleAssignmentRepository assignmentRepository;
    private final TripRepository tripRepository;
    private final CompanyRepository companyRepository;
    private final TripService tripService;
    private final TripDocumentService tripDocumentService;

    public DriverSelfService(DriverRepository driverRepository,
                              DriverVehicleAssignmentRepository assignmentRepository,
                              TripRepository tripRepository,
                              CompanyRepository companyRepository,
                              TripService tripService,
                              TripDocumentService tripDocumentService) {
        this.driverRepository = driverRepository;
        this.assignmentRepository = assignmentRepository;
        this.tripRepository = tripRepository;
        this.companyRepository = companyRepository;
        this.tripService = tripService;
        this.tripDocumentService = tripDocumentService;
    }

    /** Resolves the logged-in account back to its Driver row, or throws if it isn't one. */
    private Driver resolveSelf(LoggedInUser user) {
        return driverRepository.findByLoginStaffId(user.getStaffId())
                .orElseThrow(() -> new ForbiddenAccessException("This account is not a driver login."));
    }

    public GenericDataDTO getProfile(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Driver driver = resolveSelf(user);
            Company company = driver.getCompanyId() != null
                    ? companyRepository.findById(driver.getCompanyId()).orElse(null)
                    : null;

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Profile fetched successfully!");
            response.setData(new DriverSelfProfileDto(
                    driver.getId(), driver.getName(), driver.getPhoneNumber(), driver.getEmail(),
                    driver.getLicenseNumber(), driver.getLicenseExpiryDate(), driver.getAddress(),
                    driver.getStatus(), driver.getCompanyId(), company != null ? company.getCompanyName() : null
            ));
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error fetching driver self profile: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Unable to fetch profile.");
        }
        return response;
    }

    /** Only `address` is driver-editable — phone/license/status stay staff-managed. */
    @Transactional
    public GenericDataDTO updateProfile(LoggedInUser user, String address) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Driver driver = resolveSelf(user);
            driver.setAddress(address);
            driverRepository.save(driver);

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Profile updated successfully!");
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error updating driver self profile: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Unable to update profile.");
        }
        return response;
    }

    public GenericDataDTO getVehicle(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Driver driver = resolveSelf(user);
            Optional<DriverVehicleAssignment> assignment = assignmentRepository
                    .findByDriverIdAndActiveTrue(driver.getId()).stream().findFirst();

            if (assignment.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("No vehicle currently assigned.");
                return response;
            }

            var vehicle = assignment.get().getVehicle();
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Vehicle fetched successfully!");
            response.setData(new DriverSelfVehicleDto(
                    vehicle.getId(), vehicle.getRegistrationNumber(), vehicle.getVehicleType(),
                    vehicle.getModel(), vehicle.getManufacturer(), vehicle.getCapacityKg(),
                    vehicle.getStatus(), vehicle.getTruckType(), vehicle.getBodyType(), vehicle.getCurrentLocation()
            ));
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error fetching driver self vehicle: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Unable to fetch vehicle.");
        }
        return response;
    }

    public GenericDataDTO getCurrentTrips(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Driver driver = resolveSelf(user);
            List<Trip> trips = tripRepository.findLiveTripsForDriver(driver.getId(), TripStateMachine.FINISHED, null);

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Trips fetched successfully!");
            response.setDataList(trips.stream().map(this::toTripDto).toList());
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error fetching driver self trips: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Unable to fetch trips.");
        }
        return response;
    }

    private DriverSelfTripDto toTripDto(Trip trip) {
        var shifting = trip.getShifting();
        var customer = shifting != null ? shifting.getCustomer() : null;
        var vehicle = trip.getVehicle();

        return new DriverSelfTripDto(
                trip.getTripId(), trip.getTripNumber(), trip.getStatus(),
                trip.getPlannedStartTime(), trip.getActualStartTime(), trip.getRemarks(),
                shifting != null ? shifting.getShiftFromCity() : null,
                shifting != null ? shifting.getShiftToCity() : null,
                shifting != null ? shifting.getFromAddress() : null,
                shifting != null ? shifting.getToAddress() : null,
                customer != null ? customer.getDisplayName() : null,
                vehicle != null ? vehicle.getId() : null,
                vehicle != null ? vehicle.getRegistrationNumber() : null
        );
    }

    /** Advances the driver's own trip's status — refuses if the trip isn't actually theirs. */
    @Transactional
    public GenericDataDTO updateTripStatus(LoggedInUser user, Long tripId, TripDTO statusUpdate) {
        Driver driver = resolveSelf(user);
        Trip trip = tripRepository.findById(tripId).orElse(null);
        if (trip == null) {
            GenericDataDTO response = new GenericDataDTO();
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("Trip not found with ID: " + tripId);
            return response;
        }
        if (trip.getDriver() == null || !trip.getDriver().getId().equals(driver.getId())) {
            GenericDataDTO response = new GenericDataDTO();
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege("This trip is not assigned to you.");
            return response;
        }

        TripDTO payload = new TripDTO();
        payload.setStatus(statusUpdate.getStatus());
        payload.setRemarks(statusUpdate.getRemarks());
        return tripService.updateTrip(user, tripId, payload);
    }

    /**
     * Uploads a proof-of-delivery photo for the driver's own trip. A DRIVER-role token never
     * holds TRIP_DOCUMENT_CREATE (that would also open every company trip's documents via
     * TripDocumentController's other endpoints), so this re-does the ownership check here and
     * delegates straight to TripDocumentService's existing upload/storage logic.
     */
    @Transactional
    public GenericDataDTO uploadProofOfDelivery(LoggedInUser user, Long tripId, MultipartFile file) {
        Driver driver = resolveSelf(user);
        Trip trip = tripRepository.findById(tripId).orElse(null);
        if (trip == null) {
            GenericDataDTO response = new GenericDataDTO();
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("Trip not found with ID: " + tripId);
            return response;
        }
        if (trip.getDriver() == null || !trip.getDriver().getId().equals(driver.getId())) {
            GenericDataDTO response = new GenericDataDTO();
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege("This trip is not assigned to you.");
            return response;
        }
        return tripDocumentService.create(file, tripId, "POD");
    }
}
