package com.cargosetu.invoice.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** A receipt as the apps send and receive it. */
@Data
public class PaymentData {
    private Long paymentId;
    private String uuid;

    /** Language (EN / HI) for messages to this document's customer; null when not set. Detail view only. */
    private String customerLanguage;
    private String receiptNo;
    private LocalDate receiptDate;
    private Long customerId;
    private String partyName;
    private BigDecimal amount;
    private BigDecimal tdsAmount;
    private String mode;
    private String modeLabel;
    private String referenceNo;
    private LocalDate chequeDate;
    private String bankName;
    private String status;
    private String statusLabel;
    private Long shiftingId;
    private Long quotationId;
    private String notes;
    /** When true and no allocations are sent, the money pays the customer's oldest open invoices. */
    private Boolean autoAllocate;
    private List<Allocation> allocations = new ArrayList<>();
    /** Left as an advance on the customer's account. */
    private BigDecimal unallocated;
    private LocalDateTime createdAt;

    @Data
    public static class Allocation {
        private String invoiceUuid;
        private String invoiceNo;
        private LocalDate invoiceDate;
        private BigDecimal amount;
    }
}
