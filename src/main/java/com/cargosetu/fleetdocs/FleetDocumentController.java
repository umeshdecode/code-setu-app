package com.cargosetu.fleetdocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.service.TemplateService;
import com.cargosetu.template.DocumentPrint;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import static com.cargosetu.lr.controller.LrControllerSupport.*;

/** Fleet documents and the expiry sheet (Phase G6). Permissions FLEET_DOC_VIEW / FLEET_DOC_MANAGE. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/fleet-document")
public class FleetDocumentController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).FLEET_DOC_VIEW)";
    static final String MANAGE = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).FLEET_DOC_MANAGE)";
    static final String STANDARD_TEMPLATE = "Standard fleet expiry sheet";

    private final FleetDocumentService service;
    private final TemplateService templates;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public FleetDocumentController(FleetDocumentService service, TemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    @PreAuthorize(VIEW)
    @GetMapping
    public GenericDataDTO list(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) Long vehicleId) {
        return data("Documents fetched", () -> service.list(user, vehicleId));
    }

    /** Every paper with days left; {@code days} > 0 keeps only expired, missing and due within that many days. */
    @PreAuthorize(VIEW)
    @GetMapping("/expiry")
    public GenericDataDTO expiry(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) Integer days,
                                 @RequestParam(required = false) Long vehicleId) {
        return data("Expiry sheet", () -> service.expirySheet(user, days, vehicleId));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/expiry/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> expiryPdf(@AuthenticationPrincipal LoggedInUser user, @RequestParam(required = false) Integer days,
                                       @RequestParam(required = false) Long vehicleId,
                                       @RequestParam(required = false) Long templateId,
                                       @RequestParam(required = false) String lang) {
        return file("Expiry sheet PDF", MediaType.APPLICATION_PDF, null, () -> templates.renderDocument(user.getCompanyId(), "FLEET_EXPIRY",
                STANDARD_TEMPLATE, templateId, service.templateVariables(service.expirySheet(user, days, vehicleId)),
                DocumentPrint.of(lang, null, null, null)));
    }

    /** Multipart: {@code document} (JSON) and an optional {@code file} (photo or PDF). */
    @PreAuthorize(MANAGE)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @RequestPart("document") String document,
                                 @RequestPart(value = "file", required = false) MultipartFile file) {
        return data("Document saved", () -> service.create(user, read(document), file));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Document fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(MANAGE)
    @PutMapping(value = "/{uuid}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO update(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestPart("document") String document,
                                 @RequestPart(value = "file", required = false) MultipartFile file) {
        return data("Document saved", () -> service.update(user, uuid, read(document), file));
    }

    @PreAuthorize(MANAGE)
    @DeleteMapping("/{uuid}")
    public GenericDataDTO delete(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return run("Delete document", () -> {
            service.delete(user, uuid);
            return ok("Document deleted");
        });
    }

    @PreAuthorize(VIEW)
    @GetMapping("/{uuid}/file")
    public ResponseEntity<?> download(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        FleetDocumentService.FileBytes[] holder = new FleetDocumentService.FileBytes[1];
        ResponseEntity<?> res = file("Fleet document file", MediaType.APPLICATION_OCTET_STREAM, null, () -> {
            holder[0] = service.file(user, uuid);
            return holder[0].bytes();
        });
        if (holder[0] == null || holder[0].contentType() == null || !res.getStatusCode().is2xxSuccessful()) return res;
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(holder[0].contentType())).body(holder[0].bytes());
    }

    private FleetDocumentData read(String json) {
        try {
            return mapper.readValue(json, FleetDocumentData.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("The details sent are not readable.");
        }
    }
}
