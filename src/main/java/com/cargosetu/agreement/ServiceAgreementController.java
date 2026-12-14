package com.cargosetu.agreement;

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
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Service agreements with e-signature (Phase G6). Uses the customer permissions, like quotations. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/service-agreement")
public class ServiceAgreementController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_VIEW)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_CREATE)";
    static final String STANDARD_TEMPLATE = "Standard service agreement";

    private final ServiceAgreementService service;
    private final TemplateService templates;

    public ServiceAgreementController(ServiceAgreementService service, TemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) String quotationUuid,
                               @RequestParam(required = false) String q,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Agreements fetched", () -> service.list(user, status, shiftingId, quotationUuid, q, page, size));
    }

    /** A new agreement filled from a quotation ({@code quotationUuid}) or a move ({@code shiftingId}), not saved. */
    @PreAuthorize(VIEW)
    @GetMapping("/draft")
    public GenericDataDTO draft(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) String quotationUuid,
                                @RequestParam(required = false) Long shiftingId) {
        return data("Agreement draft", () -> service.draft(user, quotationUuid, shiftingId));
    }

    @PreAuthorize(EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody ServiceAgreementData body) {
        return data("Agreement saved", () -> service.create(user, body));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Agreement fetched", () -> service.get(user, uuid));
    }

    /** A link the customer opens to read and sign; the answer carries {@code signUrl}. */
    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/send-link")
    public GenericDataDTO sendLink(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                   @RequestBody(required = false) ServiceAgreementData.LinkRequest body) {
        return data("Signing link made", () -> service.sendLink(user, uuid, body == null ? null : body.getValidDays()));
    }

    /** Signed in person: multipart {@code signature} image and optional {@code signerName}. */
    @PreAuthorize(EDIT)
    @PostMapping(value = "/{uuid}/sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO sign(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                               @RequestPart(value = "signerName", required = false) String signerName,
                               @RequestPart(value = "signature", required = false) MultipartFile signature) {
        return data("Agreement signed", () -> service.signInPerson(user, uuid, signerName, signature));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Agreement cancelled", () -> service.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}/signature")
    public ResponseEntity<?> signature(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return file("Signature", MediaType.IMAGE_PNG, null, () -> service.signature(user, uuid));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Agreement PDF", MediaType.APPLICATION_PDF, null, () -> {
            ServiceAgreement a = service.entity(user, uuid);
            return templates.renderDocument(a.getCompanyId(), "SERVICE_AGREEMENT", STANDARD_TEMPLATE, templateId, service.templateVariables(a),
                    DocumentPrint.of(lang, a.getStatus(), null, a.getUuid()));
        });
    }
}
