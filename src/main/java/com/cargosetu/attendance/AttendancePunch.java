package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One punch. Never edited: a correction marks the old punches superseded and adds CORRECTION punches,
 * so the history stays. punch_type IN / OUT, or MARK for a supervisor marking (audit only).
 */
@Entity
@Table(name = "tblt_attendance_punch")
@Getter
@Setter
@NoArgsConstructor
public class AttendancePunch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "punch_id")
    private Long punchId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;
    @Column(name = "punch_type", nullable = false, length = 10)
    private String punchType;
    /** When it happened (India time); the device time for offline punches. */
    @Column(name = "punch_time", nullable = false)
    private LocalDateTime punchTime;
    /** When the server got it. */
    @Column(name = "server_time")
    private LocalDateTime serverTime;
    @Column(name = "latitude")
    private Double latitude;
    @Column(name = "longitude")
    private Double longitude;
    @Column(name = "accuracy_m")
    private Double accuracyM;
    @Column(name = "address", length = 500)
    private String address;
    @Column(name = "selfie_key", length = 500)
    private String selfieKey;
    /** PUNCH_SOURCE option code. */
    @Column(name = "source", nullable = false, length = 20)
    private String source;
    @Column(name = "offline")
    private Boolean offline = false;
    /** The phone said the location was faked. */
    @Column(name = "mocked")
    private Boolean mocked = false;
    @Column(name = "site_id")
    private Long siteId;
    @Column(name = "outside_site")
    private Boolean outsideSite = false;
    @Column(name = "superseded")
    private Boolean superseded = false;
    /** Id the app gives each punch so a retried upload is saved once. */
    @Column(name = "client_id", length = 64)
    private String clientId;
    @Column(name = "note", length = 500)
    private String note;
    @Column(name = "created_by")
    private Long createdBy;
}
