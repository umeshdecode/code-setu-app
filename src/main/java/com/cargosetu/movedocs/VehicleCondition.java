package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Vehicle condition report (Phase G4c) for a car or bike being moved: checklist, damage marks on a
 * diagram, odometer, fuel, photos and the signatures of the customer and our staff.
 */
@Entity
@Table(name = "tbl_vehicle_condition")
@Getter
@Setter
@NoArgsConstructor
public class VehicleCondition {
    public static final String ACTIVE = "ACTIVE";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "report_id")
    private Long reportId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "lr_id")
    private Long lrId;
    @Column(name = "report_no", length = 30)
    private String reportNo;
    @Column(name = "inspected_at")
    private LocalDateTime inspectedAt;
    /** VEHICLE_REPORT_STAGE code. */
    @Column(name = "stage", length = 20)
    private String stage;
    /** MOVED_VEHICLE_TYPE code. */
    @Column(name = "vehicle_type", length = 20)
    private String vehicleType;
    @Column(name = "make_model", length = 120)
    private String makeModel;
    @Column(name = "registration_no", length = 20)
    private String registrationNo;
    @Column(name = "colour", length = 40)
    private String colour;
    @Column(name = "chassis_no", length = 40)
    private String chassisNo;
    @Column(name = "odometer_km")
    private Integer odometerKm;
    /** FUEL_LEVEL code. */
    @Column(name = "fuel_level", length = 20)
    private String fuelLevel;
    @Column(name = "keys_count")
    private Integer keysCount;
    @Column(name = "place", length = 150)
    private String place;
    @Column(name = "remarks", length = 1000)
    private String remarks;
    @Column(name = "customer_name", length = 150)
    private String customerName;
    @Column(name = "customer_phone", length = 20)
    private String customerPhone;
    @Column(name = "customer_signature_key", length = 500)
    private String customerSignatureKey;
    @Column(name = "staff_name", length = 150)
    private String staffName;
    @Column(name = "staff_signature_key", length = 500)
    private String staffSignatureKey;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "report_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<VehicleConditionCheck> checks = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "report_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<VehicleConditionMark> marks = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "report_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<VehicleConditionPhoto> photos = new ArrayList<>();
}
