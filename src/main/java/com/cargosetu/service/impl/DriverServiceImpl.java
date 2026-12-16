package com.cargosetu.service.impl;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.DriverDto;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Driver;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.DriverService;
import com.cargosetu.service.PhoneNumberService;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Slf4j
public class DriverServiceImpl implements DriverService {
    @Autowired
    private com.cargosetu.hr.AccessScopeService access;
    @Autowired
    private com.cargosetu.service.DriverProvisioningService provisioning;

    /** Read check: DRIVER_READ within its scope, else (trip / LR users) any driver of the company. */
    private void requireRead(Driver d) {
        if (access.holds("DRIVER_READ")) {
            access.require("DRIVER_READ", d.getStaffId(), d.getCompanyId());
        } else if (!access.me().superAdmin() && !java.util.Objects.equals(d.getCompanyId(), access.me().companyId())) {
            throw new ForbiddenAccessException(com.cargosetu.utils.CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private StaffRepository staffRepository;

    @Autowired
    private PhoneNumberService phoneNumberService;

    /** Normalizes the driver's phone in place; throws when the number/code don't check out. */
    private void normalizePhone(Driver driver) {
        PhoneNumberService.Result phone = phoneNumberService.normalize(driver.getPhoneCountryCode(), driver.getPhoneNumber());
        if (phone.error() != null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, phone.error());
        }
        driver.setPhoneCountryCode(phone.phone() == null ? null : phone.phone().countryCode());
        driver.setPhoneNumber(phone.phone() == null ? null : phone.phone().number());
    }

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
    public Driver createDriver(DriverDto driverdto) {
        try {
            log.info("Creating driver with license: {}", driverdto.getLicenseNumber());

            Long staffId = driverdto.getStaffId() != null
                    ? driverdto.getStaffId()
                    : SecurityUtils.getAuthenticatedUser().getStaffId();
            Staff targetStaff = validateStaffId(staffId);
            access.require("DRIVER_CREATE", staffId, targetStaff.getCompanyId());
            driverdto.setStaffId(staffId);

            Driver driver = new Driver(driverdto);
            driver.setCompanyId(targetStaff.getCompanyId());
            driver.setLicenseNumber(blankToNull(driver.getLicenseNumber()));
            driver.setEmail(blankToNull(driver.getEmail()));
            normalizePhone(driver);
            driver.setCreatedAt(LocalDateTime.now());
            driver.setUpdatedAt(LocalDateTime.now());
            Driver saved = driverRepository.save(driver);
            // Every driver is staff with an app login (mobile OTP). A clash with another
            // company's number leaves the driver without login; the reason is logged.
            if (saved.getPhoneNumber() != null) {
                try {
                    provisioning.provisionLogin(saved.getId());
                    saved = driverRepository.findById(saved.getId()).orElse(saved);
                } catch (Exception e) {
                    log.warn("Driver {} saved without app login: {}", saved.getId(), e.getMessage());
                }
            }
            return saved;

        } catch (CustomValidationException | ForbiddenAccessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error creating driver: {}", e.getMessage(), e);
            throw new RuntimeException("Driver creation failed");
        }
    }

    @Override
    public Driver getDriver(Long id) {
        try {
            log.info("Fetching driver id: {}", id);

            Driver driver = driverRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("Driver not found"));
            requireRead(driver);
            return driver;

        } catch (Exception e) {
            log.error("Error fetching driver {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<Driver> getAllDrivers() {
        try {
            log.info("Fetching all drivers");
            LoggedInUser currentUser = SecurityUtils.getAuthenticatedUser();
            if (currentUser.getStaffId().equals(1L)) {
                return driverRepository.findAll();
            }
            java.util.Set<Long> visible = access.holds("DRIVER_READ") ? access.visibleOwnerIds("DRIVER_READ") : null;
            return driverRepository.findByCompanyIdOrderByIdDesc(currentUser.getCompanyId()).stream()
                    .filter(d -> visible == null || visible.contains(d.getStaffId()))
                    .toList();
        } catch (Exception e) {
            log.error("Error fetching drivers: {}", e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public List<Driver> getDriversByCompany(Integer companyId) {
        log.info("Fetching drivers for company {}", companyId);
        if (companyId == null) return List.of();
        return driverRepository.findByCompanyIdOrderByIdDesc(companyId);
    }

    @Override
    public Driver updateDriver(Long id, DriverDto updated) {
        try {
            log.info("Updating driver id: {}", id);

            Driver driver = getDriver(id);
            access.require("DRIVER_UPDATE", driver.getStaffId(), driver.getCompanyId());

            if (updated.getStaffId() != null && !updated.getStaffId().equals(driver.getStaffId())) {
                Staff targetStaff = validateStaffId(updated.getStaffId());
                access.require("DRIVER_UPDATE", updated.getStaffId(), targetStaff.getCompanyId());
                driver.setStaffId(updated.getStaffId());
            }

            driver.setName(updated.getName());
            driver.setPhoneNumber(updated.getPhoneNumber());
            driver.setPhoneCountryCode(updated.getPhoneCountryCode());
            normalizePhone(driver);
            driver.setEmail(blankToNull(updated.getEmail())); // optional: blank is stored as NULL
            driver.setStatus(updated.getStatus());
            driver.setLicenseExpiryDate(updated.getLicenseExpiryDate());
            driver.setUpdatedAt(LocalDateTime.now());

            return driverRepository.save(driver);

        } catch (Exception e) {
            log.error("Error updating driver {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public void deleteDriver(Long id) {
        try {
            log.info("Deleting driver id: {}", id);

            Driver driver = getDriver(id);
            access.require("DRIVER_DELETE", driver.getStaffId(), driver.getCompanyId());
            driverRepository.delete(driver);

        } catch (Exception e) {
            log.error("Error deleting driver {}: {}", id, e.getMessage(), e);
            throw e;
        }
    }
}
