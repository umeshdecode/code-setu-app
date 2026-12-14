package com.cargosetu.fleetdocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A vehicle paper (Phase G6): RC, insurance, permit, fitness, PUC... (FLEET_DOC_TYPE) with its validity. */
@Entity
@Table(name = "tbl_fleet_document")
@Getter
@Setter
@NoArgsConstructor
public class FleetDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "fleet_doc_id")
    private Long fleetDocId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;
    /** FLEET_DOC_TYPE option code. */
    @Column(name = "doc_type", length = 30)
    private String docType;
    @Column(name = "doc_no", length = 60)
    private String docNo;
    @Column(name = "issuer", length = 150)
    private String issuer;
    @Column(name = "issued_on")
    private LocalDate issuedOn;
    @Column(name = "valid_till")
    private LocalDate validTill;
    @Column(name = "amount", precision = 14, scale = 2)
    private BigDecimal amount;
    @Column(name = "remarks", length = 500)
    private String remarks;
    @Column(name = "file_key", length = 500)
    private String fileKey;
    @Column(name = "file_type", length = 60)
    private String fileType;
    @Column(name = "is_deleted")
    private Boolean deleted = false;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
