package com.cargosetu.lr.dto;

import com.cargosetu.lr.entity.LrParty;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** An LR as the apps send and receive it. Totals, labels and status fields are filled by the server. */
@Data
public class LrData {
    private Long lrId;
    private String uuid;

    /** Language (EN / HI) for messages to this document's customer; null when not set. Detail view only. */
    private String customerLanguage;
    private String lrNo;
    /** LR number, or "Draft" before booking. */
    private String displayNo;
    private LocalDate lrDate;
    private String status;
    private String statusLabel;
    private Long branchId;

    private Long quotationId;
    private String quotationUuid;
    private String quotationNo;
    private Long shiftingId;
    private Long tripId;
    private Long challanId;
    private String challanUuid;
    private String challanNo;
    private Long customerId;

    private LrParty consignor = new LrParty();
    private LrParty consignee = new LrParty();
    private String billingParty;
    private LrParty billing = new LrParty();
    /** Name of whoever pays (consignor, consignee or billing party). */
    private String payerName;

    private String fromCity;
    private String fromStateCode;
    private String toCity;
    private String toStateCode;

    private Long vehicleId;
    private String vehicleNo;
    private Long driverId;
    private String driverName;
    private String driverPhone;
    private String driverLicenseNo;
    /** Free days after arrival before demurrage starts; demurragePerDay in rupees per day. */
    private Integer demurrageFreeDays;
    private BigDecimal demurragePerDay;

    private String goodsInvoiceNo;
    private LocalDate goodsInvoiceDate;
    private BigDecimal goodsValue;
    private String ewayBillNo;
    private LocalDate ewayBillValidTill;
    private BigDecimal declaredValue;

    private String paymentTerm;
    private String paymentTermLabel;
    private String gstPayer;
    private String riskType;
    private String insuranceCompany;
    private String insurancePolicyNo;
    private BigDecimal insuranceAmount;

    private List<LrPackageData> packages = new ArrayList<>();
    private List<LrChargeData> charges = new ArrayList<>();
    private Integer totalPackages;
    private BigDecimal totalActualWeight;
    private BigDecimal totalChargedWeight;
    private BigDecimal freightTotal;
    private BigDecimal advanceReceived;
    /** Freight still to collect: total minus advance. */
    private BigDecimal balanceDue;
    private String remarks;
    private String terms;
    private Long templateId;

    private LocalDateTime bookedAt;
    private LocalDateTime dispatchedAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;
    private String cancelNote;

    private String podReceivedBy;
    private String podReceiverPhone;
    private String podCondition;
    private String podConditionLabel;
    private String podRemarks;
    private Boolean hasPodPhoto;
    private Boolean hasPodSignature;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
