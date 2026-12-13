package com.cargosetu.invoice.entity;

import com.cargosetu.tax.GstLine;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One charge on an invoice, with its own SAC and GST rate. Amounts are worked out by the server. */
@Entity
@Table(name = "tbl_gst_invoice_line")
@Getter
@Setter
@NoArgsConstructor
public class InvoiceLine implements GstLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "line_id")
    private Long lineId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Column(name = "sort_order")
    private Integer sortOrder = 0;
    /** CHARGE_HEAD option code; null for a free-text line. */
    @Column(name = "charge_code", length = 50)
    private String chargeCode;
    @Column(name = "description", length = 300)
    private String description;
    @Column(name = "sac_code", length = 10)
    private String sacCode;
    /** RATE_BASIS option code. */
    @Column(name = "rate_basis", length = 30)
    private String rateBasis;
    @Column(name = "quantity")
    private BigDecimal quantity;
    @Column(name = "rate")
    private BigDecimal rate;
    @Column(name = "amount")
    private BigDecimal amount;
    /** Share of the invoice discount on this line. */
    @Column(name = "discount")
    private BigDecimal discount;
    @Column(name = "taxable_value")
    private BigDecimal taxableValue;
    @Column(name = "gst_rate")
    private BigDecimal gstRate;
    @Column(name = "gst_applicable")
    private Boolean gstApplicable = true;
    @Column(name = "cgst")
    private BigDecimal cgst;
    @Column(name = "sgst")
    private BigDecimal sgst;
    @Column(name = "igst")
    private BigDecimal igst;
    @Column(name = "reverse_charge")
    private Boolean reverseCharge = false;
    /** The LR this line bills, on an invoice made from LRs. */
    @Column(name = "lr_id")
    private Long lrId;
}
