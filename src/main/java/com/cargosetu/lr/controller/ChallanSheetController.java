package com.cargosetu.lr.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.HireSlipData;
import com.cargosetu.lr.dto.TripSheetData;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.service.ChallanService;
import com.cargosetu.lr.service.ChallanSheetService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.template.DocumentPrint;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** G4b: broker hire slip with deductions and settlement, and the trip sheet of a challan. LR permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/challan/{uuid}")
public class ChallanSheetController {

    static final String HIRE_SLIP_TEMPLATE = "Standard hire slip";
    static final String TRIP_SHEET_TEMPLATE = "Standard trip sheet";

    private final ChallanSheetService service;
    private final ChallanService challans;
    private final TemplateService templateService;

    public ChallanSheetController(ChallanSheetService service, ChallanService challans, TemplateService templateService) {
        this.service = service;
        this.challans = challans;
        this.templateService = templateService;
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping("/hire-slip")
    public GenericDataDTO hireSlip(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Hire slip fetched", () -> service.hireSlip(user, uuid));
    }

    @PreAuthorize(LrController.EDIT)
    @PutMapping("/hire-slip/deductions")
    public GenericDataDTO deductions(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                     @RequestBody(required = false) List<HireSlipData.Deduction> body) {
        return data("Deductions saved", () -> service.saveDeductions(user, uuid, body));
    }

    @PreAuthorize(LrController.EDIT)
    @PostMapping("/hire-slip/settle")
    public GenericDataDTO settle(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) HireSlipData.SettleRequest body) {
        return data("Payment recorded", () -> service.settle(user, uuid, body));
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping(value = "/hire-slip/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> hireSlipPdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                         @RequestParam(required = false) Long templateId,
                                         @RequestParam(required = false) String lang) {
        return file("Hire slip PDF", MediaType.APPLICATION_PDF, null, () -> {
            Challan c = challans.entity(user, uuid);
            return templateService.renderDocument(c.getCompanyId(), "HIRE_SLIP", HIRE_SLIP_TEMPLATE, templateId,
                    service.hireSlipVariables(user, uuid), DocumentPrint.of(lang, c.getSettledAt() != null ? "PAID" : null, null, c.getUuid()));
        });
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping("/trip-sheet")
    public GenericDataDTO tripSheet(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Trip sheet fetched", () -> service.tripSheet(user, uuid));
    }

    @PreAuthorize(LrController.EDIT)
    @PutMapping("/trip-sheet")
    public GenericDataDTO readings(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                   @RequestBody(required = false) TripSheetData.Readings body) {
        return data("Trip sheet saved", () -> service.saveReadings(user, uuid, body));
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping(value = "/trip-sheet/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> tripSheetPdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                          @RequestParam(required = false) Long templateId,
                                          @RequestParam(required = false) String lang) {
        return file("Trip sheet PDF", MediaType.APPLICATION_PDF, null, () -> {
            Challan c = challans.entity(user, uuid);
            return templateService.renderDocument(c.getCompanyId(), "TRIP_SHEET", TRIP_SHEET_TEMPLATE, templateId,
                    service.tripSheetVariables(user, uuid), DocumentPrint.of(lang, null, null, c.getUuid()));
        });
    }
}
