package com.cargosetu.claims;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "tbl_damage_claim_item")
@Getter
@Setter
@NoArgsConstructor
public class DamageClaimItem {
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
    @Column(name = "claimed_amount", precision = 14, scale = 2)
    private BigDecimal claimedAmount;
    @Column(name = "approved_amount", precision = 14, scale = 2)
    private BigDecimal approvedAmount;
    @Column(name = "note", length = 300)
    private String note;
}
