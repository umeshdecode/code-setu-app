package com.cargosetu.claims;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.service.TemplateService;
import com.cargosetu.template.DocumentPrint;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.data;
import static com.cargosetu.lr.controller.LrControllerSupport.file;

/** Transit insurance certificates of a move (Phase G6). Uses the packing list (SHIFT_INVENTORY) permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL)
public class TransitInsuranceController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_READ)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_CREATE)";
    static final String STANDARD_TEMPLATE = "Standard transit insurance certificate";

    private final TransitInsuranceService service;
    private final TemplateService templates;

    public TransitInsuranceController(TransitInsuranceService service, TemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/transit-insurance")
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Certificates fetched", () -> service.forShifting(user, shiftId));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/transit-insurance/draft")
    public GenericDataDTO draft(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Certificate draft", () -> service.draft(user, shiftId));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/shifting/{shiftId}/transit-insurance")
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId,
                                 @RequestBody TransitInsuranceData body) {
        return data("Certificate saved", () -> service.create(user, shiftId, body));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/transit-insurance/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Certificate fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/transit-insurance/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Certificate cancelled", () -> service.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/transit-insurance/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Certificate PDF", MediaType.APPLICATION_PDF, null, () -> {
            TransitInsurance t = service.entity(user, uuid);
            return templates.renderDocument(t.getCompanyId(), "TRANSIT_INSURANCE", STANDARD_TEMPLATE, templateId, service.templateVariables(t),
                    DocumentPrint.of(lang, t.getStatus(), null, t.getUuid()));
        });
    }
}
