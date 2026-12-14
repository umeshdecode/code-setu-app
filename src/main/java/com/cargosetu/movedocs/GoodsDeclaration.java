package com.cargosetu.movedocs;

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
 * Household goods declaration (Phase G4c): the customer declares that the goods of a move are used
 * household goods for personal use, lists them with their value, and signs.
 */
@Entity
@Table(name = "tbl_goods_declaration")
@Getter
@Setter
@NoArgsConstructor
public class GoodsDeclaration {
    public static final String ACTIVE = "ACTIVE";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "declaration_id")
    private Long declarationId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "shifting_id", nullable = false)
    private Long shiftingId;
    @Column(name = "declaration_no", length = 30)
    private String declarationNo;
    @Column(name = "declaration_date")
    private LocalDate declarationDate;
    @Column(name = "customer_name", length = 150)
    private String customerName;
    @Column(name = "customer_phone", length = 20)
    private String customerPhone;
    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "to_city", length = 100)
    private String toCity;
    /** RISK_TYPE option code (OWNER / CARRIER). */
    @Column(name = "risk_type", length = 20)
    private String riskType;
    @Column(name = "total_value", precision = 14, scale = 2)
    private BigDecimal totalValue;
    @Column(name = "signed_place", length = 100)
    private String signedPlace;
    @Column(name = "signed_at")
    private LocalDateTime signedAt;
    @Column(name = "signature_key", length = 500)
    private String signatureKey;
    @Column(name = "remarks", length = 1000)
    private String remarks;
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
    @JoinColumn(name = "declaration_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<GoodsDeclarationItem> items = new ArrayList<>();
}
