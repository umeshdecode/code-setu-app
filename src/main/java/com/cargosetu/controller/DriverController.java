package com.cargosetu.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.DriverDto;
import com.cargosetu.model.Driver;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.service.DriverProvisioningService;
import com.cargosetu.service.DriverService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Objects;

/**
 * Drivers are company-scoped: every call uses the company of the logged-in user, so a company
 * only ever sees, creates, edits or deletes its own drivers.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL+BaseURL.DRIVER)
public class DriverController {

    @Autowired
    private DriverService driverService;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private DriverProvisioningService driverProvisioningService;

    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'CREATE')")
    @PostMapping
    public ResponseEntity<Driver> create(@AuthenticationPrincipal LoggedInUser user, @RequestBody DriverDto driver) {
        if (user == null || user.getCompanyId() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Driver created = driverService.createDriver(driver);
        created.setCompanyId(user.getCompanyId());
        return ResponseEntity.ok(driverRepository.save(created));
    }

    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'READ') or @permissionService.hasAccess('TRIP', 'CREATE') or @permissionService.hasAccess('TRIP', 'UPDATE') or @permissionService.hasAccess('MARKETPLACE_BOOKING', 'ASSIGN') or @permissionService.hasAccess('LR', 'CREATE')")
    @GetMapping("/{id}")
    public ResponseEntity<Driver> get(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long id) {
        Driver driver = driverRepository.findById(id).orElse(null);
        if (!ownedBy(driver, user)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(driver);
    }

    /** Only the caller's company's drivers (was: every driver of every company). */
    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'READ') or @permissionService.hasAccess('TRIP', 'CREATE') or @permissionService.hasAccess('TRIP', 'UPDATE') or @permissionService.hasAccess('MARKETPLACE_BOOKING', 'ASSIGN') or @permissionService.hasAccess('LR', 'CREATE')")
    @GetMapping
    public ResponseEntity<List<Driver>> getAll(@AuthenticationPrincipal LoggedInUser user) {
        if (user == null || user.getCompanyId() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(driverService.getDriversByCompany(user.getCompanyId()));
    }

    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'UPDATE')")
    @PutMapping("/{id}")
    public ResponseEntity<Driver> update(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long id, @RequestBody DriverDto driver) {
        if (!ownedBy(driverRepository.findById(id).orElse(null), user)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(driverService.updateDriver(id, driver));
    }

    /** Staff-triggered action: grants this driver their own minimal app login. */
    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'UPDATE')")
    @PostMapping("/{id}/provision-login")
    public ResponseEntity<GenericDataDTO> provisionLogin(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long id) {
        if (!ownedBy(driverRepository.findById(id).orElse(null), user)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(driverProvisioningService.provisionLogin(id));
    }

    @PreAuthorize("@permissionService.hasAccess('DRIVER', 'DELETE')")
    @DeleteMapping("/{id}")
    public ResponseEntity<String> delete(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long id) {
        if (!ownedBy(driverRepository.findById(id).orElse(null), user)) {
            return ResponseEntity.notFound().build();
        }
        driverService.deleteDriver(id);
        return ResponseEntity.ok("Driver deleted");
    }

    private static boolean ownedBy(Driver driver, LoggedInUser user) {
        return driver != null && user != null && user.getCompanyId() != null
                && Objects.equals(driver.getCompanyId(), user.getCompanyId());
    }
}
