package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** "I forgot to punch" request: the right in / out time for a day, approved by the manager. */
@Entity
@Table(name = "tblt_attendance_request")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Long requestId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;
    @Column(name = "in_time")
    private LocalTime inTime;
    @Column(name = "out_time")
    private LocalTime outTime;
    @Column(name = "reason", nullable = false, length = 500)
    private String reason;
    /** ATTENDANCE_REQUEST_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "decided_by")
    private Long decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_note", length = 500)
    private String decisionNote;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
}
