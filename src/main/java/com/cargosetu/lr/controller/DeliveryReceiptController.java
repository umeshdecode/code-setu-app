package com.cargosetu.lr.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.DeliveryReceiptData;
import com.cargosetu.lr.entity.DeliveryReceipt;
import com.cargosetu.lr.service.DeliveryReceiptService;
import com.cargosetu.service.TemplateService;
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

/** Delivery receipts (Phase G4). Uses the LR permissions. */
@RestController
@RequestMapping(BaseURL.BASE_URL)
public class DeliveryReceiptController {

    static final String STANDARD_TEMPLATE = "Standard delivery receipt";

    private final DeliveryReceiptService service;
    private final TemplateService templateService;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public DeliveryReceiptController(DeliveryReceiptService service, TemplateService templateService) {
        this.service = service;
        this.templateService = templateService;
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping("/lr/{lrUuid}/delivery-receipt")
    public GenericDataDTO forLr(@AuthenticationPrincipal LoggedInUser user, @PathVariable String lrUuid) {
        return data("Delivery receipts fetched", () -> service.forLr(user, lrUuid));
    }

    /**
     * Records delivery and makes the receipt. Multipart: {@code receipt} (JSON of
     * {@link DeliveryReceiptData}), optional {@code photo} and {@code signature} images.
     */
    @PreAuthorize(LrController.EDIT)
    @PostMapping(value = "/lr/{lrUuid}/delivery-receipt", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO create(@AuthenticationPrincipal LoggedInUser user, @PathVariable String lrUuid,
                                 @RequestPart("receipt") String receipt,
                                 @RequestPart(value = "photo", required = false) MultipartFile photo,
                                 @RequestPart(value = "signature", required = false) MultipartFile signature) {
        return data("Delivery receipt saved", () -> {
            DeliveryReceiptData d;
            try {
                d = mapper.readValue(receipt, DeliveryReceiptData.class);
            } catch (Exception e) {
                throw new IllegalArgumentException("Delivery receipt details are not readable.");
            }
            return service.create(user, lrUuid, d, photo, signature);
        });
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping("/delivery-receipt/{uuid}")
    public GenericDataDTO get(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        return data("Delivery receipt fetched", () -> service.get(user, uuid));
    }

    @PreAuthorize(LrController.VIEW)
    @GetMapping(value = "/delivery-receipt/{uuid}/pdf", produces = {MediaType.APPLICATION_PDF_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<?> pdf(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid,
                                 @RequestParam(required = false) Long templateId,
                                 @RequestParam(required = false) String lang) {
        return file("Delivery receipt PDF", MediaType.APPLICATION_PDF, null, () -> {
            DeliveryReceipt r = service.entity(user, uuid);
            return templateService.renderDocument(r.getCompanyId(), "DELIVERY_RECEIPT", STANDARD_TEMPLATE, templateId,
                    service.templateVariables(user, r), com.cargosetu.template.DocumentPrint.of(lang, r.getStatus(), null, r.getUuid()));
        });
    }
}
