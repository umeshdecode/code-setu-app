package com.cargosetu.quotation.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A quotation as the apps see it. On create/update the app sends the editable fields;
 * the server returns everything, with totals and tax worked out.
 */
@Data
public class QuotationData {
    private String uuid;

    /** Language (EN / HI) for messages to this document's customer; null when not set. Detail view only. */
    private String customerLanguage;
    private String quotationNo;
    /** Number to show: the quotation number, or "Draft". */
    private String displayNo;
    private Integer revisionNo;
    private String quoteType;
    private Long customerId;
    private String customerName;
    private String customerCode;
    private String customerMobile;
    private String customerGstin;
    private Long shiftingId;
    private String status;
    private Boolean editable;
    private LocalDate quoteDate;
    private LocalDate validTill;

    private String fromCity;
    private String fromAddress;
    private String fromStateCode;
    private String fromPincode;
    private String toCity;
    private String toAddress;
    private String toStateCode;
    private String toPincode;
    private LocalDate moveDate;

    private String vehicleType;
    private String material;
    private BigDecimal weightKg;
    private BigDecimal declaredValue;

    private Integer itemCount;
    private Integer roomCount;
    private BigDecimal totalCft;
    private String suggestedTruck;
    private String suggestedTruckLabel;
    private Integer truckTrips;

    private String lrPaymentTerm;
    private String placeOfSupply;
    private String placeOfSupplyName;
    private String taxMode;
    private String gstMode;
    private BigDecimal commonGstRate;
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
    private BigDecimal advanceAmount;
    private String terms;
    private String notes;
    private Long templateId;

    private LocalDateTime sentAt;
    private LocalDateTime acceptedAt;
    private LocalDateTime rejectedAt;
    private String rejectReason;
    private String rejectNote;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private List<QuotationLineData> lines = new ArrayList<>();
    /** Every revision in this quotation's chain, oldest first (detail view only). */
    private List<RevisionSummary> revisions;

    @Data
    public static class RevisionSummary {
        private String uuid;
        private String displayNo;
        private Integer revisionNo;
        private String status;
        private BigDecimal grandTotal;
        private LocalDateTime createdAt;
    }
}
