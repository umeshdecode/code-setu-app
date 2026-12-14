package com.cargosetu.claims;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Damage or shortage claim (Phase G6) by a customer or consignee against an LR or a move, and its
 * settlement (or rejection). Prints as a claim form and, once decided, a settlement letter.
 */
@Entity
@Table(name = "tbl_damage_claim")
@Getter
@Setter
@NoArgsConstructor
public class DamageClaim {
    public static final String FILED = "FILED";
    public static final String SETTLED = "SETTLED";
    public static final String REJECTED = "REJECTED";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "claim_id")
    private Long claimId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "claim_no", length = 30)
    private String claimNo;
    @Column(name = "claim_date")
    private LocalDate claimDate;
    @Column(name = "lr_id")
    private Long lrId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "insurance_id")
    private Long insuranceId;
    @Column(name = "claimant_name", length = 150)
    private String claimantName;
    @Column(name = "claimant_phone", length = 20)
    private String claimantPhone;
    @Column(name = "claimant_address", length = 500)
    private String claimantAddress;
    @Column(name = "incident_date")
    private LocalDate incidentDate;
    @Column(name = "incident_place", length = 150)
    private String incidentPlace;
    @Column(name = "description", length = 1000)
    private String description;
    @Column(name = "claimed_total", precision = 14, scale = 2)
    private BigDecimal claimedTotal;
    @Column(name = "approved_total", precision = 14, scale = 2)
    private BigDecimal approvedTotal;
    @Column(name = "settled_amount", precision = 14, scale = 2)
    private BigDecimal settledAmount;
    /** PAYMENT_MODE option code. */
    @Column(name = "settlement_mode", length = 30)
    private String settlementMode;
    @Column(name = "settlement_ref", length = 60)
    private String settlementRef;
    @Column(name = "settled_on")
    private LocalDate settledOn;
    @Column(name = "settlement_note", length = 1000)
    private String settlementNote;
    @Column(name = "voucher_id")
    private Long voucherId;
    @Column(name = "reject_reason", length = 1000)
    private String rejectReason;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "claim_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<DamageClaimItem> items = new ArrayList<>();
}
