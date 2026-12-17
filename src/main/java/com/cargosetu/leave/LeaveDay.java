package com.cargosetu.leave;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/** One calendar day of a leave request: 1 or 0.5 of a day, and how much of it is paid. */
@Entity
@Table(name = "tblt_leave_day")
@Getter
@Setter
@NoArgsConstructor
public class LeaveDay {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "day_id")
    private Long dayId;
    @Column(name = "request_id", nullable = false)
    private Long requestId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "leave_date", nullable = false)
    private LocalDate leaveDate;
    @Column(name = "fraction")
    private Double fraction = 1d;
    @Column(name = "paid_fraction")
    private Double paidFraction = 0d;
}
