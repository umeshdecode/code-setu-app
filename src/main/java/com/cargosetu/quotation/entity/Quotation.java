package com.cargosetu.quotation.entity;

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
 * A saved quotation. The PDF is always rendered from this record, so a reprint matches
 * what was sent. Only a DRAFT can change; a sent quotation is revised into a new record.
 */
@Entity
@Table(name = "tbl_quotation")
@Getter
@Setter
@NoArgsConstructor
public class Quotation implements com.cargosetu.tax.GstDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "quotation_id")
    private Long quotationId;

    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;

    @Column(name = "company_id", nullable = false)
    private Integer companyId;

    /** Null while a first draft; allocated at first Send. Revisions add -R1, -R2. */
    @Column(name = "quotation_no", length = 50)
    private String quotationNo;

    /** The first quotation of this chain (itself for revision 0). */
    @Column(name = "root_quotation_id")
    private Long rootQuotationId;

    @Column(name = "revision_no")
    private Integer revisionNo = 0;

    /** QUOTE_TYPE option code: MOVE or FREIGHT. */
    @Column(name = "quote_type", nullable = false, length = 20)
    private String quoteType;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "shifting_id")
    private Long shiftingId;

    /** QUOTATION_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "quote_date")
    private LocalDate quoteDate;

    @Column(name = "valid_till")
    private LocalDate validTill;

    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "from_address", length = 500)
    private String fromAddress;
    @Column(name = "from_state_code", length = 2)
    private String fromStateCode;
    @Column(name = "from_pincode", length = 10)
    private String fromPincode;
    @Column(name = "to_city", length = 100)
    private String toCity;
    @Column(name = "to_address", length = 500)
    private String toAddress;
    @Column(name = "to_state_code", length = 2)
    private String toStateCode;
    @Column(name = "to_pincode", length = 10)
    private String toPincode;
    @Column(name = "move_date")
    private LocalDate moveDate;

    @Column(name = "vehicle_type", length = 100)
    private String vehicleType;
    @Column(name = "material", length = 200)
    private String material;
    @Column(name = "weight_kg")
    private BigDecimal weightKg;
    @Column(name = "declared_value")
    private BigDecimal declaredValue;

    @Column(name = "item_count")
    private Integer itemCount;
    @Column(name = "room_count")
    private Integer roomCount;
    @Column(name = "total_cft")
    private BigDecimal totalCft;
    /** TRUCK_SIZE option code. */
    @Column(name = "suggested_truck", length = 50)
    private String suggestedTruck;
    @Column(name = "truck_trips")
    private Integer truckTrips;

    @Column(name = "lr_payment_term", length = 30)
    private String lrPaymentTerm;

    /** State code that decides CGST+SGST or IGST. */
    @Column(name = "place_of_supply", length = 2)
    private String placeOfSupply;
    /** INTRA (CGST+SGST), INTER (IGST) or NONE (company does not charge GST). */
    @Column(name = "tax_mode", length = 20)
    private String taxMode;

    /** GST_MODE code: each charge its own GST rate, or the same {@link #commonGstRate} on all. */
    @Column(name = "gst_mode", length = 20)
    private String gstMode;
    @Column(name = "common_gst_rate")
    private BigDecimal commonGstRate;

    @Column(name = "subtotal")
    private BigDecimal subtotal;
    @Column(name = "discount_percent")
    private BigDecimal discountPercent;
    @Column(name = "discount_amount")
    private BigDecimal discountAmount;
    @Column(name = "taxable_total")
    private BigDecimal taxableTotal;
    @Column(name = "cgst")
    private BigDecimal cgst;
    @Column(name = "sgst")
    private BigDecimal sgst;
    @Column(name = "igst")
    private BigDecimal igst;
    /** Tax the customer pays directly under reverse charge; not part of the total. */
    @Column(name = "rcm_tax")
    private BigDecimal rcmTax;
    @Column(name = "round_off")
    private BigDecimal roundOff;
    @Column(name = "grand_total")
    private BigDecimal grandTotal;
    @Column(name = "advance_amount")
    private BigDecimal advanceAmount;

    @Column(name = "terms", columnDefinition = "TEXT")
    private String terms;
    @Column(name = "notes", length = 1000)
    private String notes;
    @Column(name = "template_id")
    private Long templateId;

    /** Company and customer as they were when the quotation was sent (JSON). */
    @Column(name = "company_snapshot", columnDefinition = "TEXT")
    private String companySnapshot;
    @Column(name = "customer_snapshot", columnDefinition = "TEXT")
    private String customerSnapshot;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
    @Column(name = "rejected_at")
    private LocalDateTime rejectedAt;
    @Column(name = "reject_reason", length = 30)
    private String rejectReason;
    @Column(name = "reject_note", length = 500)
    private String rejectNote;

    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "is_delete")
    private Boolean isDelete = false;

    @OneToMany(mappedBy = "quotation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<QuotationLine> lines = new ArrayList<>();

    public void replaceLines(List<QuotationLine> newLines) {
        lines.clear();
        for (QuotationLine l : newLines) {
            l.setQuotation(this);
            lines.add(l);
        }
    }
}
