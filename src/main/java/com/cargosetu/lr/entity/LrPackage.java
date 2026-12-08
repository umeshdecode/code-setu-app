package com.cargosetu.lr.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One row of goods on an LR: count, packing, said to contain, weights. */
@Entity
@Table(name = "tbl_lr_package")
@Getter
@Setter
@NoArgsConstructor
public class LrPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "package_id")
    private Long packageId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lr_id", nullable = false)
    private LorryReceipt lr;

    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "package_count")
    private Integer packageCount;
    /** PACKING_TYPE option code. */
    @Column(name = "packing_type", length = 30)
    private String packingType;
    /** "Said to contain". */
    @Column(name = "description", length = 300)
    private String description;
    @Column(name = "hsn_code", length = 10)
    private String hsnCode;
    @Column(name = "actual_weight")
    private BigDecimal actualWeight;
    @Column(name = "charged_weight")
    private BigDecimal chargedWeight;
}
