package com.cargosetu.lr.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** A truck hire challan as the apps send and receive it. */
@Data
public class ChallanData {
    private Long challanId;
    private String uuid;
    private String challanNo;
    private String displayNo;
    private LocalDate challanDate;
    private String status;
    private String statusLabel;

    private String vehicleSource;
    private Long vehicleId;
    private String vehicleNo;
    private String ownerName;
    private String ownerPhone;
    private String ownerPan;
    private String brokerName;
    private String brokerPhone;
    /** True once the hire of a hired truck is fully settled. */
    private boolean settled;
    private Long driverId;
    private String driverName;
    private String driverPhone;
    private String driverLicenseNo;
    private String fromCity;
    private String toCity;

    private BigDecimal hireAmount;
    private BigDecimal advanceAmount;
    private BigDecimal balanceAmount;
    private String remarks;

    /** LRs to put on the challan (sent by the apps). */
    private List<String> lrUuids = new ArrayList<>();
    /** LRs on the challan (filled by the server). */
    private List<LrData> lrs = new ArrayList<>();
    private Integer totalPackages;
    private BigDecimal totalWeight;

    private LocalDateTime dispatchedAt;
    private LocalDateTime arrivedAt;
    private LocalDateTime createdAt;
}
