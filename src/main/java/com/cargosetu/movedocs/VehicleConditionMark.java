package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** A damage mark on the vehicle diagram; x and y run from 0 to 1 across the drawing. */
@Entity
@Table(name = "tbl_vehicle_condition_mark")
@Getter
@Setter
@NoArgsConstructor
public class VehicleConditionMark {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "mark_id")
    private Long id;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "pos_x", precision = 6, scale = 4)
    private BigDecimal posX;
    @Column(name = "pos_y", precision = 6, scale = 4)
    private BigDecimal posY;
    /** VEHICLE_DAMAGE_TYPE code. */
    @Column(name = "damage_type", length = 30)
    private String damageType;
    @Column(name = "note", length = 300)
    private String note;
}
