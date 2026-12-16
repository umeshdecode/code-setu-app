package com.cargosetu.hr;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.config.utils.UrlConstants;
import com.cargosetu.dto.StaffDTO;
import com.cargosetu.service.StaffService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Staff management S1 endpoints next to StaffController: exit / rejoin, ownership, staff
 * documents, and what the logged-in user may do (for showing or hiding app screens).
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + UrlConstants.StaffUrlConstants.STAFF)
public class StaffHrController {

    private final StaffService staffService;
    private final StaffDocumentService documents;
    private final AccessScopeService access;

    public StaffHrController(StaffService staffService, StaffDocumentService documents, AccessScopeService access) {
        this.staffService = staffService;
        this.documents = documents;
        this.access = access;
    }

    public record ExitRequest(LocalDate exitDate, String exitReason, String exitNote) {}

    private static GenericDataDTO ok(Object data, String message) {
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(CommonStatusCode.SUCCESS);
        dto.setResponseMessege(message);
        dto.setData(data);
        return dto;
    }

    /** Marks a staff member as left: their login stops working at once. */
    @PreAuthorize("@permissionService.hasAccess('STAFF', 'EXIT')")
    @PostMapping("/{staffId}/exit")
    public GenericDataDTO exit(@PathVariable Long staffId, @RequestBody(required = false) ExitRequest body) {
        ExitRequest r = body == null ? new ExitRequest(null, null, null) : body;
        StaffDTO staff = staffService.exitStaff(staffId, r.exitDate(), r.exitReason(), r.exitNote());
        return ok(staff, "Staff marked as left");
    }

    @PreAuthorize("@permissionService.hasAccess('STAFF', 'EXIT')")
    @PostMapping("/{staffId}/rejoin")
    public GenericDataDTO rejoin(@PathVariable Long staffId) {
        return ok(staffService.rejoinStaff(staffId), "Staff is working again");
    }

    /** Hands company ownership to another company admin. Only the owner can. */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{staffId}/make-owner")
    public GenericDataDTO makeOwner(@PathVariable Long staffId) {
        return ok(staffService.makeOwner(staffId), "Ownership handed over");
    }

    /** The logged-in user's owner / admin flags and permission scopes (code -> OWN|TEAM|BRANCH|COMPANY). */
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me/access")
    public GenericDataDTO myAccess() {
        AccessScopeService.Me me = access.me();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staffId", me.staffId());
        m.put("owner", me.owner());
        m.put("companyAdmin", me.companyAdmin());
        m.put("superAdmin", me.superAdmin());
        Map<String, String> scopes = new TreeMap<>();
        me.scopes().forEach((k, v) -> scopes.put(k, v.name()));
        m.put("scopes", scopes);
        return ok(m, "Success");
    }

    // ── Documents ──────────────────────────────────────────────────────────

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{staffId}/documents")
    public GenericDataDTO listDocuments(@PathVariable Long staffId) {
        GenericDataDTO dto = ok(null, "Success");
        dto.setDataList(documents.list(staffId));
        return dto;
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/myprofile/documents")
    public GenericDataDTO myDocuments(@AuthenticationPrincipal LoggedInUser user) {
        return listDocuments(user.getStaffId());
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping(value = "/{staffId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO addDocument(@PathVariable Long staffId,
                                      @RequestParam("docType") String docType,
                                      @RequestParam(value = "docNumber", required = false) String docNumber,
                                      @RequestParam(value = "expiryDate", required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiryDate,
                                      @RequestParam(value = "note", required = false) String note,
                                      @RequestPart(value = "file", required = false) MultipartFile file) {
        return ok(documents.add(staffId, docType, docNumber, expiryDate, note, file), "Document saved");
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping(value = "/myprofile/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO addMyDocument(@AuthenticationPrincipal LoggedInUser user,
                                        @RequestParam("docType") String docType,
                                        @RequestParam(value = "docNumber", required = false) String docNumber,
                                        @RequestParam(value = "expiryDate", required = false)
                                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiryDate,
                                        @RequestParam(value = "note", required = false) String note,
                                        @RequestPart(value = "file", required = false) MultipartFile file) {
        return addDocument(user.getStaffId(), docType, docNumber, expiryDate, note, file);
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/documents/{documentId}/content")
    public ResponseEntity<byte[]> documentContent(@PathVariable Long documentId) {
        Map.Entry<byte[], String> file = documents.content(documentId);
        if (file == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, file.getValue())
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                .body(file.getKey());
    }

    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/documents/{documentId}")
    public GenericDataDTO deleteDocument(@PathVariable Long documentId) {
        documents.delete(documentId);
        return ok(null, "Document deleted");
    }
}
