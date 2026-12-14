package com.cargosetu.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * A saved look for a business card: an accent color and which fields show. One row per
 * (ownerType, ownerId) — ownerType COMPANY uses the company's companyId as ownerId (the single,
 * shared card shown to everyone at that company); ownerType STAFF uses a staff member's own
 * staffId (their personal card, self-service only).
 */
@Entity
@Table(
        name = "tblm_business_card_config",
        uniqueConstraints = {
                @UniqueConstraint(name = "UK_bcc_owner", columnNames = {"owner_type", "owner_id"})
        },
        indexes = {
                @Index(name = "IDX_bcc_owner", columnList = "owner_type, owner_id")
        }
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BusinessCardConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_type", nullable = false, length = 20)
    private String ownerType;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "accent_color", nullable = false, length = 9)
    private String accentColor;

    /** Comma-separated field codes, e.g. "EMAIL,PHONE,CITY,WEBSITE". */
    @Column(name = "visible_fields", nullable = false, length = 255)
    private String visibleFields;

    /** Layout code, e.g. "DIAGONAL", "BORDERED", "BLOCK" — see DynamicBusinessCard on the mobile side. */
    @Column(name = "template", nullable = false, length = 30)
    private String template;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_by")
    private Long createdBy;

    public static final String OWNER_TYPE_COMPANY = "COMPANY";
    public static final String OWNER_TYPE_STAFF = "STAFF";

    public static final String DEFAULT_TEMPLATE = "DIAGONAL";
}
