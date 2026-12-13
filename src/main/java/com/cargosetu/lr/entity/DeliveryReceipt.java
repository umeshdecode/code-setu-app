package com.cargosetu.lr.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Delivery receipt (Phase G4): the consignee's signed receipt for an LR, with shortage or damage
 * noted per item (DAMAGE_TYPE). Making one also records the LR's proof of delivery.
 */
@Entity
@Table(name = "tbl_delivery_receipt")
@Getter
@Setter
@NoArgsConstructor
public class DeliveryReceipt {
    public static final String ACTIVE = "ACTIVE";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "receipt_id")
    private Long receiptId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "lr_id", nullable = false)
    private Long lrId;
    @Column(name = "receipt_no", length = 30)
    private String receiptNo;
    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;
    @Column(name = "received_by", length = 150)
    private String receivedBy;
    @Column(name = "receiver_phone", length = 20)
    private String receiverPhone;
    /** POD_CONDITION option code. */
    @Column(name = "pod_condition", length = 30)
    private String podCondition;
    @Column(name = "remarks", length = 1000)
    private String remarks;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "receipt_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<DeliveryReceiptItem> items = new ArrayList<>();
}
