package com.cargosetu.links;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.controller.LrControllerSupport;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/** Parents and children of a document: GET /document-links?type=INVOICE&uuid=... */
@RestController
@RequestMapping("/api/v2/cargosetu/document-links")
public class DocumentLinkController {

    private final DocumentLinkService service;

    public DocumentLinkController(DocumentLinkService service) {
        this.service = service;
    }

    @GetMapping
    public GenericDataDTO related(@AuthenticationPrincipal LoggedInUser user, @RequestParam String type, @RequestParam String uuid) {
        return LrControllerSupport.data("Linked documents",
                () -> service.related(user.getCompanyId(), type.toUpperCase(Locale.ROOT), uuid));
    }
}
