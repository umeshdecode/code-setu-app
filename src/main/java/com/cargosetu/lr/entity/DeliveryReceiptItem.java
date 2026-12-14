package com.cargosetu.lr.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One item with a shortage or damage on a delivery receipt. */
@Entity
@Table(name = "tbl_delivery_receipt_item")
@Getter
@Setter
@NoArgsConstructor
public class DeliveryReceiptItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "description", length = 255)
    private String description;
    /** DAMAGE_TYPE option code. */
    @Column(name = "damage_type", length = 30)
    private String damageType;
    @Column(name = "quantity")
    private Integer quantity;
    @Column(name = "remark", length = 500)
    private String remark;
}
