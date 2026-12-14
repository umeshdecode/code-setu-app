package com.cargosetu.lr.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** A deduction from the hire of a hired truck: TDS, commission, shortage, damage (option list HIRE_DEDUCTION). */
@Entity
@Table(name = "tbl_challan_deduction")
@Getter
@Setter
@NoArgsConstructor
public class ChallanDeduction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "deduction_id")
    private Long deductionId;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "deduction_type", length = 40)
    private String deductionType;
    @Column(name = "amount")
    private BigDecimal amount;
    @Column(name = "note", length = 300)
    private String note;
}
