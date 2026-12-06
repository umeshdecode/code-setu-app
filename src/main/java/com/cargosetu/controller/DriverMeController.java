package com.cargosetu.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.TripDTO;
import com.cargosetu.service.DriverSelfService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * Self-service endpoints for a logged-in DRIVER-role account. Every method resolves "which
 * driver am I" from the JWT principal — never from a client-supplied id — so this surface can
 * never return another driver's data. Gated by DRIVER_SELF_READ/UPDATE only: never TRIP_READ,
 * VEHICLE_READ, etc, which would expose every company record to a driver account.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + BaseURL.DRIVER_ME)
@Slf4j
public class DriverMeController {

    private final DriverSelfService driverSelfService;

    public DriverMeController(DriverSelfService driverSelfService) {
        this.driverSelfService = driverSelfService;
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_READ)")
    @GetMapping("/profile")
    public ResponseEntity<GenericDataDTO> getProfile(@AuthenticationPrincipal LoggedInUser user) {
        return ResponseEntity.ok(driverSelfService.getProfile(user));
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_UPDATE)")
    @PutMapping("/profile")
    public ResponseEntity<GenericDataDTO> updateProfile(@AuthenticationPrincipal LoggedInUser user,
                                                         @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(driverSelfService.updateProfile(user, body.get("address")));
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_READ)")
    @GetMapping("/vehicle")
    public ResponseEntity<GenericDataDTO> getVehicle(@AuthenticationPrincipal LoggedInUser user) {
        return ResponseEntity.ok(driverSelfService.getVehicle(user));
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_READ)")
    @GetMapping("/trip")
    public ResponseEntity<GenericDataDTO> getCurrentTrips(@AuthenticationPrincipal LoggedInUser user) {
        return ResponseEntity.ok(driverSelfService.getCurrentTrips(user));
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_UPDATE)")
    @PutMapping("/trip/{tripId}/status")
    public ResponseEntity<GenericDataDTO> updateTripStatus(@AuthenticationPrincipal LoggedInUser user,
                                                            @PathVariable Long tripId,
                                                            @RequestBody TripDTO statusUpdate) {
        return ResponseEntity.ok(driverSelfService.updateTripStatus(user, tripId, statusUpdate));
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_UPDATE)")
    @PostMapping(value = "/trip/{tripId}/pod", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<GenericDataDTO> uploadProofOfDelivery(@AuthenticationPrincipal LoggedInUser user,
                                                                 @PathVariable Long tripId,
                                                                 @RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(driverSelfService.uploadProofOfDelivery(user, tripId, file));
    }
}
