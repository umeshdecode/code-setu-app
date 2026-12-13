package com.cargosetu.invoice.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.invoice.dto.PaymentData;
import com.cargosetu.invoice.entity.Payment;
import com.cargosetu.invoice.service.InvoicePaymentService;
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

/** Money receipts (Phase E1): record against invoices or as an advance, bounce, cancel, PDF. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/payment")
public class PaymentController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).PAYMENT_VIEW)";
    static final String RECORD = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).PAYMENT_RECORD)";
    static final String CANCEL = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).PAYMENT_CANCEL)";

    public static final String STANDARD_TEMPLATE = "Modern money receipt";

    private final InvoicePaymentService service;
    private final TemplateService templateService;

    public PaymentController(InvoicePaymentService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) Long customerId,
                               @RequestParam(required = false) String invoiceUuid,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Receipts fetched", () -> service.list(user, customerId, invoiceUuid, status, q, from, to, page, size));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Receipt fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(RECORD)
    @PostMapping
    public GenericDataDTO record(@AuthenticationPrincipal LoggedInUser user, @RequestBody PaymentData body) {
        return data("Payment recorded", () -> service.record(user, body));
    }

    @PreAuthorize(CANCEL)
    @PostMapping("/{uuid}/bounce")
    public GenericDataDTO bounce(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        String note = body == null ? null : body.get("note");
        return data("Cheque marked bounced", () -> service.bounce(user, uuid, note));
    }

    @PreAuthorize(CANCEL)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        String note = body == null ? null : body.get("note");
        return data("Receipt cancelled", () -> service.cancel(user, uuid, note));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Receipt PDF", MediaType.APPLICATION_PDF, null, () -> {
            Payment p = service.entity(user, uuid);
            return templateService.renderDocument(p.getCompanyId(), "RECEIPT", STANDARD_TEMPLATE, templateId,
                    service.templateVariables(p), com.cargosetu.template.DocumentPrint.of(lang, p.getStatus(),
                            com.cargosetu.verify.DocumentVerifyService.RECEIPT, p.getUuid()));
        });
    }
}
