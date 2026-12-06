package com.cargosetu.service;

import com.cargosetu.model.Driver;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.repo.RolesRepo;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;

/**
 * Grants a Driver their own minimal app login: a Staff row (staffType=DRIVER) linked via
 * Driver.loginStaffId, holding only the DRIVER role's self-service permissions. From then on,
 * the driver logs in through the existing OTP endpoints (/auth/otp/send, /auth/otp/verify) —
 * OtpService.verifyOtpAndLogin() already looks up any Staff row by mobile number with no
 * staffType filtering, so nothing in the auth layer itself needs to change.
 */
@Service
@Slf4j
public class DriverProvisioningService {

    private static final String DRIVER_ROLE_CODE = "DRIVER";

    // Raw Permission.code values — stored WITHOUT the "PERM_" prefix that
    // PermissionConstants.* carries; JwtAuthenticationFilter prepends "PERM_" itself
    // when turning a Role's Permission codes into granted authorities.
    private static final String DRIVER_SELF_READ_CODE = "DRIVER_SELF_READ";
    private static final String DRIVER_SELF_UPDATE_CODE = "DRIVER_SELF_UPDATE";

    private final DriverRepository driverRepository;
    private final StaffRepository staffRepository;
    private final RolesRepo rolesRepo;
    private final PermissionRepo permissionRepo;

    public DriverProvisioningService(DriverRepository driverRepository,
                                      StaffRepository staffRepository,
                                      RolesRepo rolesRepo,
                                      PermissionRepo permissionRepo) {
        this.driverRepository = driverRepository;
        this.staffRepository = staffRepository;
        this.rolesRepo = rolesRepo;
        this.permissionRepo = permissionRepo;
    }

    @Transactional
    public GenericDataDTO provisionLogin(Long driverId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Driver driver = driverRepository.findById(driverId).orElse(null);
            if (driver == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Driver not found with ID: " + driverId);
                return response;
            }

            if (driver.getLoginStaffId() != null) {
                response.setResponseCode(CommonStatusCode.SUCCESS);
                response.setResponseMessege("Driver login was already enabled.");
                response.setData(driver.getLoginStaffId());
                return response;
            }

            if (driver.getPhoneNumber() == null || driver.getPhoneNumber().isBlank()) {
                response.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
                response.setResponseMessege("Driver has no phone number to log in with.");
                return response;
            }

            Role driverRole = getOrCreateDriverRole();

            Staff staff = new Staff();
            staff.setUuid("DRIVER-" + driver.getId());
            staff.setUserName("driver" + driver.getId());
            staff.setFirstName(driver.getName());
            staff.setMobileNumber(driver.getPhoneNumber());
            staff.setMobileCode(driver.getPhoneCountryCode());
            staff.setEmail(driver.getEmail());
            staff.setStaffType("DRIVER");
            staff.setCompanyId(driver.getCompanyId());
            staff.setRoles(new HashSet<>(Set.of(driverRole)));
            Staff savedStaff = staffRepository.save(staff);

            driver.setLoginStaffId(savedStaff.getStaffId());
            driverRepository.save(driver);

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Driver login enabled successfully.");
            response.setData(savedStaff.getStaffId());
        } catch (Exception e) {
            log.error("Error provisioning driver login for driver {}: {}", driverId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
        }
        return response;
    }

    private Role getOrCreateDriverRole() {
        return rolesRepo.findByCode(DRIVER_ROLE_CODE).orElseGet(() -> {
            Role role = new Role(DRIVER_ROLE_CODE, "Driver", "Self-service driver app access", "COMPANY", false);
            Set<Permission> permissions = new HashSet<>();
            permissions.add(getOrCreatePermission(DRIVER_SELF_READ_CODE, "Driver Self Read",
                    "View own profile, assigned vehicle and current trip", "Driver Module"));
            permissions.add(getOrCreatePermission(DRIVER_SELF_UPDATE_CODE, "Driver Self Update",
                    "Update own profile and current trip status", "Driver Module"));
            role.setPermissions(permissions);
            return rolesRepo.save(role);
        });
    }

    private Permission getOrCreatePermission(String code, String name, String description, String module) {
        return permissionRepo.findByCodeAndIsDeletedIsFalse(code).orElseGet(() -> {
            Permission permission = new Permission();
            permission.setCode(code);
            permission.setName(name);
            permission.setDescription(description);
            permission.setModule(module);
            permission.setSuperadminOnly(false);
            permission.setCreatedByName("SYSTEM-DEFAULT");
            return permissionRepo.save(permission);
        });
    }
}
