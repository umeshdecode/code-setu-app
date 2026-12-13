package com.cargosetu.lr.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.ChallanData;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.service.ChallanService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Truck hire challans (Phase D): LRs loaded on one own or hired vehicle. Uses the LR permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/challan")
public class ChallanController {

    private final ChallanService service;
    private final TemplateService templateService;

    public ChallanController(ChallanService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Challans fetched", () -> service.list(user, status, q, from, to, page, size));
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Challan fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(LrController.EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody ChallanData body) {
        return data("Challan saved", () -> service.create(user, body));
    }

    @PreAuthorize(LrController.EDIT)
    @PutMapping("/{uuid}")
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody ChallanData body) {
        return data("Challan saved", () -> service.update(user, uuid, body));
    }

    @PreAuthorize(LrController.EDIT)
    @DeleteMapping("/{uuid}")
    public GenericDataDTO delete(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return run("Draft deleted", () -> {
            service.delete(user, uuid);
            return ok("Draft deleted");
        });
    }

    @PreAuthorize(LrController.EDIT)
    @PostMapping("/{uuid}/dispatch")
    public GenericDataDTO dispatch(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Challan dispatched", () -> service.dispatch(user, uuid));
    }

    @PreAuthorize(LrController.EDIT)
    @PostMapping("/{uuid}/arrive")
    public GenericDataDTO arrive(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Challan arrived", () -> service.arrive(user, uuid));
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Challan PDF", MediaType.APPLICATION_PDF, null, () -> {
            Challan c = service.entity(user, uuid);
            return templateService.renderDocument(c.getCompanyId(), "CHALLAN", TemplateService.STANDARD_CHALLAN_TEMPLATE,
                    templateId, service.templateVariables(c), com.cargosetu.template.DocumentPrint.of(lang, c.getStatus(),
                            com.cargosetu.verify.DocumentVerifyService.CHALLAN, c.getUuid()));
        });
    }
}
