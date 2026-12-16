package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** Working hours: start / end (end before start = night shift), grace, half and full day minutes, week offs. */
@Entity
@Table(name = "tblm_shift")
@Getter
@Setter
@NoArgsConstructor
public class Shift {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "shift_id")
    private Long shiftId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "name", nullable = false, length = 100)
    private String name;
    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;
    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;
    @Column(name = "grace_minutes")
    private Integer graceMinutes = 15;
    @Column(name = "half_day_minutes")
    private Integer halfDayMinutes = 240;
    @Column(name = "full_day_minutes")
    private Integer fullDayMinutes = 480;
    /** Comma separated WEEK_DAY codes, e.g. "SUN" or "SAT,SUN". */
    @Column(name = "week_offs", length = 40)
    private String weekOffs;
    @Column(name = "is_default")
    private Boolean isDefault = false;
    @Column(name = "is_active")
    private Boolean isActive = true;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
