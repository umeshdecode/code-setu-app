package com.cargosetu.customer.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.config.utils.UrlConstants;
import com.cargosetu.customer.dtos.ShiftingDTO;
import com.cargosetu.customer.service.ShiftingService; // Assuming this service exists
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.PermissionConstants; // Assuming this exists for PreAuthorize
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(BaseURL.BASE_URL + UrlConstants.CustomerUrlConstants.SHIFTS)
@Slf4j
public class ShiftingController {

    private final ShiftingService shiftingService;
    private final com.cargosetu.service.OptionListService optionListService;

    public ShiftingController(ShiftingService shiftingService,
                              com.cargosetu.service.OptionListService optionListService) {
        this.shiftingService = shiftingService;
        this.optionListService = optionListService;
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_CREATE)")
    @PostMapping
    public ResponseEntity<?> createShifting(@RequestBody ShiftingDTO shiftingDTO) {
        log.info("API: Create Shifting");
        GenericDataDTO response = new GenericDataDTO();
        try {
            // Assuming ShiftingService has a method to validate and create
            response = shiftingService.createShifting(shiftingDTO);
        } catch (Exception e) {
            log.error("Error creating shifting: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_READ)")
    @GetMapping("/{shiftId}")
    public ResponseEntity<?> getShifting(@PathVariable Long shiftId) {
        log.info("API: Get Shifting with ID: {}", shiftId);
        GenericDataDTO response = new GenericDataDTO();
        try {
            // Assuming ShiftingService has a method to get a shifting by ID
            response = shiftingService.getShifting(shiftId);
        } catch (Exception e) {
            log.error("Error getting shifting with ID {}: {}", shiftId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_UPDATE)")
    @PutMapping("/{shiftId}")
    public ResponseEntity<?> updateShifting(@PathVariable Long shiftId, @RequestBody ShiftingDTO shiftingDTO) {
        log.info("API: Update Shifting with ID: {}", shiftId);
        GenericDataDTO response = new GenericDataDTO();
        try {
            // Ensure the ID from the path is used for the update
            shiftingDTO.setShiftingId(shiftId);
            // Assuming ShiftingService has a method to validate and update
            response = shiftingService.updateShifting(shiftingDTO);
        } catch (Exception e) {
            log.error("Error updating shifting with ID {}: {}", shiftId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_READ)")
    @GetMapping
    public ResponseEntity<?> getAllShiftings(@AuthenticationPrincipal LoggedInUser user, @RequestParam(defaultValue = "0") int pageNumber, @RequestParam(defaultValue = "10") int pageSize) {
        log.info("API: Get All Shiftings - page: {}, size: {}", pageNumber, pageSize);
        GenericDataDTO response = new GenericDataDTO();
        try {
            response = shiftingService.getAllShiftings(user,pageNumber, pageSize);
        } catch (Exception e) {
            log.error("Error fetching all shiftings: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_READ)")
    @GetMapping("/search")
    public ResponseEntity<?> searchShiftings(
            @AuthenticationPrincipal LoggedInUser user,
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "0") int pageNumber,
            @RequestParam(defaultValue = "10") int pageSize) {
        log.info("API: Search Shiftings - query: '{}', page: {}, size: {}", query, pageNumber, pageSize);
        GenericDataDTO response = new GenericDataDTO();
        try {
            response = shiftingService.searchShiftings(user, query, pageNumber, pageSize);
        } catch (Exception e) {
            log.error("Error searching shiftings: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_READ)")
    @GetMapping("/customer/{customerId}")
    public ResponseEntity<?> getShiftingsByCustomer(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") int pageNumber,
            @RequestParam(defaultValue = "5") int pageSize) {
        log.info("API: Get Shiftings for Customer ID: {} - page: {}, size: {}", customerId, pageNumber, pageSize);
        GenericDataDTO response = new GenericDataDTO();
        try {
            response = shiftingService.getShiftingsByCustomerId(customerId, pageNumber, pageSize);
        } catch (Exception e) {
            log.error("Error fetching shiftings for customer {}: {}", customerId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/shifting-types")
    @PreAuthorize(
            "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_VIEW)"
    )
    public ResponseEntity<?> getShiftingTypes() {
        GenericDataDTO response = new GenericDataDTO();
        try {
            response.setResponseCode(CommonStatusCode.SUCCESS);
            // Labels come from option list SHIFTING_TYPE; the full options are at /options/SHIFTING_TYPE.
            response.setData(optionListService.list(com.cargosetu.utils.OptionLists.SHIFTING_TYPE).stream()
                    .map(com.cargosetu.model.OptionItem::getLabel)
                    .toList());
            response.setResponseMessege("Success");
        } catch (Exception e) {
            log.error("Error {} ", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setErrors(new Object[]{e.getMessage()});
            return ResponseEntity.internalServerError().body(response);
        }
        return ResponseEntity.ok(response);
    }
}
