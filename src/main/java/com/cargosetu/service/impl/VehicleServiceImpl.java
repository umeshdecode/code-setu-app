package com.cargosetu.service.impl;

import com.cargosetu.dto.TruckOptionsDto;
import com.cargosetu.dto.VehicleDto;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.TruckOptionService;
import com.cargosetu.service.VehicleService;
import com.cargosetu.utils.CommonStatusCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class VehicleServiceImpl implements VehicleService {

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private TruckOptionService truckOptionService;

    @Autowired
    private StaffRepository staffRepository;

    private void validateStaffId(Long staffId) {
        if (staffId == null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Staff ID is mandatory");
        }
        staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND,
                        "No active staff found with staff ID: " + staffId));
    }

    @Override
    public Vehicle createVehicle(VehicleDto vehicleDto) {
        try {
            log.info("Creating vehicle with registration: {}", vehicleDto.getRegistrationNumber());
            validateStaffId(vehicleDto.getStaffId());
            Vehicle vehicle = new Vehicle(vehicleDto);
            vehicle.setVehicleNo(vehicleDto.getRegistrationNumber());
            vehicle.setCreatedAt(LocalDateTime.now());
            vehicle.setUpdatedAt(LocalDateTime.now());

            return vehicleRepository.save(vehicle);

        } catch (CustomValidationException e) {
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

            return vehicleRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("Vehicle not found"));

        } catch (Exception e) {
            log.error("Error fetching vehicle id {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<Vehicle> getAllVehicles() {
        try {
            log.info("Fetching all vehicles");
            return vehicleRepository.findAll();
        } catch (Exception e) {
            log.error("Error fetching vehicles: {}", e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public Vehicle updateVehicle(Long id, VehicleDto updatedVehicle) {
        try {
            log.info("Updating vehicle id: {}", id);

            Vehicle vehicle = getVehicle(id);

            if (updatedVehicle.getStaffId() != null) {
                validateStaffId(updatedVehicle.getStaffId());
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
