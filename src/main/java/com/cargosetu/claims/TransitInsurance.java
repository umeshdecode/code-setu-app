package com.cargosetu.claims;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Transit insurance certificate (Phase G6) for the goods of a move: the company's policy with an
 * insurer covers this transit for the declared value, at a premium charged to the customer.
 */
@Entity
@Table(name = "tbl_transit_insurance")
@Getter
@Setter
@NoArgsConstructor
public class TransitInsurance {
    public static final String ACTIVE = "ACTIVE";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "insurance_id")
    private Long insuranceId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "shifting_id", nullable = false)
    private Long shiftingId;
    @Column(name = "certificate_no", length = 30)
    private String certificateNo;
    @Column(name = "issue_date")
    private LocalDate issueDate;
    @Column(name = "insurer_name", length = 150)
    private String insurerName;
    @Column(name = "policy_no", length = 60)
    private String policyNo;
    /** TRANSIT_COVER_TYPE option code. */
    @Column(name = "cover_type", length = 30)
    private String coverType;
    @Column(name = "insured_name", length = 150)
    private String insuredName;
    @Column(name = "insured_phone", length = 20)
    private String insuredPhone;
    @Column(name = "insured_address", length = 500)
    private String insuredAddress;
    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "to_city", length = 100)
    private String toCity;
    @Column(name = "transit_start")
    private LocalDate transitStart;
    @Column(name = "valid_till")
    private LocalDate validTill;
    @Column(name = "vehicle_no", length = 20)
    private String vehicleNo;
    @Column(name = "goods_description", length = 500)
    private String goodsDescription;
    @Column(name = "packages")
    private Integer packages;
    @Column(name = "declared_value", precision = 14, scale = 2)
    private BigDecimal declaredValue;
    @Column(name = "premium_rate", precision = 6, scale = 3)
    private BigDecimal premiumRate;
    @Column(name = "premium", precision = 14, scale = 2)
    private BigDecimal premium;
    @Column(name = "gst_rate", precision = 5, scale = 2)
    private BigDecimal gstRate;
    @Column(name = "gst_amount", precision = 14, scale = 2)
    private BigDecimal gstAmount;
    @Column(name = "total_premium", precision = 14, scale = 2)
    private BigDecimal totalPremium;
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
}
