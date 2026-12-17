package com.cargosetu.leave;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A company's leave type and its policy (quota, accrual, carry forward, who may take it). */
@Entity
@Table(name = "tblm_leave_type")
@Getter
@Setter
@NoArgsConstructor
public class LeaveType {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "leave_type_id")
    private Long leaveTypeId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    /** LEAVE_TYPE_DEFAULT code for seeded types, CUSTOM_n for types a company adds. */
    @Column(name = "code", nullable = false, length = 40)
    private String code;
    @Column(name = "name", nullable = false, length = 100)
    private String name;
    @Column(name = "short_name", length = 10)
    private String shortName;
    @Column(name = "paid")
    private Boolean paid = true;
    /** No balance kept: any number of days (unpaid leave). */
    @Column(name = "unlimited")
    private Boolean unlimited = false;
    /** Balance comes only from approved comp off requests, each valid for validityDays. */
    @Column(name = "comp_off")
    private Boolean compOff = false;
    /** LEAVE_ACCRUAL option code. */
    @Column(name = "accrual", nullable = false, length = 20)
    private String accrual;
    @Column(name = "quota_per_year")
    private Double quotaPerYear = 0d;
    @Column(name = "days_worked_per_leave")
    private Integer daysWorkedPerLeave;
    @Column(name = "carry_forward_max")
    private Double carryForwardMax = 0d;
    @Column(name = "encashable")
    private Boolean encashable = false;
    @Column(name = "half_day_allowed")
    private Boolean halfDayAllowed = true;
    /** A document is needed when a request is longer than this many days. */
    @Column(name = "doc_after_days")
    private Integer docAfterDays;
    /** GENDER option code, or null for everyone. */
    @Column(name = "gender", length = 10)
    private String gender;
    /** Comma separated EMPLOYMENT_TYPE codes, or null for everyone. */
    @Column(name = "employment_types", length = 200)
    private String employmentTypes;
    /** Holidays and week offs inside the leave count as leave days. */
    @Column(name = "count_off_days")
    private Boolean countOffDays = false;
    @Column(name = "validity_days")
    private Integer validityDays;
    @Column(name = "color", length = 10)
    private String color;
    @Column(name = "sort_order")
    private Integer sortOrder = 0;
    @Column(name = "is_active")
    private Boolean isActive = true;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
