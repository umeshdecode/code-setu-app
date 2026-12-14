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

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Damage claims and settlement letters (Phase G6). Permissions CLAIM_VIEW / CLAIM_CREATE / CLAIM_SETTLE. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/damage-claim")
public class DamageClaimController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CLAIM_VIEW)";
    static final String CREATE = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CLAIM_CREATE)";
    static final String SETTLE = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CLAIM_SETTLE)";
    static final String CLAIM_TEMPLATE = "Standard damage claim";
    static final String LETTER_TEMPLATE = "Standard claim settlement letter";

    private final DamageClaimService service;
    private final TemplateService templates;

    public DamageClaimController(DamageClaimService service, TemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String lrUuid,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) String q,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Claims fetched", () -> service.list(user, status, lrUuid, shiftingId, q, page, size));
    }

    /** A new claim filled from an LR ({@code lrUuid}) or a move ({@code shiftingId}), not saved. */
    @PreAuthorize(VIEW)
    @GetMapping("/draft")
    public GenericDataDTO draft(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) String lrUuid,
                                @RequestParam(required = false) Long shiftingId) {
        return data("Claim draft", () -> service.draft(user, lrUuid, shiftingId));
    }

    @PreAuthorize(CREATE)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody DamageClaimData body) {
        return data("Claim saved", () -> service.create(user, body));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Claim fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(CREATE)
    @PutMapping("/{uuid}")
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid, @RequestBody DamageClaimData body) {
        return data("Claim saved", () -> service.update(user, uuid, body));
    }

    @PreAuthorize(SETTLE)
    @PostMapping("/{uuid}/settle")
    public GenericDataDTO settle(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) DamageClaimData.Settlement body) {
        return data("Claim settled", () -> service.settle(user, uuid, body));
    }

    @PreAuthorize(SETTLE)
    @PostMapping("/{uuid}/reject")
    public GenericDataDTO reject(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Claim rejected", () -> service.reject(user, uuid, body == null ? null : body.get("reason")));
    }

    @PreAuthorize(CREATE)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Claim cancelled", () -> service.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    /** The claim form. */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Claim PDF", MediaType.APPLICATION_PDF, null, () -> {
            DamageClaim c = service.entity(user, uuid);
            return templates.renderDocument(c.getCompanyId(), "DAMAGE_CLAIM", CLAIM_TEMPLATE, templateId, service.templateVariables(c),
                    DocumentPrint.of(lang, c.getStatus(), null, c.getUuid()));
        });
    }

    /** The settlement (or rejection) letter, once the claim is decided. */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/settlement-letter/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> letter(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                    @RequestParam(required = false) Long templateId,
                                    @RequestParam(required = false) String lang) {
        return file("Settlement letter PDF", MediaType.APPLICATION_PDF, null, () -> {
            DamageClaim c = service.entity(user, uuid);
            if (!DamageClaim.SETTLED.equals(c.getStatus()) && !DamageClaim.REJECTED.equals(c.getStatus())) {
                throw new IllegalArgumentException("Settle or reject the claim first.");
            }
            return templates.renderDocument(c.getCompanyId(), "CLAIM_SETTLEMENT", LETTER_TEMPLATE, templateId, service.templateVariables(c),
                    DocumentPrint.of(lang, null, null, c.getUuid()));
        });
    }
}
