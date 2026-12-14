package com.cargosetu.voucher;

import com.cargosetu.config.dto.LoggedInUser;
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
import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Payment vouchers (Phase G4). */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/voucher")
public class VoucherController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).VOUCHER_VIEW)";
    static final String CREATE = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).VOUCHER_CREATE)";
    static final String CANCEL = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).VOUCHER_CANCEL)";
    static final String STANDARD_TEMPLATE = "Standard payment voucher";

    private final VoucherService service;
    private final TemplateService templateService;

    public VoucherController(VoucherService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String type,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String lrUuid,
                               @RequestParam(required = false) String challanUuid,
                               @RequestParam(required = false) Long tripId,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Vouchers fetched", () -> service.list(user, type, status, lrUuid, challanUuid, tripId, shiftingId, q,
                from, to, page, size));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Voucher fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(CREATE)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody VoucherData body) {
        return data("Voucher saved", () -> service.create(user, body));
    }

    /** Body {@code {note}} (required). */
    @PreAuthorize(CANCEL)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Voucher cancelled", () -> service.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Voucher PDF", MediaType.APPLICATION_PDF, null, () -> {
            Voucher v = service.entity(user, uuid);
            return templateService.renderDocument(v.getCompanyId(), "VOUCHER", STANDARD_TEMPLATE, templateId,
                    service.templateVariables(v), com.cargosetu.template.DocumentPrint.of(lang, v.getStatus(), null, v.getUuid()));
        });
    }
}
