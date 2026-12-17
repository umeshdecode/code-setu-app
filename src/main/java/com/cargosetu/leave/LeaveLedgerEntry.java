package com.cargosetu.leave;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One movement of a leave balance (taken, returned, HR change, comp off earned). Rows are only
 * ever added; ref_key is unique per staff and type so a retried action never counts twice.
 * Monthly / yearly / days-worked credits and carry forward are worked out on read, not stored.
 */
@Entity
@Table(name = "tblt_leave_ledger")
@Getter
@Setter
@NoArgsConstructor
public class LeaveLedgerEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "entry_id")
    private Long entryId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "leave_type_id", nullable = false)
    private Long leaveTypeId;
    @Column(name = "leave_year", nullable = false)
    private Integer leaveYear;
    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;
    /** LEAVE_LEDGER_KIND option code. */
    @Column(name = "kind", nullable = false, length = 20)
    private String kind;
    /** Signed: credits are positive, leave taken is negative. */
    @Column(name = "days", nullable = false)
    private Double days;
    @Column(name = "ref_key", nullable = false, length = 80)
    private String refKey;
    @Column(name = "expires_on")
    private LocalDate expiresOn;
    @Column(name = "note", length = 500)
    private String note;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
}
