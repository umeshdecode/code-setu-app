package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A link the customer opens (no login) to list their goods room by room. Submitting it adds the
 * items to the move's packing list, which fills the survey on the quotation (Phase G4c).
 */
@Entity
@Table(name = "tbl_survey_link")
@Getter
@Setter
@NoArgsConstructor
public class SurveyLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "link_id")
    private Long linkId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "shifting_id", nullable = false)
    private Long shiftingId;
    @Column(name = "token", nullable = false, unique = true, length = 64)
    private String token;
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
    @Column(name = "item_count")
    private Integer itemCount;
    @Column(name = "customer_note", length = 1000)
    private String customerNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /** ACTIVE, SUBMITTED, EXPIRED or REVOKED. */
    public String state(LocalDateTime now) {
        if (submittedAt != null) return "SUBMITTED";
        if (revokedAt != null) return "REVOKED";
        if (expiresAt != null && now.isAfter(expiresAt)) return "EXPIRED";
        return "ACTIVE";
    }
}
