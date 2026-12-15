package com.cargosetu.lr.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.LrData;
import com.cargosetu.lr.dto.PodData;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/**
 * LRs / consignment notes (Phase D): draft, book, dispatch, deliver with POD, cancel, PDF with
 * the chosen copies.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/lr")
public class LrController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_VIEW)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_CREATE)";
    static final String CANCEL = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_CANCEL)";

    private final LrService service;
    private final TemplateService templateService;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public LrController(LrService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) Long customerId,
                               @RequestParam(required = false) Long shiftingId,
                               @RequestParam(required = false) Long quotationId,
                               @RequestParam(required = false) Boolean forChallan,
                               @RequestParam(required = false) Boolean forInvoice,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("LRs fetched", () -> service.list(user, status, customerId, shiftingId, quotationId, forChallan,
                forInvoice, q, from, to, page, size));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("LR fetched", () -> service.get(user, uuid));
    }

    /** A new, unsaved LR filled from an accepted quotation or a shifting. */
    @PreAuthorize(EDIT)
    @GetMapping("/prefill")
    public GenericDataDTO prefill(@AuthenticationPrincipal LoggedInUser user,
                                  @RequestParam(required = false) String quotationUuid,
                                  @RequestParam(required = false) Long shiftingId) {
        return data("LR ready", () -> service.prefill(user, quotationUuid, shiftingId));
    }

    @PreAuthorize(EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody LrData body) {
        return data("LR saved", () -> service.create(user, body));
    }

    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}")
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody LrData body) {
        return data("LR saved", () -> service.update(user, uuid, body));
    }

    @PreAuthorize(EDIT)
    @DeleteMapping("/{uuid}")
    public GenericDataDTO delete(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return run("Draft deleted", () -> {
            service.delete(user, uuid);
            return ok("Draft deleted");
        });
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/book")
    public GenericDataDTO book(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("LR booked", () -> service.book(user, uuid));
    }

    /** Picks the design of this LR's PDFs. Body {"templateId": 12}; null or no body = company default. */
    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}/template")
    public GenericDataDTO setTemplate(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                      @RequestBody(required = false) Map<String, Long> body) {
        Long templateId = body == null ? null : body.get("templateId");
        return data("Design saved", () -> {
            templateService.requireUsable(templateId, "LR", service.entity(user, uuid).getCompanyId());
            return service.setTemplate(user, uuid, templateId);
        });
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/dispatch")
    public GenericDataDTO dispatch(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("LR dispatched", () -> service.dispatch(user, uuid));
    }

    @PreAuthorize(CANCEL)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        Map<String, String> b = body == null ? Map.of() : body;
        return data("LR cancelled", () -> service.cancel(user, uuid, b.get("reason"), b.get("note")));
    }

    /**
     * Records delivery. Multipart: {@code pod} (JSON of {@link PodData}), optional {@code photo}
     * and {@code signature} images.
     */
    @PreAuthorize(EDIT)
    @PostMapping(value = "/{uuid}/pod", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO pod(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                              @RequestPart("pod") String pod,
                              @RequestPart(value = "photo", required = false) MultipartFile photo,
                              @RequestPart(value = "signature", required = false) MultipartFile signature) {
        return data("Delivery recorded", () -> {
            PodData data;
            try {
                data = mapper.readValue(pod, PodData.class);
            } catch (Exception e) {
                throw new IllegalArgumentException("Delivery details are not readable.");
            }
            return service.recordPod(user, uuid, data, photo, signature);
        });
    }

    /** POD photo or signature image ({@code kind} = photo or signature). */
    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}/pod/{kind}/content")
    public ResponseEntity<?> podImage(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                      @PathVariable String kind) {
        return file("POD image", MediaType.IMAGE_JPEG, null, () -> service.podImage(user, uuid, kind));
    }

    /** The LR as a PDF; {@code copies} is a comma list of LR_COPY codes (default: the list's default copies). */
    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) String copies,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("LR PDF", MediaType.APPLICATION_PDF, null, () -> {
            LorryReceipt lr = service.entity(user, uuid);
            List<String> codes = StringUtils.hasText(copies) ? Arrays.stream(copies.split(",")).map(String::trim).toList() : List.of();
            return templateService.renderDocument(lr.getCompanyId(), "LR", TemplateService.STANDARD_LR_TEMPLATE,
                    templateId != null ? templateId : lr.getTemplateId(), service.templateVariables(lr, codes),
                    com.cargosetu.template.DocumentPrint.of(lang, lr.getStatus(),
                            com.cargosetu.verify.DocumentVerifyService.LR, lr.getUuid()));
        });
    }
}
