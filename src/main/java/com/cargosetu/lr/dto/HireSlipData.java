package com.cargosetu.lr.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Broker / lorry hire slip of a hired-truck challan: hire, advance, deductions, payments made and the
 * balance still payable. Payments are BROKER_PAYMENT vouchers on the challan.
 */
@Data
public class HireSlipData {
    private String challanUuid;
    private String challanNo;
    private LocalDate challanDate;
    private String vehicleNo;
    private String ownerName;
    private String ownerPhone;
    private String ownerPan;
    private String brokerName;
    private String brokerPhone;
    private String driverName;
    private String driverPhone;
    private String fromCity;
    private String toCity;
    private int lrCount;
    private Integer totalPackages;
    private BigDecimal totalWeight;
    private BigDecimal hireAmount;
    private BigDecimal advanceAmount;
    private List<Deduction> deductions = new ArrayList<>();
    private BigDecimal totalDeductions;
    private List<Payment> payments = new ArrayList<>();
    private BigDecimal totalPaid;
    /** hire − advance − deductions − payments. */
    private BigDecimal balancePayable;
    private boolean settled;
    private LocalDateTime settledAt;
    private String settlementNote;

    @Data
    public static class Deduction {
        /** HIRE_DEDUCTION option code. */
        private String type;
        private String typeLabel;
        private BigDecimal amount;
        private String note;
    }

    @Data
    public static class Payment {
        private String voucherUuid;
        private String voucherNo;
        private LocalDate date;
        private BigDecimal amount;
        private String modeLabel;
        private String referenceNo;
    }

    /** What the app sends to pay the broker / owner. Amount defaults to the whole balance. */
    @Data
    public static class SettleRequest {
        private BigDecimal amount;
        private String paymentMode;
        private String referenceNo;
        private LocalDate date;
        private String note;
    }
}
