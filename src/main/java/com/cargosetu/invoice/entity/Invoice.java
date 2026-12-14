package com.cargosetu.invoice.entity;

import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.tax.GstDocument;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A GST invoice: tax invoice or bill of supply (INVOICE_KIND). The PDF is always rendered from
 * this record. A draft has no number; Issue gives it one from the INVOICE series and locks it.
 * Status: DRAFT, ISSUED, PARTLY_PAID, PAID, CANCELLED.
 */
@Entity
@Table(name = "tbl_gst_invoice")
@Getter
@Setter
@NoArgsConstructor
public class Invoice implements GstDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "invoice_id")
    private Long invoiceId;

    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;

    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "branch_id")
    private Long branchId;

    /** INVOICE_KIND option code. */
    @Column(name = "doc_kind", nullable = false, length = 20)
    private String docKind;
    @Column(name = "invoice_no", length = 30)
    private String invoiceNo;
    @Column(name = "invoice_date")
    private LocalDate invoiceDate;
    @Column(name = "due_date")
    private LocalDate dueDate;
    /** INVOICE_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    /** INVOICE_SOURCE option code. */
    @Column(name = "source_type", length = 20)
    private String sourceType;
    @Column(name = "quotation_id")
    private Long quotationId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    /** For credit and debit notes (Phase E2): the invoice they change. */
    @Column(name = "original_invoice_id")
    private Long originalInvoiceId;
    @Column(name = "note_reason", length = 30)
    private String noteReason;
    /** The billed customer, used for lists, filters and payments. Null for a one-off party. */
    @Column(name = "customer_id")
    private Long customerId;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "customerId", column = @Column(name = "bill_customer_id")),
            @AttributeOverride(name = "name", column = @Column(name = "bill_name")),
            @AttributeOverride(name = "address", column = @Column(name = "bill_address")),
            @AttributeOverride(name = "city", column = @Column(name = "bill_city")),
            @AttributeOverride(name = "stateCode", column = @Column(name = "bill_state_code")),
            @AttributeOverride(name = "pincode", column = @Column(name = "bill_pincode")),
            @AttributeOverride(name = "gstin", column = @Column(name = "bill_gstin")),
            @AttributeOverride(name = "phone", column = @Column(name = "bill_phone"))
    })
    private LrParty billTo = new LrParty();

    @Column(name = "from_city", length = 100)
    private String fromCity;
    /** Origin state: the place of supply when the party has no GSTIN. */
    @Column(name = "from_state_code", length = 2)
    private String fromStateCode;
    @Column(name = "to_city", length = 100)
    private String toCity;
    @Column(name = "to_state_code", length = 2)
    private String toStateCode;
    @Column(name = "declared_value")
    private BigDecimal declaredValue;
    /** GST_PAYER code copied from the LRs; TRANSPORTER means forward charge. */
    @Column(name = "gst_payer", length = 30)
    private String gstPayer;

    @Column(name = "place_of_supply", length = 2)
    private String placeOfSupply;
    /** INTRA (CGST+SGST), INTER (IGST) or NONE (no GST). */
    @Column(name = "tax_mode", length = 20)
    private String taxMode;
    /** True when some lines are under reverse charge. */
    @Column(name = "reverse_charge")
    private Boolean reverseCharge = false;
    /** The company's GTA_TAX_MODE when issued. */
    @Column(name = "gta_tax_mode", length = 30)
    private String gtaTaxMode;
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
    /** Tax the recipient pays directly under reverse charge; not part of the total. */
    @Column(name = "rcm_tax")
    private BigDecimal rcmTax;
    @Column(name = "round_off")
    private BigDecimal roundOff;
    @Column(name = "grand_total")
    private BigDecimal grandTotal;
    /** Received through receipts (cash plus TDS) allocated to this invoice. */
    @Column(name = "amount_received")
    private BigDecimal amountReceived;
    /** Credit notes against this invoice (Phase E2). */
    @Column(name = "amount_credited")
    private BigDecimal amountCredited;
    @Column(name = "balance_due")
    private BigDecimal balanceDue;

    @Column(name = "terms", columnDefinition = "TEXT")
    private String terms;
    @Column(name = "notes", length = 1000)
    private String notes;
    @Column(name = "template_id")
    private Long templateId;
    /** Company as it was when issued (JSON). */
    @Column(name = "company_snapshot", columnDefinition = "TEXT")
    private String companySnapshot;

    /** E-invoice fields (Phase E3). */
    @Column(name = "irn", length = 64)
    private String irn;
    @Column(name = "ack_no", length = 30)
    private String ackNo;
    @Column(name = "ack_date")
    private LocalDateTime ackDate;
    @Column(name = "signed_qr", columnDefinition = "TEXT")
    private String signedQr;
    @Column(name = "einvoice_status", length = 20)
    private String einvoiceStatus;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
    /** INVOICE_CANCEL_REASON option code. */
    @Column(name = "cancel_reason", length = 30)
    private String cancelReason;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "is_delete")
    private Boolean isDelete = false;

    /** Phase G4: a proforma invoice (its own PROFORMA series, never paid, converts to a tax invoice). */
    @Column(name = "is_proforma")
    private Boolean proforma = false;
    /** On a tax invoice: the proforma it was made from. */
    @Column(name = "proforma_id")
    private Long proformaId;
    /** On a converted proforma: the tax invoice made from it. */
    @Column(name = "converted_invoice_id")
    private Long convertedInvoiceId;

    public boolean isProformaInvoice() {
        return Boolean.TRUE.equals(proforma);
    }

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<InvoiceLine> lines = new ArrayList<>();

    /** LRs billed on this invoice. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tbl_gst_invoice_lr", joinColumns = @JoinColumn(name = "invoice_id"))
    @Column(name = "lr_id")
    private Set<Long> lrIds = new LinkedHashSet<>();

    public void replaceLines(List<InvoiceLine> newLines) {
        lines.clear();
        int i = 1;
        for (InvoiceLine l : newLines) {
            l.setInvoice(this);
            l.setSortOrder(i++);
            lines.add(l);
        }
    }
}
