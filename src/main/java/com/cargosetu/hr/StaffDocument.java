package com.cargosetu.hr;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A paper kept for a staff member: Aadhaar, PAN, driving licence, offer letter ... */
@Entity
@Table(name = "tblt_staff_document")
@Getter
@Setter
@NoArgsConstructor
public class StaffDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "document_id")
    private Long documentId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    /** STAFF_DOCUMENT_TYPE option code. */
    @Column(name = "doc_type", nullable = false, length = 50)
    private String docType;
    @Column(name = "doc_number", length = 60)
    private String docNumber;
    @Column(name = "expiry_date")
    private LocalDate expiryDate;
    @Column(name = "file_key", length = 500)
    private String fileKey;
    @Column(name = "file_name", length = 255)
    private String fileName;
    @Column(name = "content_type", length = 100)
    private String contentType;
    @Column(name = "note", length = 500)
    private String note;
    @Column(name = "is_deleted")
    private Boolean isDeleted = false;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
