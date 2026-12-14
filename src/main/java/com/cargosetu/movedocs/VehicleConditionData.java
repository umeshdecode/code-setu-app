package com.cargosetu.movedocs;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Vehicle condition report as the apps send and see it. */
@Data
public class VehicleConditionData {
    private String uuid;
    private String reportNo;
    private Long shiftingId;
    /** Set to link the report to an LR (car carried on an LR). */
    private String lrUuid;
    private String lrNo;
    private LocalDateTime inspectedAt;
    private String stage;
    private String stageLabel;
    private String vehicleType;
    private String vehicleTypeLabel;
    /** CAR or BIKE: which drawing the marks are on (MOVED_VEHICLE_TYPE meta diagram). */
    private String diagram;
    private String makeModel;
    private String registrationNo;
    private String colour;
    private String chassisNo;
    private Integer odometerKm;
    private String fuelLevel;
    private String fuelLevelLabel;
    private Integer keysCount;
    private String place;
    private String remarks;
    private String customerName;
    private String customerPhone;
    private boolean customerSigned;
    private String staffName;
    private boolean staffSigned;
    private String status;
    private String cancelNote;
    private List<Check> checks = new ArrayList<>();
    private List<Mark> marks = new ArrayList<>();
    /** Number of photos; fetch each with GET /vehicle-condition/{uuid}/photo/{index}. */
    private int photoCount;
    private List<String> photoCaptions = new ArrayList<>();
    private LocalDateTime createdAt;

    @Data
    public static class Check {
        /** VEHICLE_CHECKLIST_ITEM code. */
        private String item;
        private String itemLabel;
        /** VEHICLE_CHECK_RESULT code. */
        private String result;
        private String resultLabel;
        private String note;
    }

    @Data
    public static class Mark {
        /** 0..1 across the drawing. */
        private BigDecimal x;
        /** 0..1 down the drawing. */
        private BigDecimal y;
        /** VEHICLE_DAMAGE_TYPE code. */
        private String damageType;
        private String damageTypeLabel;
        private String note;
    }
}
