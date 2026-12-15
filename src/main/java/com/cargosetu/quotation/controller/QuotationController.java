package com.cargosetu.quotation.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.quotation.dto.QuotationData;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.service.ChargeHeadService;
import com.cargosetu.quotation.service.QuotationService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/**
 * Saved quotations (Phase C). Only drafts change; send, revise, accept and reject move the
 * status. Amounts and GST are always worked out by the server.
 */
@Slf4j
@RestController
@RequestMapping(BaseURL.BASE_URL + "/quotation")
public class QuotationController {

    private static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_VIEW)";
    private static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).CUSTOMER_CREATE)";

    private final QuotationService service;
    private final TemplateService templateService;

    public QuotationController(QuotationService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String type,
                               @RequestParam(required = false) Long customerId,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return run("Quotations fetched", () -> {
            var result = service.list(user, status, type, customerId, shiftingId, q, from, to, page, size);
            GenericDataDTO r = ok("Quotations fetched");
            r.setDataList(result.getContent());
            r.setTotalRecords(result.getTotalElements());
            r.setPageRecords(result.getNumberOfElements());
            r.setCurrentPageNumber(result.getNumber());
            r.setTotalPages(result.getTotalPages());
            return r;
        });
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Quotation fetched", () -> service.get(user, uuid));
    }

    /** A new, unsaved quotation filled from the shifting or customer. */
    @PreAuthorize(EDIT)
    @GetMapping("/prefill")
    public GenericDataDTO prefill(@AuthenticationPrincipal LoggedInUser user,
                                  @RequestParam(required = false) Long shiftingId,
                                  @RequestParam(required = false) Long customerId,
                                  @RequestParam(required = false) String type) {
        return data("Quotation ready", () -> service.prefill(user, shiftingId, customerId, type));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/survey")
    public GenericDataDTO survey(@AuthenticationPrincipal LoggedInUser user, @RequestParam Long shiftingId) {
        return data("Survey fetched", () -> service.survey(user, shiftingId));
    }

    /** Totals and GST for what is on screen, without saving. */
    @PreAuthorize(EDIT)
    @PostMapping("/calculate")
    public GenericDataDTO calculate(@AuthenticationPrincipal LoggedInUser user, @RequestBody QuotationData body) {
        return data("Calculated", () -> service.calculate(user, body));
    }

    @PreAuthorize(EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody QuotationData body) {
        return data("Quotation saved", () -> service.create(user, body));
    }

    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}")
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody QuotationData body) {
        return data("Quotation saved", () -> service.update(user, uuid, body));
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
     * Marks the quotation as sent (allocating its number). With channel=EMAIL the PDF is
     * also emailed to the customer; WhatsApp sharing happens on the phone.
     */
    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/send")
    public GenericDataDTO send(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                               @RequestParam(required = false) String channel) {
        return data("Quotation sent", () -> {
            QuotationData d = service.send(user, uuid);
            if ("EMAIL".equalsIgnoreCase(channel)) {
                String email = service.customerEmail(user, uuid);
                if (!StringUtils.hasText(email)) throw new IllegalArgumentException("The customer has no email address.");
                try {
                    Quotation q = service.entity(user, uuid);
                    byte[] pdf = templateService.renderQuotationRecord(q.getCompanyId(), q.getTemplateId(),
                            service.templateVariables(q), print(q, null));
                    templateService.emailQuotationPdf(email, companyName(q), d.getQuotationNo(), pdf,
                            service.customerLanguage(user, uuid));
                } catch (IllegalArgumentException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException("Quotation marked as sent, but the email failed: " + e.getMessage(), e);
                }
            }
            return d;
        });
    }

    /** Picks the design of this quotation's PDFs. Body {"templateId": 12}; null or no body = company default. */
    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}/template")
    public GenericDataDTO setTemplate(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                      @RequestBody(required = false) Map<String, Long> body) {
        Long templateId = body == null ? null : body.get("templateId");
        return data("Design saved", () -> {
            templateService.requireUsable(templateId, "QUOTATION", service.entity(user, uuid).getCompanyId());
            return service.setTemplate(user, uuid, templateId);
        });
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/revise")
    public GenericDataDTO revise(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Revision created", () -> service.revise(user, uuid));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/accept")
    public GenericDataDTO accept(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Quotation accepted", () -> service.accept(user, uuid));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/reject")
    public GenericDataDTO reject(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        Map<String, String> b = body == null ? Map.of() : body;
        return data("Quotation rejected", () -> service.reject(user, uuid, b.get("reason"), b.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        try {
            Quotation q = service.entity(user, uuid);
            byte[] pdf = templateService.renderQuotationRecord(q.getCompanyId(),
                    templateId != null ? templateId : q.getTemplateId(), service.templateVariables(q), print(q, lang));
            String name = (StringUtils.hasText(q.getQuotationNo()) ? q.getQuotationNo() : "draft").replace('/', '-');
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"quotation-" + name + ".pdf\"")
                    .contentType(MediaType.APPLICATION_PDF)
                    .body(pdf);
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                    .body(fail(CommonStatusCode.NOT_FOUND, e.getMessage()));
        } catch (Exception e) {
            log.error("Quotation PDF failed for {}: {}", uuid, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                    .body(fail(CommonStatusCode.INTERNAL_SERVER_ERROR, "We couldn't create the PDF right now. Please try again in a minute."));
        }
    }

    @PreAuthorize(VIEW)
    @GetMapping("/charge-heads")
    public GenericDataDTO chargeHeads(@AuthenticationPrincipal LoggedInUser user) {
        return run("Charge heads fetched", () -> {
            GenericDataDTO r = ok("Charge heads fetched");
            r.setDataList(service.chargeHeads(user));
            return r;
        });
    }

    @PreAuthorize(EDIT)
    @PutMapping("/charge-heads")
    public GenericDataDTO updateChargeHeads(@AuthenticationPrincipal LoggedInUser user,
                                            @RequestBody List<ChargeHeadService.ChargeHeadUpdate> body) {
        return run("Charge heads saved", () -> {
            GenericDataDTO r = ok("Charge heads saved");
            r.setDataList(service.updateChargeHeads(user, body));
            return r;
        });
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private String companyName(Quotation q) {
        try {
            Object snap = q.getCompanySnapshot();
            if (snap != null) {
                var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(snap.toString());
                String trade = node.path("tradeName").asText("");
                return trade.isBlank() ? node.path("companyName").asText("") : trade;
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "";
    }

    private GenericDataDTO data(String message, Supplier<Object> body) {
        return run(message, () -> {
            GenericDataDTO r = ok(message);
            r.setData(body.get());
            return r;
        });
    }

    private GenericDataDTO run(String what, Supplier<GenericDataDTO> body) {
        try {
            return body.get();
        } catch (NoSuchElementException e) {
            return fail(CommonStatusCode.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            return fail(CommonStatusCode.VALIDATION_ERROR, e.getMessage());
        } catch (IllegalStateException e) {
            log.warn("{}: {}", what, e.getMessage());
            return fail(CommonStatusCode.FAIL, e.getMessage());
        } catch (Exception e) {
            log.error("{} failed: {}", what, e.getMessage(), e);
            return fail(CommonStatusCode.INTERNAL_SERVER_ERROR, CommonStatusCode.MSG_INTERNAL_SERVER_ERROR);
        }
    }

    private static GenericDataDTO ok(String message) {
        GenericDataDTO r = new GenericDataDTO();
        r.setResponseCode(CommonStatusCode.SUCCESS);
        r.setResponseMessege(message);
        return r;
    }

    private static GenericDataDTO fail(Integer code, String message) {
        GenericDataDTO r = new GenericDataDTO();
        r.setResponseCode(code);
        r.setResponseMessege(message);
        return r;
    }

    /** Language (null = company default), status stamp and verify QR of a quotation PDF. */
    private static com.cargosetu.template.DocumentPrint print(Quotation q, String lang) {
        return com.cargosetu.template.DocumentPrint.of(lang, q.getStatus(),
                com.cargosetu.verify.DocumentVerifyService.QUOTATION, q.getUuid());
    }
}
