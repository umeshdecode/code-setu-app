package com.cargosetu.lr.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A truck hire challan (lorry hire / dispatch memo): the LRs loaded on one vehicle, and for a
 * hired truck what is owed to its owner. Status: DRAFT, DISPATCHED, ARRIVED.
 */
@Entity
@Table(name = "tbl_challan")
@Getter
@Setter
@NoArgsConstructor
public class Challan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "challan_id")
    private Long challanId;

    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "challan_no", length = 50)
    private String challanNo;
    @Column(name = "challan_date")
    private LocalDate challanDate;
    /** CHALLAN_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /** VEHICLE_SOURCE option code: OWN or HIRED. */
    @Column(name = "vehicle_source", length = 20)
    private String vehicleSource;
    @Column(name = "vehicle_id")
    private Long vehicleId;
    @Column(name = "vehicle_no", length = 20)
    private String vehicleNo;
    @Column(name = "owner_name", length = 150)
    private String ownerName;
    @Column(name = "owner_phone", length = 20)
    private String ownerPhone;
    @Column(name = "owner_pan", length = 10)
    private String ownerPan;
    @Column(name = "driver_id")
    private Long driverId;
    @Column(name = "driver_name", length = 150)
    private String driverName;
    @Column(name = "driver_phone", length = 20)
    private String driverPhone;
    @Column(name = "driver_license_no", length = 30)
    private String driverLicenseNo;
    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "to_city", length = 100)
    private String toCity;

    @Column(name = "hire_amount")
    private BigDecimal hireAmount;
    @Column(name = "advance_amount")
    private BigDecimal advanceAmount;
    @Column(name = "balance_amount")
    private BigDecimal balanceAmount;
    @Column(name = "remarks", length = 1000)
    private String remarks;
    @Column(name = "company_snapshot", columnDefinition = "TEXT")
    private String companySnapshot;

    @Column(name = "dispatched_at")
    private LocalDateTime dispatchedAt;
    @Column(name = "arrived_at")
    private LocalDateTime arrivedAt;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "is_delete")
    private Boolean isDelete = false;

    /** G4b: broker who arranged a hired truck (when not the owner). */
    @Column(name = "broker_name", length = 150)
    private String brokerName;
    @Column(name = "broker_phone", length = 20)
    private String brokerPhone;
    /** G4b trip sheet: odometer at start and end, diesel filled. */
    @Column(name = "start_km")
    private Integer startKm;
    @Column(name = "end_km")
    private Integer endKm;
    @Column(name = "diesel_litres")
    private BigDecimal dieselLitres;
    /** G4b: when the hire of a hired truck was fully settled. */
    @Column(name = "settled_at")
    private LocalDateTime settledAt;
    @Column(name = "settlement_note", length = 500)
    private String settlementNote;

    /** G4b: deductions from the lorry hire (HIRE_DEDUCTION), in order. */
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "challan_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<ChallanDeduction> deductions = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tbl_challan_lr", joinColumns = @JoinColumn(name = "challan_id"))
    @Column(name = "lr_id")
    private Set<Long> lrIds = new LinkedHashSet<>();
}
