package com.cargosetu.lr.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** A freight or other charge on an LR. The amount is worked out by the server. */
@Entity
@Table(name = "tbl_lr_charge")
@Getter
@Setter
@NoArgsConstructor
public class LrCharge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "charge_id")
    private Long chargeId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lr_id", nullable = false)
    private LorryReceipt lr;

    @Column(name = "sort_order")
    private Integer sortOrder;
    /** LR_CHARGE option code. */
    @Column(name = "charge_code", length = 50)
    private String chargeCode;
    @Column(name = "description", length = 300)
    private String description;
    /** RATE_BASIS option code. */
    @Column(name = "rate_basis", length = 30)
    private String rateBasis;
    @Column(name = "quantity")
    private BigDecimal quantity;
    @Column(name = "rate")
    private BigDecimal rate;
    @Column(name = "amount")
    private BigDecimal amount;
}
