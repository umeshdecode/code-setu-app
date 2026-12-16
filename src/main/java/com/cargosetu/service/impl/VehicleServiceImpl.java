package com.cargosetu.service.impl;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.TruckOptionsDto;
import com.cargosetu.dto.VehicleDto;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Staff;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.TruckOptionService;
import com.cargosetu.service.VehicleService;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class VehicleServiceImpl implements VehicleService {

    @Autowired
    private com.cargosetu.hr.AccessScopeService access;

    /** Read check: VEHICLE_READ within its scope, else (trip / LR / truck post users) any vehicle of the company. */
    private void requireRead(Vehicle v) {
        if (access.holds("VEHICLE_READ")) {
            access.require("VEHICLE_READ", v.getStaffId(), v.getCompanyId());
        } else if (!access.me().superAdmin() && !java.util.Objects.equals(v.getCompanyId(), access.me().companyId())) {
            throw new ForbiddenAccessException(com.cargosetu.utils.CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private TruckOptionService truckOptionService;

    @Autowired
    private StaffRepository staffRepository;

    private Staff validateStaffId(Long staffId) {
        if (staffId == null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Staff ID is mandatory");
        }
        return staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND,
                        "No active staff found with staff ID: " + staffId));
    }

    private boolean isCompanyAdmin(LoggedInUser user) {
        return user.getRoles() != null && user.getRoles().contains(CommonConstants.RolesConstants.COMPANY_ADMIN);
    }

    private static String blankToNull(String v) {
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    @Override
    public Vehicle createVehicle(VehicleDto vehicleDto) {
        try {
            log.info("Creating vehicle with registration: {}", vehicleDto.getRegistrationNumber());

            Long staffId = vehicleDto.getStaffId() != null
                    ? vehicleDto.getStaffId()
                    : SecurityUtils.getAuthenticatedUser().getStaffId();
            Staff targetStaff = validateStaffId(staffId);
            access.require("VEHICLE_CREATE", staffId, targetStaff.getCompanyId());
            vehicleDto.setStaffId(staffId);

            Vehicle vehicle = new Vehicle(vehicleDto);
            vehicle.setCompanyId(targetStaff.getCompanyId());
            vehicle.setChassisNumber(blankToNull(vehicle.getChassisNumber()));
            vehicle.setEngineNumber(blankToNull(vehicle.getEngineNumber()));
            vehicle.setVehicleNo(vehicleDto.getRegistrationNumber());
            vehicle.setCreatedAt(LocalDateTime.now());
            vehicle.setUpdatedAt(LocalDateTime.now());

            return vehicleRepository.save(vehicle);

        } catch (CustomValidationException | ForbiddenAccessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error while creating vehicle: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to create vehicle");
        }
    }

    @Override
    public Vehicle getVehicle(Long id) {
        try {
            log.info("Fetching vehicle with id: {}", id);

            Vehicle vehicle = vehicleRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("Vehicle not found"));
            requireRead(vehicle);
            return vehicle;

        } catch (Exception e) {
            log.error("Error fetching vehicle id {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<Vehicle> getAllVehicles() {
        try {
            log.info("Fetching all vehicles");
            LoggedInUser currentUser = SecurityUtils.getAuthenticatedUser();
            if (currentUser.getStaffId().equals(1L)) {
                return vehicleRepository.findAll();
            }
            java.util.Set<Long> visible = access.holds("VEHICLE_READ") ? access.visibleOwnerIds("VEHICLE_READ") : null;
            return vehicleRepository.findByCompanyIdOrderByIdDesc(currentUser.getCompanyId()).stream()
                    .filter(v -> visible == null || visible.contains(v.getStaffId()))
                    .toList();
        } catch (Exception e) {
            log.error("Error fetching vehicles: {}", e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<Vehicle> getVehiclesByCompany(Integer companyId) {
        log.info("Fetching vehicles for company {}", companyId);
        if (companyId == null) return List.of();
        return vehicleRepository.findByCompanyIdOrderByIdDesc(companyId);
    }

    @Override
    public Vehicle updateVehicle(Long id, VehicleDto updatedVehicle) {
        try {
            log.info("Updating vehicle id: {}", id);

            Vehicle vehicle = getVehicle(id);
            access.require("VEHICLE_UPDATE", vehicle.getStaffId(), vehicle.getCompanyId());

            if (updatedVehicle.getStaffId() != null && !updatedVehicle.getStaffId().equals(vehicle.getStaffId())) {
                Staff targetStaff = validateStaffId(updatedVehicle.getStaffId());
                access.require("VEHICLE_UPDATE", updatedVehicle.getStaffId(), targetStaff.getCompanyId());
                vehicle.setStaffId(updatedVehicle.getStaffId());
            }

            vehicle.setVehicleType(updatedVehicle.getVehicleType());
            vehicle.setModel(updatedVehicle.getModel());
            vehicle.setManufacturer(updatedVehicle.getManufacturer());
            vehicle.setCapacityKg(updatedVehicle.getCapacityKg());
            vehicle.setStatus(updatedVehicle.getStatus());
            vehicle.setFuelType(updatedVehicle.getFuelType());
            vehicle.setCurrentLocation(updatedVehicle.getCurrentLocation());

            // Load posting & truck classification options
            vehicle.setTruckType(updatedVehicle.getTruckType());
            vehicle.setBodyType(updatedVehicle.getBodyType());
            vehicle.setTruckLengthFeet(updatedVehicle.getTruckLengthFeet());
            vehicle.setLengthOption(updatedVehicle.getLengthOption());
            vehicle.setWheelerCount(updatedVehicle.getWheelerCount());
            vehicle.setWheelerOption(updatedVehicle.getWheelerOption());
            vehicle.setPassingCapacityTons(updatedVehicle.getPassingCapacityTons());
            vehicle.setPassingCapacityOption(updatedVehicle.getPassingCapacityOption());

            vehicle.setUpdatedAt(LocalDateTime.now());

            return vehicleRepository.save(vehicle);

        } catch (Exception e) {
            log.error("Error updating vehicle id {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public void deleteVehicle(Long id) {
        try {
            log.info("Deleting vehicle id: {}", id);

            Vehicle vehicle = getVehicle(id);
            access.require("VEHICLE_DELETE", vehicle.getStaffId(), vehicle.getCompanyId());
            vehicleRepository.delete(vehicle);

        } catch (Exception e) {
            log.error("Error deleting vehicle id {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<TruckOptionsDto> getTruckOptions(String truckType) {
        return truckOptionService.getPublicTruckOptions(truckType);
    }
}
