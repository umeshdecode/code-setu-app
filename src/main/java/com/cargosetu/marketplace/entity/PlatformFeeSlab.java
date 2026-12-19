package com.cargosetu.marketplace.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One platform fee slab: freight from {@code minFreight} (inclusive) up to {@code maxFreight}
 * (exclusive, null = no upper limit). {@code feeType} FLAT charges {@code feeValue} rupees,
 * PERCENT charges {@code feeValue}% of the freight, kept between {@code minFee} and {@code maxFee}.
 * Rows are edited in the database (tblm_mkt_platform_fee); no code change is needed.
 */
@Entity
@Table(name = "tblm_mkt_platform_fee")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlatformFeeSlab {
    public static final String FLAT = "FLAT";
    public static final String PERCENT = "PERCENT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ALL, LOAD_POST or TRUCK_POST. */
    @Column(name = "listing_type")
    @Builder.Default
    private String listingType = "ALL";

    @Column(name = "min_freight")
    private BigDecimal minFreight;

    @Column(name = "max_freight")
    private BigDecimal maxFreight;

    @Column(name = "fee_type")
    private String feeType;

    @Column(name = "fee_value")
    private BigDecimal feeValue;

    @Column(name = "min_fee")
    private BigDecimal minFee;

    @Column(name = "max_fee")
    private BigDecimal maxFee;

    /** TRANSPORTER or SHIPPER. */
    @Builder.Default
    private String payer = "TRANSPORTER";

    @Column(name = "is_active")
    @Builder.Default
    private Boolean active = true;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}
