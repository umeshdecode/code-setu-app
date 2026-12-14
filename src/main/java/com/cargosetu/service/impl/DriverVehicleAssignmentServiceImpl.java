package com.cargosetu.service.impl;

import com.cargosetu.dto.AssignedDriverToVehicleDto;
import com.cargosetu.model.Driver;
import com.cargosetu.model.DriverVehicleAssignment;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.DriverVehicleAssignmentRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.DriverVehicleAssignmentService;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Slf4j
public class DriverVehicleAssignmentServiceImpl implements DriverVehicleAssignmentService {


    @Autowired

    private DriverVehicleAssignmentRepository repository;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Override
    public DriverVehicleAssignment assignDriver(Long driverId, Long vehicleId) {
        try {
            log.info("Assigning driver {} to vehicle {}", driverId, vehicleId);

            Driver driver = driverRepository.findById(driverId)
                    .orElseThrow(() -> new RuntimeException("Driver not found"));

            Vehicle vehicle = vehicleRepository.findById(vehicleId)
                    .orElseThrow(() -> new RuntimeException("Vehicle not found"));

            SecurityUtils.verifyStaffAccess(driver.getStaffId(), driver.getCompanyId());
            SecurityUtils.verifyStaffAccess(vehicle.getStaffId(), vehicle.getCompanyId());

            // Driver.status is the employment status (ACTIVE / INACTIVE / SUSPENDED) and
            // Vehicle.status is the fleet status (AVAILABLE / ON_TRIP / MAINTENANCE / OUT_OF_SERVICE).
            // Neither is overwritten here. Assignment lifecycle state lives on
            // DriverVehicleAssignment.status (UNASSIGNED / ASSIGNED / ON_TRIP) instead.
            if ("INACTIVE".equals(driver.getStatus()) || "SUSPENDED".equals(driver.getStatus())) {
                throw new IllegalStateException("Driver is " + driver.getStatus() + " and cannot be assigned");
            }
            if ("MAINTENANCE".equals(vehicle.getStatus()) || "OUT_OF_SERVICE".equals(vehicle.getStatus())) {
                throw new IllegalStateException("Vehicle is " + vehicle.getStatus() + " and cannot be assigned");
            }

            // 🚨 Both sides must be currently unassigned — no silent reassignment.
            List<DriverVehicleAssignment> driverExisting =
                    repository.findByDriverIdAndActiveTrue(driverId);
            if (!driverExisting.isEmpty()) {
                throw new IllegalStateException("Driver is already assigned to vehicle "
                        + driverExisting.get(0).getVehicle().getRegistrationNumber() + ". Unassign first.");
            }

            List<DriverVehicleAssignment> vehicleExisting =
                    repository.findByVehicleIdAndActiveTrue(vehicleId);
            if (!vehicleExisting.isEmpty()) {
                throw new IllegalStateException("Vehicle is already assigned to driver "
                        + vehicleExisting.get(0).getDriver().getName() + ". Unassign first.");
            }

            DriverVehicleAssignment assignment = new DriverVehicleAssignment();
            assignment.setDriver(driver);
            assignment.setVehicle(vehicle);
            assignment.setStaffId(driver.getStaffId());
            assignment.setAssignedAt(LocalDateTime.now());
            assignment.setActive(true);
            assignment.setStatus("ASSIGNED");
            return repository.save(assignment);

        } catch (Exception e) {
            log.error("Error assigning driver {} to vehicle {}: {}", driverId, vehicleId, e.getMessage(), e);
            throw e;
        }
    }
@Override
    public List<AssignedDriverToVehicleDto> getAllAssignments() {
        try {
            log.info("Fetching all assignments");
            var currentUser = SecurityUtils.getAuthenticatedUser();
            boolean isAdmin = currentUser.getRoles() != null
                    && currentUser.getRoles().contains(CommonConstants.RolesConstants.COMPANY_ADMIN);

            List<DriverVehicleAssignment> assignmentList =  repository.findAllByOrderByIdDesc();
            if (!currentUser.getStaffId().equals(1L)) {
                if (isAdmin) {
                    assignmentList = assignmentList.stream()
                            .filter(a -> Objects.equals(a.getDriver().getCompanyId(), currentUser.getCompanyId())
                                    || Objects.equals(a.getVehicle().getCompanyId(), currentUser.getCompanyId()))
                            .collect(Collectors.toList());
                } else {
                    assignmentList = assignmentList.stream()
                            .filter(a -> Objects.equals(a.getDriver().getStaffId(), currentUser.getStaffId())
                                    || Objects.equals(a.getVehicle().getStaffId(), currentUser.getStaffId()))
                            .collect(Collectors.toList());
                }
            }
            List<AssignedDriverToVehicleDto> driverToVehicleDtos = new ArrayList<>();
            for (DriverVehicleAssignment assignment : assignmentList){
                AssignedDriverToVehicleDto assignedDriverToVehicleDto = new AssignedDriverToVehicleDto();
                assignedDriverToVehicleDto.setDriverName(assignment.getDriver().getName());
                assignedDriverToVehicleDto.setDriverId(assignment.getDriver().getId());
                assignedDriverToVehicleDto.setVehicleId(assignment.getVehicle().getId());
                assignedDriverToVehicleDto.setRegistrationNumber(assignment.getVehicle().getRegistrationNumber());
                assignedDriverToVehicleDto.setActive(assignment.getActive());
                assignedDriverToVehicleDto.setStatus(assignment.getStatus());
                assignedDriverToVehicleDto.setAssignedAt(assignment.getAssignedAt());
                assignedDriverToVehicleDto.setRemarks(assignment.getRemarks());
                assignedDriverToVehicleDto.setId(assignment.getId());
                driverToVehicleDtos.add(assignedDriverToVehicleDto);
            }
            return driverToVehicleDtos;
        } catch (Exception e) {
            log.error("Error fetching assignments: {}", e.getMessage(), e);
            throw e;
        }
    }
    @Override
    public void unassign(Long assignmentId, String discreption) {
        try {
            log.info("Unassigning assignment id {}", assignmentId);

            DriverVehicleAssignment assignment = repository.findById(assignmentId)
                    .orElseThrow(() -> new RuntimeException("Assignment not found"));

            if (assignment !=null) {
                Driver driver = driverRepository.findById(assignment.getDriver().getId())
                        .orElseThrow(() -> new RuntimeException("Driver not found"));

                Vehicle vehicle = vehicleRepository.findById(assignment.getVehicle().getId())
                        .orElseThrow(() -> new RuntimeException("Vehicle not found"));

                SecurityUtils.verifyStaffAccess(driver.getStaffId(), driver.getCompanyId());
                SecurityUtils.verifyStaffAccess(vehicle.getStaffId(), vehicle.getCompanyId());

                assignment.setActive(false);
                assignment.setStatus("UNASSIGNED");
                assignment.setUnassignedAt(LocalDateTime.now());

                repository.save(assignment);
                // Driver.status/Vehicle.status are left untouched: only the assignment's
                // own lifecycle status (and active flag) changes here.

            }


        } catch (Exception e) {
            log.error("Error unassigning {}", assignmentId, e.getMessage(), e);
            throw e;
        }
    }
}
