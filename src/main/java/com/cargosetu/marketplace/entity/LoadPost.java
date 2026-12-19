package com.cargosetu.marketplace.entity;

import com.cargosetu.marketplace.enums.CapacityUnit;
import com.cargosetu.marketplace.enums.CargoType;
import com.cargosetu.marketplace.enums.PaymentTermType;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(name = "load_post", indexes = {
        @Index(name = "idx_load_post_origin_geo", columnList = "originLat,originLng"),
        @Index(name = "idx_load_post_pickup", columnList = "pickupFrom")
})
public class LoadPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne
    @JoinColumn(name = "listing_id")
    private MarketplaceListing listing;

    private String originCity;
    private String originAddress;
    private String originState;
    private String originPincode;
    private Double originLat;
    private Double originLng;

    private String destinationCity;
    private String destinationAddress;
    private String destinationState;
    private String destinationPincode;
    private Double destinationLat;
    private Double destinationLng;

    private LocalDateTime pickupFrom;
    private LocalDateTime pickupTo;
    private LocalDateTime deliveryFrom;
    private LocalDateTime deliveryTo;

    @Enumerated(EnumType.STRING)
    private CargoType cargoType;

    private String cargoDescription;

    private Double weight;

    @Enumerated(EnumType.STRING)
    private CapacityUnit weightUnit;

    private Double volume;

    private Integer packageCount;

    private String requiredTruckType;

    private Double requiredTruckLength;

    /** VEHICLE_BODY_TYPE option code (older posts may hold free text). */
    private String requiredBodyType;

    /** VEHICLE_LENGTH option code, e.g. L_19_22. */
    @Column(name = "required_length_code", length = 40)
    private String requiredLengthCode;

    /** A bid at the asking price books the load at once, without the shipper's approval. */
    @Column(name = "instant_book")
    private Boolean instantBook;

    /** False locks the asking price: carriers can only book at it, no higher or lower offers. */
    @Column(name = "price_negotiable")
    private Boolean priceNegotiable;

    private String priceType;

    private BigDecimal askingPrice;

    @Enumerated(EnumType.STRING)
    private PaymentTermType paymentTerms;

    private Integer advancePercentage;

    @Column(columnDefinition = "TEXT")
    private String specialInstructions;

    private BigDecimal declaredValue;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}
