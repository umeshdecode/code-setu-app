package com.cargosetu.marketplace.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Every rupee of a freight amount, worked out by the server so the app, the booking and later
 * documents all show the same numbers. Amounts are whole rupees.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PriceBreakupResponse {
    private BigDecimal freight;
    private String paymentTerms;
    private Integer advancePercent;
    private BigDecimal advanceAmount;
    /** Advance is due within this many hours of loading (0 = no advance). */
    private Integer advanceDueHours;
    private BigDecimal balanceAmount;
    /** Balance is due within this many hours of the POD upload. */
    private Integer balanceDueHours;
    private BigDecimal platformFee;
    /** TRANSPORTER or SHIPPER. */
    private String platformFeePayer;
    /** What the transporter keeps: freight minus the fee when the transporter pays it. */
    private BigDecimal transporterReceives;
    /** What the shipper pays in all: freight plus the fee when the shipper pays it. */
    private BigDecimal shipperPays;

    // Bid bar settings, filled when a listing is given.
    private BigDecimal askingPrice;
    private Boolean instantBook;
    /** False when the poster fixed the price: the bid bar has no -/+ and only books at the asking price. */
    private Boolean priceNegotiable;
    private Integer bidStep;
    private BigDecimal minBid;
    private BigDecimal maxBid;
}
