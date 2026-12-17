package com.cargosetu.leave;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** "I worked on a holiday / week off": approved, it adds 1 or 0.5 comp off day with an expiry. */
@Entity
@Table(name = "tblt_comp_off_request")
@Getter
@Setter
@NoArgsConstructor
public class CompOffRequest {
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
    @Column(name = "days")
    private Double days = 1d;
    @Column(name = "reason", length = 500)
    private String reason;
    /** LEAVE_REQUEST_STATUS option code (PENDING, APPROVED, REJECTED, CANCELLED). */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "expires_on")
    private LocalDate expiresOn;
    @Column(name = "decided_by")
    private Long decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_note", length = 500)
    private String decisionNote;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
}
