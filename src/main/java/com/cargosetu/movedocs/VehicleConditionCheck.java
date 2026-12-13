package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;


/** One checklist row: item (VEHICLE_CHECKLIST_ITEM) and result (VEHICLE_CHECK_RESULT). */
@Entity
@Table(name = "tbl_vehicle_condition_check")
@Getter
@Setter
@NoArgsConstructor
public class VehicleConditionCheck {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "check_id")
    private Long id;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "item_code", length = 40)
    private String itemCode;
    @Column(name = "result", length = 20)
    private String result;
    @Column(name = "note", length = 300)
    private String note;
}
