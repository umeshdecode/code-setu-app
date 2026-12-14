package com.cargosetu.claims;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class DamageClaimData {
    private String uuid;
    private String claimNo;
    private LocalDate claimDate;
    /** One of these: the LR or the move the claim is about. */
    private String lrUuid;
    private String lrNo;
    private Long shiftingId;
    /** Optional: the transit insurance certificate that covers the goods. */
    private String insuranceUuid;
    private String insuranceNo;
    private String claimantName;
    private String claimantPhone;
    private String claimantAddress;
    private LocalDate incidentDate;
    private String incidentPlace;
    private String description;
    private List<Item> items = new ArrayList<>();
    private BigDecimal claimedTotal;
    private BigDecimal approvedTotal;
    private BigDecimal settledAmount;
    private String settlementMode;
    private String settlementModeLabel;
    private String settlementRef;
    private LocalDate settledOn;
    private String settlementNote;
    private String voucherUuid;
    private String voucherNo;
    private String rejectReason;
    private String status;
    private String statusLabel;
    private String cancelNote;
    private LocalDateTime createdAt;

    @Data
    public static class Item {
        private String description;
        private String damageType;
        private String damageTypeLabel;
        private Integer quantity;
        private BigDecimal claimedAmount;
        private BigDecimal approvedAmount;
        private String note;
    }

    /** Body of POST /damage-claim/{uuid}/settle. */
    @Data
    public static class Settlement {
        /** Approved amount per item, in the claim's item order. Missing ones keep the claimed amount. */
        private List<BigDecimal> approvedAmounts = new ArrayList<>();
        /** Paid now; defaults to the approved total. */
        private BigDecimal settledAmount;
        private String paymentMode;
        private String referenceNo;
        private LocalDate settledOn;
        private String note;
        /** Also write a CLAIM_SETTLEMENT payment voucher. Default true. */
        private Boolean createVoucher;
    }
}
