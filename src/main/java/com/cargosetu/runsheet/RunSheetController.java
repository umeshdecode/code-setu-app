package com.cargosetu.runsheet;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.service.TemplateService;
import com.cargosetu.template.DocumentPrint;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Delivery run sheets (Phase G6). Uses the LR permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/run-sheet")
public class RunSheetController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_VIEW)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).LR_UPDATE)";
    static final String STANDARD_TEMPLATE = "Standard delivery run sheet";

    private final RunSheetService service;
    private final TemplateService templates;

    public RunSheetController(RunSheetService service, TemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return page("Run sheets fetched", () -> service.list(user, status, q, from, to, page, size));
    }

    /** LRs that can go on a new run sheet. */
    @PreAuthorize(VIEW)
    @GetMapping("/candidate-lrs")
    public GenericDataDTO candidates(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) String q) {
        return data("LRs fetched", () -> service.candidates(user, q));
    }

    @PreAuthorize(EDIT)
    @PostMapping
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestBody RunSheetData body) {
        return data("Run sheet saved", () -> service.create(user, body));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Run sheet fetched", () -> service.get(user, uuid));
    }

    /** What happened at some stops: [{stopId, result, collected, receivedBy, note}]. */
    @PreAuthorize(EDIT)
    @PutMapping("/{uuid}/stops")
    public GenericDataDTO report(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody List<RunSheetData.StopReport> body) {
        return data("Run sheet updated", () -> service.report(user, uuid, body));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/close")
    public GenericDataDTO close(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                @RequestBody(required = false) RunSheetData.CloseRequest body) {
        return data("Run sheet closed", () -> service.close(user, uuid, body));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/{uuid}/cancel")
    public GenericDataDTO cancel(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestBody(required = false) Map<String, String> body) {
        return data("Run sheet cancelled", () -> service.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Run sheet PDF", MediaType.APPLICATION_PDF, null, () -> {
            RunSheet r = service.entity(user, uuid);
            return templates.renderDocument(r.getCompanyId(), "RUN_SHEET", STANDARD_TEMPLATE, templateId, service.templateVariables(r),
                    DocumentPrint.of(lang, r.getStatus(), null, r.getUuid()));
        });
    }
}
