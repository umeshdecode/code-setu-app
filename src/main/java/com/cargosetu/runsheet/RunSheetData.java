package com.cargosetu.runsheet;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Run sheet as the apps send and see it. */
@Data
public class RunSheetData {
    private String uuid;
    private String runSheetNo;
    private LocalDate runDate;
    private Long vehicleId;
    private String vehicleNo;
    private Long driverId;
    private String driverName;
    private String driverPhone;
    private String area;
    private Integer startKm;
    private Integer endKm;
    private String remarks;
    private String status;
    private String cancelNote;
    private LocalDateTime closedAt;
    private LocalDateTime createdAt;
    /** On create: the LRs to deliver, in route order. */
    private List<String> lrUuids = new ArrayList<>();
    private List<Stop> stops = new ArrayList<>();
    private int totalPackages;
    private BigDecimal totalToCollect;
    private BigDecimal totalCollected;
    private int delivered;
    private int pending;

    @Data
    public static class Stop {
        private Long stopId;
        private String lrUuid;
        private String lrNo;
        private String consigneeName;
        private String consigneePhone;
        private String address;
        private Integer packages;
        private BigDecimal weight;
        private BigDecimal toCollect;
        private String result;
        private String resultLabel;
        private String resultColor;
        private BigDecimal collected;
        private String receivedBy;
        private String note;
        private LocalDateTime reportedAt;
    }

    /** One stop's report from the driver or office. */
    @Data
    public static class StopReport {
        private Long stopId;
        private String result;
        private BigDecimal collected;
        private String receivedBy;
        private String note;
    }

    /** Body of POST /run-sheet/{uuid}/close. */
    @Data
    public static class CloseRequest {
        private Integer endKm;
        /** Also record delivery (POD) on LRs whose stop was delivered. Default true. */
        private Boolean markLrsDelivered;
    }

    /** An LR that can go on a run sheet. */
    @Data
    public static class Candidate {
        private String lrUuid;
        private String lrNo;
        private LocalDate lrDate;
        private String status;
        private String consigneeName;
        private String toCity;
        private String address;
        private Integer packages;
        private BigDecimal toCollect;
        private String vehicleNo;
    }
}
