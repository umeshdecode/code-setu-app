package com.cargosetu.marketplace.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.DriverLocationBatchRequest;
import com.cargosetu.marketplace.dto.DriverStepRequest;
import com.cargosetu.marketplace.service.TripTrackingService;
import com.cargosetu.marketplace.util.MarketplaceResponses;
import com.cargosetu.utils.BaseURL;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Marketplace trips for a logged-in DRIVER account. The driver is resolved from the token
 * (driver.login_staff_id), never from the request, and only trips assigned to that driver are reachable.
 */
@RestController
@Slf4j
@RequiredArgsConstructor
@RequestMapping(BaseURL.BASE_URL + BaseURL.DRIVER_ME + "/marketplace-trips")
public class DriverMarketplaceTripController {

    private final TripTrackingService trackingService;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_READ)")
    public ResponseEntity<?> myTrips(@AuthenticationPrincipal LoggedInUser user) {
        try {
            return MarketplaceResponses.of(trackingService.driverTrips(user));
        } catch (Exception e) {
            log.error("Exception in driver myTrips", e);
            return MarketplaceResponses.error();
        }
    }

    @PostMapping("/{tripId}/step")
    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_UPDATE)")
    public ResponseEntity<?> step(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long tripId,
                                  @Valid @RequestBody DriverStepRequest request) {
        try {
            return MarketplaceResponses.of(trackingService.driverStep(user, tripId, request));
        } catch (Exception e) {
            log.error("Exception in driver step", e);
            return MarketplaceResponses.error();
        }
    }

    @PostMapping("/{tripId}/locations")
    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).DRIVER_SELF_UPDATE)")
    public ResponseEntity<?> locations(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long tripId,
                                       @Valid @RequestBody DriverLocationBatchRequest request) {
        try {
            return MarketplaceResponses.of(trackingService.driverLocations(user, tripId, request));
        } catch (Exception e) {
            log.error("Exception in driver locations", e);
            return MarketplaceResponses.error();
        }
    }
}
