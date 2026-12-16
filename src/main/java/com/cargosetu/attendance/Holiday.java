package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A day off on the company calendar, for the whole company or some branches. */
@Entity
@Table(name = "tblm_holiday")
@Getter
@Setter
@NoArgsConstructor
public class Holiday {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "holiday_id")
    private Long holidayId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "holiday_date", nullable = false)
    private LocalDate holidayDate;
    @Column(name = "name", nullable = false, length = 150)
    private String name;
    /** HOLIDAY_TYPE option code. */
    @Column(name = "holiday_type", nullable = false, length = 20)
    private String holidayType;
    /** Comma separated branch ids; empty = every branch. */
    @Column(name = "branch_ids", length = 500)
    private String branchIds;
    @Column(name = "is_deleted")
    private Boolean isDeleted = false;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
