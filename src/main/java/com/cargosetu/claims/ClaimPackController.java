package com.cargosetu.claims;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static com.cargosetu.lr.controller.LrControllerSupport.data;
import static com.cargosetu.lr.controller.LrControllerSupport.file;

/** Bill-for-claim pack of a move (Phase G6). Needs the packing list and invoice view permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL)
public class ClaimPackController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_READ)"
            + " and hasAuthority(T(com.cargosetu.utils.PermissionConstants).INVOICE_VIEW)";

    private final ClaimPackService service;

    public ClaimPackController(ClaimPackService service) {
        this.service = service;
    }

    /** The papers the pack would hold, with the amounts billed and paid. */
    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/claim-pack")
    public GenericDataDTO contents(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Claim pack", () -> service.contents(user, shiftId));
    }

    /** One PDF: cover page, then each paper. {@code types}: comma list of parts to keep (blank: all). */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/shifting/{shiftId}/claim-pack/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId,
                                 @RequestParam(required = false) String types,
                                 @RequestParam(required = false) String lang) {
        return file("Claim pack PDF", MediaType.APPLICATION_PDF, "bill-for-claim-" + shiftId + ".pdf",
                () -> service.pdf(user, shiftId, types, lang));
    }
}
