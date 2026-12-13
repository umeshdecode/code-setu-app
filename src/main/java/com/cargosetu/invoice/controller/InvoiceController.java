package com.cargosetu.invoice.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.invoice.dto.InvoiceData;
import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.service.InvoiceService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/**
 * GST invoices (Phase E1): prefill from a quotation, LRs or a shifting; draft, issue, cancel; PDF
 * with the chosen copies; dashboard summary.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/invoice")
public class InvoiceController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).INVOICE_VIEW)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).INVOICE_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).INVOICE_CREATE)";
    static final String CANCEL = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).INVOICE_CANCEL)";

    /** Built-in template used when no style row is found. */
    public static final String STANDARD_TEMPLATE = "Modern invoice";

    private final InvoiceService service;
    private final TemplateService templateService;

    public InvoiceController(InvoiceService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String paymentStatus,
                               @RequestParam(required = false) Long customerId,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) Long quotationId,
                               @RequestParam(required = false) Long lrId,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size,
                               @RequestParam(defaultValue = "false") boolean proforma) {
        return page("Invoices fetched", () -> service.list(user, status, paymentStatus, customerId, shiftingId,
                quotationId, lrId, q, from, to, page, size, proforma));
    }

    /** Makes a draft tax invoice from an issued proforma invoice. */
    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/convert")
    public GenericDataDTO convert(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Tax invoice created from the proforma", () -> service.convert(user, uuid));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/summary")
    public GenericDataDTO summary(@AuthenticationPrincipal LoggedInUser user) {
        return data("Summary fetched", () -> service.summary(user));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Invoice fetched", () -> service.get(user, uuid));
    }

    /** A new, unsaved invoice from an accepted quotation, LRs (comma list of uuids), a shifting or a customer. */
    @PreAuthorize(EDIT)
    @GetMapping("/prefill")
    public GenericDataDTO prefill(@AuthenticationPrincipal LoggedInUser user,
                                  @RequestParam(required = false) String quotationUuid,
                                  @RequestParam(required = false) String lrUuids,
                                  @RequestParam(required = false) Long shiftingId,
                                  @RequestParam(required = false) Long customerId) {
        List<String> lrs = StringUtils.hasText(lrUuids) ? Arrays.stream(lrUuids.split(",")).map(String::trim).toList() : List.of();
        return data("Invoice ready", () -> service.prefill(user, quotationUuid, lrs, shiftingId, customerId));
    }

    /** Tax and totals for an unsaved invoice. */
    @PreAuthorize(EDIT)
    @PostMapping("/calculate")
    public GenericDataDTO calculate(@AuthenticationPrincipal LoggedInUser user, @RequestBody InvoiceData body) {
        return data("Calculated", () -> service.calculate(user, body));
    }

    @PreAuthorize(EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody InvoiceData body) {
        return data("Invoice saved", () -> service.create(user, body));
    }

    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}")
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody InvoiceData body) {
        return data("Invoice saved", () -> service.update(user, uuid, body));
    }

    @PreAuthorize(EDIT)
    @DeleteMapping("/{uuid}")
    public GenericDataDTO delete(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return run("Draft deleted", () -> {
            service.delete(user, uuid);
            return ok("Draft deleted");
        });
    }

    /**
     * Issues the draft. When the response's {@code warnings} is not empty the invoice is still a
     * draft; call again with {@code confirm=true} to issue anyway.
     */
    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/issue")
    public GenericDataDTO issue(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                @RequestParam(defaultValue = "false") boolean confirm) {
        GenericDataDTO r = data("Invoice issued", () -> service.issue(user, uuid, confirm));
        if (r.getData() instanceof InvoiceData d && d.getWarnings() != null && !d.getWarnings().isEmpty()
                && "DRAFT".equals(d.getStatus())) {
            r.setResponseMessege("Please confirm before issuing");
        }
        return r;
    }

    @PreAuthorize(CANCEL)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        Map<String, String> b = body == null ? Map.of() : body;
        return data("Invoice cancelled", () -> service.cancel(user, uuid, b.get("reason"), b.get("note")));
    }

    /** The invoice as a PDF; {@code copies} is a comma list of INVOICE_COPY codes (default: the list's default copies). */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) String copies,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Invoice PDF", MediaType.APPLICATION_PDF, null, () -> {
            Invoice inv = service.entity(user, uuid);
            List<String> codes = StringUtils.hasText(copies) ? Arrays.stream(copies.split(",")).map(String::trim).toList() : List.of();
            return templateService.renderDocument(inv.getCompanyId(), "INVOICE", STANDARD_TEMPLATE,
                    templateId != null ? templateId : inv.getTemplateId(), service.templateVariables(inv, codes),
                    com.cargosetu.template.DocumentPrint.of(lang, inv.getStatus(),
                            com.cargosetu.verify.DocumentVerifyService.INVOICE, inv.getUuid()));
        });
    }

    /** Freight bill (G4b): the same invoice printed LR by LR, for transporters billing many LRs of one party. */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/freight-bill/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> freightBillPdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                            @RequestParam(required = false) Long templateId,
                                            @RequestParam(required = false) String lang) {
        return file("Freight bill PDF", MediaType.APPLICATION_PDF, null, () -> {
            Invoice inv = service.entity(user, uuid);
            return templateService.renderDocument(inv.getCompanyId(), "FREIGHT_BILL", "Standard freight bill", templateId,
                    service.freightBillVariables(inv), com.cargosetu.template.DocumentPrint.of(lang, inv.getStatus(),
                            com.cargosetu.verify.DocumentVerifyService.INVOICE, inv.getUuid()));
        });
    }
}
