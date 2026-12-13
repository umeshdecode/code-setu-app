package com.cargosetu.voucher;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A payment voucher as the apps send and get it. Number, labels and linked document numbers come from the server. */
@Data
public class VoucherData {
    private String uuid;
    private String voucherNo;
    private LocalDate voucherDate;
    /** VOUCHER_TYPE option code. */
    private String voucherType;
    private String voucherTypeLabel;
    private String paidTo;
    private String paidToPhone;
    private BigDecimal amount;
    /** PAYMENT_MODE option code. */
    private String paymentMode;
    private String paymentModeLabel;
    private String referenceNo;
    /** Optional links: the LR, challan, trip or shifting the money was spent on. */
    private String lrUuid;
    private String lrNo;
    private String challanUuid;
    private String challanNo;
    private Long tripId;
    private Long shiftingId;
    private String vehicleNo;
    private String narration;
    private String status;
    private String cancelNote;
    private LocalDateTime createdAt;
}
