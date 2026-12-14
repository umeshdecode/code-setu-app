package com.cargosetu.invoice.dto;

import com.cargosetu.lr.entity.LrParty;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** An invoice as the apps send and receive it. Totals, labels and status fields are filled by the server. */
@Data
public class InvoiceData {
    private Long invoiceId;
    private String uuid;

    /** Language (EN / HI) for messages to this document's customer; null when not set. Detail view only. */
    private String customerLanguage;
    private String docKind;
    /** Phase G4: true for a proforma invoice. */
    private Boolean proforma;
    /** On a tax invoice: the proforma it came from. */
    private String proformaUuid;
    private String proformaNo;
    /** On a converted proforma: the tax invoice made from it. */
    private String convertedInvoiceUuid;
    private String convertedInvoiceNo;
    private String docKindLabel;
    private String invoiceNo;
    /** Invoice number, or "Draft" before Issue. */
    private String displayNo;
    private LocalDate invoiceDate;
    private LocalDate dueDate;
    private String status;
    private String statusLabel;
    /** PAYMENT_STATUS code worked out from balance and due date: UNPAID, PARTLY_PAID, PAID, OVERDUE. */
    private String paymentStatus;
    private String paymentStatusLabel;
    private Long overdueDays;
    private Long branchId;

    private String sourceType;
    private Long quotationId;
    private String quotationUuid;
    private String quotationNo;
    private Long shiftingId;
    private List<String> lrUuids = new ArrayList<>();
    /** LRs on the invoice: uuid, lrNo, lrDate, fromCity, toCity, freightTotal. */
    private List<LrRef> lrs = new ArrayList<>();
    private Long customerId;
    private LrParty billTo = new LrParty();

    private String fromCity;
    private String fromStateCode;
    private String toCity;
    private String toStateCode;
    private BigDecimal declaredValue;
    private String gstPayer;

    private String placeOfSupply;
    private String placeOfSupplyName;
    private String taxMode;
    private Boolean reverseCharge;
    private String gstMode;
    private BigDecimal commonGstRate;
    private List<InvoiceLineData> lines = new ArrayList<>();
    private BigDecimal subtotal;
    private BigDecimal discountPercent;
    private BigDecimal discountAmount;
    private BigDecimal taxableTotal;
    private BigDecimal cgst;
    private BigDecimal sgst;
    private BigDecimal igst;
    private BigDecimal rcmTax;
    private BigDecimal roundOff;
    private BigDecimal grandTotal;
    private BigDecimal amountReceived;
    private BigDecimal amountCredited;
    private BigDecimal balanceDue;
    /** The customer's unused advance that Issue will apply. */
    private BigDecimal advanceAvailable;

    private String terms;
    private String notes;
    private Long templateId;

    private String irn;
    private String einvoiceStatus;

    private LocalDateTime issuedAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;
    private String cancelNote;
    private Boolean canCancel;

    /** Receipts that paid this invoice. */
    private List<PaymentRef> payments = new ArrayList<>();
    /** Warnings from Issue (credit limit, overdue invoices); Issue again with confirm=true to go ahead. */
    private List<String> warnings = new ArrayList<>();

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Data
    public static class LrRef {
        private Long lrId;
        private String uuid;
        private String lrNo;
        private LocalDate lrDate;
        private String fromCity;
        private String toCity;
        private BigDecimal freightTotal;
    }

    @Data
    public static class PaymentRef {
        private String uuid;
        private String receiptNo;
        private LocalDate receiptDate;
        private String mode;
        private String modeLabel;
        private String status;
        private BigDecimal amount;
    }
}
