package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One line of a goods declaration: room, item, quantity, declared value, condition. */
@Entity
@Table(name = "tbl_goods_declaration_item")
@Getter
@Setter
@NoArgsConstructor
public class GoodsDeclarationItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "room_name", length = 100)
    private String roomName;
    @Column(name = "item_name", length = 255)
    private String itemName;
    @Column(name = "quantity")
    private Integer quantity;
    @Column(name = "declared_value", precision = 14, scale = 2)
    private BigDecimal declaredValue;
    /** PACKING_CONDITION code or a label typed on the packing list. */
    @Column(name = "item_condition", length = 40)
    private String itemCondition;
    @Column(name = "remarks", length = 300)
    private String remarks;
}
