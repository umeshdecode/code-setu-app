package com.cargosetu.lr.entity;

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
 * An LR (lorry receipt, bilty, consignment note). The PDF is always rendered from this record.
 * A draft has no number; Book allocates it. Status: DRAFT, BOOKED, IN_TRANSIT, DELIVERED, CANCELLED.
 */
@Entity
@Table(name = "tbl_lr")
@Getter
@Setter
@NoArgsConstructor
public class LorryReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "lr_id")
    private Long lrId;

    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;

    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "branch_id")
    private Long branchId;

    @Column(name = "lr_no", length = 50)
    private String lrNo;
    @Column(name = "lr_date")
    private LocalDate lrDate;
    /** LR_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "quotation_id")
    private Long quotationId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "trip_id")
    private Long tripId;
    /** The challan this LR is on, if any. */
    @Column(name = "challan_id")
    private Long challanId;
    /** The customer the LR is for (usually the billing party), used for lists and filters. */
    @Column(name = "customer_id")
    private Long customerId;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "customerId", column = @Column(name = "consignor_customer_id")),
            @AttributeOverride(name = "name", column = @Column(name = "consignor_name")),
            @AttributeOverride(name = "address", column = @Column(name = "consignor_address")),
            @AttributeOverride(name = "city", column = @Column(name = "consignor_city")),
            @AttributeOverride(name = "stateCode", column = @Column(name = "consignor_state_code")),
            @AttributeOverride(name = "pincode", column = @Column(name = "consignor_pincode")),
            @AttributeOverride(name = "gstin", column = @Column(name = "consignor_gstin")),
            @AttributeOverride(name = "phone", column = @Column(name = "consignor_phone"))
    })
    private LrParty consignor = new LrParty();

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "customerId", column = @Column(name = "consignee_customer_id")),
            @AttributeOverride(name = "name", column = @Column(name = "consignee_name")),
            @AttributeOverride(name = "address", column = @Column(name = "consignee_address")),
            @AttributeOverride(name = "city", column = @Column(name = "consignee_city")),
            @AttributeOverride(name = "stateCode", column = @Column(name = "consignee_state_code")),
            @AttributeOverride(name = "pincode", column = @Column(name = "consignee_pincode")),
            @AttributeOverride(name = "gstin", column = @Column(name = "consignee_gstin")),
            @AttributeOverride(name = "phone", column = @Column(name = "consignee_phone"))
    })
    private LrParty consignee = new LrParty();

    /** LR_BILLING_PARTY option code: CONSIGNOR, CONSIGNEE or OTHER (then {@link #billing} is used). */
    @Column(name = "billing_party", length = 20)
    private String billingParty;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "customerId", column = @Column(name = "billing_customer_id")),
            @AttributeOverride(name = "name", column = @Column(name = "billing_name")),
            @AttributeOverride(name = "address", column = @Column(name = "billing_address")),
            @AttributeOverride(name = "city", column = @Column(name = "billing_city")),
            @AttributeOverride(name = "stateCode", column = @Column(name = "billing_state_code")),
            @AttributeOverride(name = "pincode", column = @Column(name = "billing_pincode")),
            @AttributeOverride(name = "gstin", column = @Column(name = "billing_gstin")),
            @AttributeOverride(name = "phone", column = @Column(name = "billing_phone"))
    })
    private LrParty billing = new LrParty();

    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "from_state_code", length = 2)
    private String fromStateCode;
    @Column(name = "to_city", length = 100)
    private String toCity;
    @Column(name = "to_state_code", length = 2)
    private String toStateCode;

    @Column(name = "vehicle_id")
    private Long vehicleId;
    @Column(name = "vehicle_no", length = 20)
    private String vehicleNo;
    @Column(name = "driver_id")
    private Long driverId;
    @Column(name = "driver_name", length = 150)
    private String driverName;
    @Column(name = "driver_phone", length = 20)
    private String driverPhone;
    @Column(name = "driver_license_no", length = 30)
    private String driverLicenseNo;
    /** Days after arrival before demurrage is charged (Phase G3). */
    @Column(name = "demurrage_free_days")
    private Integer demurrageFreeDays;
    @Column(name = "demurrage_per_day")
    private BigDecimal demurragePerDay;

    @Column(name = "goods_invoice_no", length = 50)
    private String goodsInvoiceNo;
    @Column(name = "goods_invoice_date")
    private LocalDate goodsInvoiceDate;
    @Column(name = "goods_value")
    private BigDecimal goodsValue;
    @Column(name = "eway_bill_no", length = 20)
    private String ewayBillNo;
    @Column(name = "eway_bill_valid_till")
    private LocalDate ewayBillValidTill;
    @Column(name = "declared_value")
    private BigDecimal declaredValue;

    /** LR_PAYMENT_TERM option code. */
    @Column(name = "payment_term", length = 30)
    private String paymentTerm;
    /** GST_PAYER option code. */
    @Column(name = "gst_payer", length = 30)
    private String gstPayer;
    /** RISK_TYPE option code. */
    @Column(name = "risk_type", length = 30)
    private String riskType;
    @Column(name = "insurance_company", length = 150)
    private String insuranceCompany;
    @Column(name = "insurance_policy_no", length = 60)
    private String insurancePolicyNo;
    @Column(name = "insurance_amount")
    private BigDecimal insuranceAmount;

    @Column(name = "total_packages")
    private Integer totalPackages;
    @Column(name = "total_actual_weight")
    private BigDecimal totalActualWeight;
    @Column(name = "total_charged_weight")
    private BigDecimal totalChargedWeight;
    @Column(name = "freight_total")
    private BigDecimal freightTotal;
    @Column(name = "advance_received")
    private BigDecimal advanceReceived;
    @Column(name = "remarks", length = 1000)
    private String remarks;
    @Column(name = "terms", columnDefinition = "TEXT")
    private String terms;
    @Column(name = "template_id")
    private Long templateId;
    /** Company as it was when the LR was booked (JSON). */
    @Column(name = "company_snapshot", columnDefinition = "TEXT")
    private String companySnapshot;

    @Column(name = "booked_at")
    private LocalDateTime bookedAt;
    @Column(name = "dispatched_at")
    private LocalDateTime dispatchedAt;
    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
    @Column(name = "cancel_reason", length = 30)
    private String cancelReason;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;

    @Column(name = "pod_received_by", length = 150)
    private String podReceivedBy;
    @Column(name = "pod_receiver_phone", length = 20)
    private String podReceiverPhone;
    /** POD_CONDITION option code. */
    @Column(name = "pod_condition", length = 30)
    private String podCondition;
    @Column(name = "pod_remarks", length = 500)
    private String podRemarks;
    @Column(name = "pod_photo_key", length = 500)
    private String podPhotoKey;
    @Column(name = "pod_signature_key", length = 500)
    private String podSignatureKey;
    @Column(name = "pod_recorded_by")
    private Long podRecordedBy;

    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "is_delete")
    private Boolean isDelete = false;

    @OneToMany(mappedBy = "lr", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<LrPackage> packages = new ArrayList<>();

    @OneToMany(mappedBy = "lr", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<LrCharge> charges = new ArrayList<>();

    public void replacePackages(List<LrPackage> list) {
        packages.clear();
        for (LrPackage p : list) {
            p.setLr(this);
            packages.add(p);
        }
    }

    public void replaceCharges(List<LrCharge> list) {
        charges.clear();
        for (LrCharge c : list) {
            c.setLr(this);
            charges.add(c);
        }
    }

    /** The party who pays: consignor, consignee or the separate billing party. */
    public LrParty payer() {
        if ("CONSIGNEE".equals(billingParty)) return consignee;
        if ("OTHER".equals(billingParty)) return billing;
        return consignor;
    }
}
