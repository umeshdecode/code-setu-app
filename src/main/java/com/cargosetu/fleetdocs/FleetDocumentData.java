package com.cargosetu.fleetdocs;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class FleetDocumentData {
    private String uuid;
    private Long vehicleId;
    private String vehicleNo;
    private String docType;
    private String docTypeLabel;
    private String docNo;
    private String issuer;
    private LocalDate issuedOn;
    private LocalDate validTill;
    private BigDecimal amount;
    private String remarks;
    private boolean hasFile;
    private String fileType;
    /** FLEET_DOC_STATE code: EXPIRED, DUE_SOON, VALID, NO_EXPIRY, MISSING. */
    private String state;
    private String stateLabel;
    private String stateColor;
    private Long daysLeft;
    private LocalDateTime updatedAt;

    /** The expiry sheet: one row per vehicle paper (and driver licence), soonest first. */
    @Data
    public static class Sheet {
        private LocalDate asOn;
        private int withinDays;
        private int expired;
        private int dueSoon;
        private int missing;
        private int valid;
        private List<Row> rows = new ArrayList<>();
    }

    @Data
    public static class Row {
        /** VEHICLE or DRIVER. */
        private String kind;
        private Long vehicleId;
        private String vehicleNo;
        private Long driverId;
        private String driverName;
        private String docType;
        private String docTypeLabel;
        private String docNo;
        private String uuid;
        private LocalDate validTill;
        private Long daysLeft;
        private String state;
        private String stateLabel;
        private String stateColor;
        /** RECORD (a saved paper), VEHICLE (the date on the vehicle form) or DRIVER (licence on the driver form). */
        private String source;
    }
}
