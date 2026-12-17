package com.cargosetu.leave;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A leave application. Its days are in tblt_leave_day; the balance moves only through the ledger. */
@Entity
@Table(name = "tblt_leave_request")
@Getter
@Setter
@NoArgsConstructor
public class LeaveRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Long requestId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "leave_type_id", nullable = false)
    private Long leaveTypeId;
    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;
    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;
    /** LEAVE_DAY_PART option code; halves only for one-day requests. */
    @Column(name = "day_part", nullable = false, length = 20)
    private String dayPart;
    @Column(name = "days")
    private Double days = 0d;
    @Column(name = "paid_days")
    private Double paidDays = 0d;
    @Column(name = "unpaid_days")
    private Double unpaidDays = 0d;
    @Column(name = "reason", length = 500)
    private String reason;
    @Column(name = "document_key", length = 500)
    private String documentKey;
    /** LEAVE_REQUEST_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "decided_by")
    private Long decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_note", length = 500)
    private String decisionNote;
    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
