package com.cargosetu.hr;

import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.service.StaffService;
import com.cargosetu.utils.CommonStatusCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Staff papers (Aadhaar, PAN, licence, offer letter ...). The person sees and adds their own;
 * others need STAFF_PII_VIEW to see them and STAFF_UPDATE to add or delete them, within scope.
 */
@Service
@Slf4j
public class StaffDocumentService {

    public static final String DOC_TYPE_LIST = "STAFF_DOCUMENT_TYPE";
    private static final Set<String> ALLOWED = Set.of("jpg", "jpeg", "png", "webp", "pdf");
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final StaffDocumentRepository repository;
    private final StaffRepository staffRepository;
    private final S3StorageService s3;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public StaffDocumentService(StaffDocumentRepository repository, StaffRepository staffRepository, S3StorageService s3,
                                AccessScopeService access, OptionListService options, I18nService i18n) {
        this.repository = repository;
        this.staffRepository = staffRepository;
        this.s3 = s3;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    private Staff staff(Long staffId) {
        return staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Staff not found"));
    }

    private void requireRead(Staff s) {
        if (!Objects.equals(access.me().staffId(), s.getStaffId())) {
            access.require(StaffJobService.PERM_PII, s.getStaffId(), s.getCompanyId());
        }
    }

    private void requireWrite(Staff s) {
        if (!Objects.equals(access.me().staffId(), s.getStaffId())) {
            access.require("STAFF_UPDATE", s.getStaffId(), s.getCompanyId());
            access.require(StaffJobService.PERM_PII, s.getStaffId(), s.getCompanyId());
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(Long staffId) {
        Staff s = staff(staffId);
        requireRead(s);
        String lang = Lang.current();
        List<Map<String, Object>> out = new ArrayList<>();
        for (StaffDocument d : repository.findByStaffIdAndIsDeletedFalseOrderByDocumentIdDesc(staffId)) {
            out.add(view(d, lang));
        }
        return out;
    }

    private Map<String, Object> view(StaffDocument d, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("documentId", d.getDocumentId());
        m.put("staffId", d.getStaffId());
        m.put("docType", d.getDocType());
        m.put("docTypeLabel", options.find(DOC_TYPE_LIST, d.getDocType()).map(o -> i18n.optionLabel(o, lang)).orElse(d.getDocType()));
        m.put("docNumber", d.getDocNumber());
        m.put("expiryDate", d.getExpiryDate());
        m.put("expired", d.getExpiryDate() != null && d.getExpiryDate().isBefore(LocalDate.now()));
        m.put("fileName", d.getFileName());
        m.put("contentType", d.getContentType());
        m.put("hasFile", d.getFileKey() != null);
        m.put("note", d.getNote());
        m.put("createdAt", d.getCreatedAt());
        return m;
    }

    @Transactional
    public Map<String, Object> add(Long staffId, String docType, String docNumber, LocalDate expiryDate, String note,
                                   MultipartFile file) {
        Staff s = staff(staffId);
        requireWrite(s);
        String type = docType == null ? "" : docType.trim().toUpperCase();
        if (!options.isValid(DOC_TYPE_LIST, type)) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Choose a document type from the list");
        }
        if ((file == null || file.isEmpty()) && (docNumber == null || docNumber.isBlank())) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Add a photo or the document number");
        }
        StaffDocument d = new StaffDocument();
        d.setCompanyId(s.getCompanyId());
        d.setStaffId(s.getStaffId());
        d.setDocType(type);
        d.setDocNumber(docNumber == null || docNumber.isBlank() ? null : docNumber.trim());
        d.setExpiryDate(expiryDate);
        d.setNote(note == null || note.isBlank() ? null : note.trim());
        d.setCreatedBy(access.me().staffId());
        d.setCreatedAt(LocalDateTime.now());
        d.setUpdatedAt(LocalDateTime.now());
        if (file != null && !file.isEmpty()) {
            checkFile(file);
            try {
                S3UploadResult up = s3.uploadFile(file, StaffService.PROFILE_IMAGE_CONFIG_KEY, "staff-docs/" + s.getStaffId() + "/");
                d.setFileKey(up.getS3Key());
                d.setFileName(file.getOriginalFilename());
                d.setContentType(file.getContentType());
            } catch (Exception e) {
                log.error("Staff document upload failed for staff {}", staffId, e);
                throw new CustomValidationException(CommonStatusCode.INTERNAL_SERVER_ERROR, "Could not upload the document");
            }
        }
        return view(repository.save(d), Lang.current());
    }

    private void checkFile(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Document must be 10 MB or smaller");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot + 1).toLowerCase() : "";
        if (!ALLOWED.contains(ext)) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Only jpg, png, webp and pdf files are allowed");
        }
    }

    /** File bytes and content type, or null when there is no file. */
    @Transactional(readOnly = true)
    public Map.Entry<byte[], String> content(Long documentId) {
        StaffDocument d = repository.findByDocumentIdAndIsDeletedFalse(documentId)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Document not found"));
        requireRead(staff(d.getStaffId()));
        if (d.getFileKey() == null) return null;
        byte[] bytes = s3.downloadFile(d.getFileKey(), StaffService.PROFILE_IMAGE_CONFIG_KEY);
        return bytes == null ? null : Map.entry(bytes, d.getContentType() == null ? "application/octet-stream" : d.getContentType());
    }

    @Transactional
    public void delete(Long documentId) {
        StaffDocument d = repository.findByDocumentIdAndIsDeletedFalse(documentId)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Document not found"));
        requireWrite(staff(d.getStaffId()));
        d.setIsDeleted(true);
        d.setUpdatedAt(LocalDateTime.now());
        repository.save(d);
    }
}
