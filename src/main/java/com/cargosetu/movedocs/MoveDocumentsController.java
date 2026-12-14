package com.cargosetu.movedocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.repo.ShiftingRepository;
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

import java.util.List;
import java.util.Map;

import static com.cargosetu.lr.controller.LrControllerSupport.data;
import static com.cargosetu.lr.controller.LrControllerSupport.file;

/**
 * Phase G4c move documents: household goods declaration, vehicle condition report and customer
 * survey links. Uses the packing list (SHIFT_INVENTORY) permissions.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL)
public class MoveDocumentsController {

    static final String VIEW = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_READ)";
    static final String EDIT = "hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_UPDATE)"
            + " or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SHIFT_INVENTORY_CREATE)";
    static final String DECLARATION_TEMPLATE = "Standard goods declaration";
    static final String VEHICLE_TEMPLATE = "Standard vehicle condition report";

    private final GoodsDeclarationService declarations;
    private final VehicleConditionService vehicles;
    private final SurveyLinkService surveys;
    private final TemplateService templates;
    private final ShiftingRepository shiftings;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public MoveDocumentsController(GoodsDeclarationService declarations, VehicleConditionService vehicles, SurveyLinkService surveys,
                                   TemplateService templates, ShiftingRepository shiftings) {
        this.declarations = declarations;
        this.vehicles = vehicles;
        this.surveys = surveys;
        this.templates = templates;
        this.shiftings = shiftings;
    }

    // ── Goods declaration ───────────────────────────────────────────

    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/goods-declaration")
    public GenericDataDTO declarations(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Declarations fetched", () -> declarations.forShifting(user, shiftId));
    }

    /** A new declaration filled from the packing list (not saved). */
    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/goods-declaration/draft")
    public GenericDataDTO declarationDraft(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Declaration draft", () -> declarations.draft(user, shiftId));
    }

    /** Multipart: {@code declaration} (JSON of {@link GoodsDeclarationData}) and an optional {@code signature} image. */
    @PreAuthorize(EDIT)
    @PostMapping(value = "/shifting/{shiftId}/goods-declaration", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO createDeclaration(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId,
                                            @RequestPart("declaration") String declaration,
                                            @RequestPart(value = "signature", required = false) MultipartFile signature) {
        return data("Declaration saved", () -> declarations.create(user, shiftId, read(declaration, GoodsDeclarationData.class), signature));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/goods-declaration/{uuid}")
    public GenericDataDTO declaration(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Declaration fetched", () -> declarations.get(user, uuid));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/goods-declaration/{uuid}/cancel")
    public GenericDataDTO cancelDeclaration(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                            @RequestBody(required = false) Map<String, String> body) {
        return data("Declaration cancelled", () -> declarations.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/goods-declaration/{uuid}/signature")
    public ResponseEntity<?> declarationSignature(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return file("Signature", MediaType.IMAGE_PNG, null, () -> declarations.signature(user, uuid));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/goods-declaration/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> declarationPdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                            @RequestParam(required = false) Long templateId,
                                            @RequestParam(required = false) String lang) {
        return file("Declaration PDF", MediaType.APPLICATION_PDF, null, () -> {
            GoodsDeclaration g = declarations.entity(user, uuid);
            Map<String, Object> vars = declarations.templateVariables(g, shiftings.findById(g.getShiftingId()).orElse(null));
            return templates.renderDocument(g.getCompanyId(), "GOODS_DECLARATION", DECLARATION_TEMPLATE, templateId, vars,
                    DocumentPrint.of(lang, g.getStatus(), null, g.getUuid()));
        });
    }

    // ── Vehicle condition report ────────────────────────────────────

    /** Reports of a move ({@code shiftingId}) or of an LR ({@code lrUuid}). */
    @PreAuthorize(VIEW)
    @GetMapping("/vehicle-condition")
    public GenericDataDTO vehicleReports(@AuthenticationPrincipal LoggedInUser user,
                                         @RequestParam(required = false) Long shiftingId,
                                         @RequestParam(required = false) String lrUuid) {
        return data("Vehicle reports fetched", () -> vehicles.list(user, shiftingId, lrUuid));
    }

    /**
     * Multipart: {@code report} (JSON of {@link VehicleConditionData} with shiftingId or lrUuid), up to 12
     * {@code photos}, optional {@code customerSignature} and {@code staffSignature} images.
     */
    @PreAuthorize(EDIT)
    @PostMapping(value = "/vehicle-condition", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO createVehicleReport(@AuthenticationPrincipal LoggedInUser user,
                                              @RequestPart("report") String report,
                                              @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
                                              @RequestPart(value = "customerSignature", required = false) MultipartFile customerSignature,
                                              @RequestPart(value = "staffSignature", required = false) MultipartFile staffSignature) {
        return data("Vehicle report saved", () -> vehicles.create(user, read(report, VehicleConditionData.class), photos,
                customerSignature, staffSignature));
    }

    @PreAuthorize(VIEW)
    @GetMapping("/vehicle-condition/{uuid}")
    public GenericDataDTO vehicleReport(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Vehicle report fetched", () -> vehicles.get(user, uuid));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/vehicle-condition/{uuid}/cancel")
    public GenericDataDTO cancelVehicleReport(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                              @RequestBody(required = false) Map<String, String> body) {
        return data("Vehicle report cancelled", () -> vehicles.cancel(user, uuid, body == null ? null : body.get("note")));
    }

    /** A photo by position (0, 1, ...) or a signature ({@code customer} / {@code staff}). */
    @PreAuthorize(VIEW)
    @GetMapping("/vehicle-condition/{uuid}/image/{which}")
    public ResponseEntity<?> vehicleImage(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid, @PathVariable String which) {
        return file("Vehicle report image", MediaType.IMAGE_JPEG, null, () -> vehicles.image(user, uuid, which));
    }

    @PreAuthorize(VIEW)
    @GetMapping(value = "/vehicle-condition/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> vehiclePdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                        @RequestParam(required = false) Long templateId,
                                        @RequestParam(required = false) String lang) {
        return file("Vehicle report PDF", MediaType.APPLICATION_PDF, null, () -> {
            VehicleCondition v = vehicles.entity(user, uuid);
            Map<String, Object> vars = vehicles.templateVariables(v);
            if (v.getShiftingId() != null) vehicles.addMove(vars, shiftings.findById(v.getShiftingId()).orElse(null));
            return templates.renderDocument(v.getCompanyId(), "VEHICLE_CONDITION", VEHICLE_TEMPLATE, templateId, vars,
                    DocumentPrint.of(lang, v.getStatus(), null, v.getUuid()));
        });
    }

    // ── Survey links ────────────────────────────────────────────────

    @PreAuthorize(VIEW)
    @GetMapping("/shifting/{shiftId}/survey-link")
    public GenericDataDTO surveyLinks(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId) {
        return data("Survey links fetched", () -> surveys.forShifting(user, shiftId));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/shifting/{shiftId}/survey-link")
    public GenericDataDTO createSurveyLink(@AuthenticationPrincipal LoggedInUser user, @PathVariable Long shiftId,
                                          @RequestBody(required = false) SurveyLinkData.CreateRequest body) {
        return data("Survey link made", () -> surveys.create(user, shiftId, body));
    }

    @PreAuthorize(EDIT)
    @PostMapping("/survey-link/{token}/revoke")
    public GenericDataDTO revokeSurveyLink(@AuthenticationPrincipal LoggedInUser user, @PathVariable String token) {
        return data("Survey link stopped", () -> surveys.revoke(user, token));
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("The details sent are not readable.");
        }
    }
}
