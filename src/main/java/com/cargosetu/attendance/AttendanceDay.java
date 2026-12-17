package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Worked-out result of one staff member's day, written when they punch or are marked. Days with no
 * row are worked out when read (holiday, week off, absent) and never written by a read.
 */
@Entity
@Table(name = "tblt_attendance_day")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceDay {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "day_id")
    private Long dayId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;
    /** ATTENDANCE_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "shift_id")
    private Long shiftId;
    @Column(name = "first_in")
    private LocalDateTime firstIn;
    @Column(name = "last_out")
    private LocalDateTime lastOut;
    /** Punched in and not out yet. */
    @Column(name = "open_in")
    private Boolean openIn = false;
    @Column(name = "worked_minutes")
    private Integer workedMinutes = 0;
    @Column(name = "late_minutes")
    private Integer lateMinutes = 0;
    @Column(name = "early_minutes")
    private Integer earlyMinutes = 0;
    /** The system closed the day because they forgot to punch out. */
    @Column(name = "missed_out")
    private Boolean missedOut = false;
    @Column(name = "outside_site")
    private Boolean outsideSite = false;
    /** Worked on a week off or holiday (comp off comes in S3). */
    @Column(name = "worked_on_off_day")
    private Boolean workedOnOffDay = false;
    /** Marked by a supervisor instead of punched. */
    @Column(name = "manual")
    private Boolean manual = false;
    @Column(name = "marked_by")
    private Long markedBy;
    @Column(name = "note", length = 500)
    private String note;
    /** Reserved for payroll: a locked day is not changed any more. */
    @Column(name = "locked")
    private Boolean locked = false;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
