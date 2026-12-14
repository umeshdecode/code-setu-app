package com.cargosetu.runsheet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Delivery run sheet (Phase G6): many LRs loaded on one vehicle for local delivery. The driver takes
 * the printed sheet, and each stop gets a result (RUN_SHEET_RESULT) and the cash collected.
 */
@Entity
@Table(name = "tbl_run_sheet")
@Getter
@Setter
@NoArgsConstructor
public class RunSheet {
    public static final String OPEN = "OPEN";
    public static final String CLOSED = "CLOSED";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "run_sheet_id")
    private Long runSheetId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "run_sheet_no", length = 30)
    private String runSheetNo;
    @Column(name = "run_date")
    private LocalDate runDate;
    @Column(name = "vehicle_id")
    private Long vehicleId;
    @Column(name = "vehicle_no", length = 20)
    private String vehicleNo;
    @Column(name = "driver_id")
    private Long driverId;
    @Column(name = "driver_name", length = 150)
    private String driverName;
    @Column(name = "driver_phone", length = 20)
    private String driverPhone;
    @Column(name = "area", length = 150)
    private String area;
    @Column(name = "start_km")
    private Integer startKm;
    @Column(name = "end_km")
    private Integer endKm;
    @Column(name = "remarks", length = 1000)
    private String remarks;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "run_sheet_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<RunSheetStop> stops = new ArrayList<>();
}
