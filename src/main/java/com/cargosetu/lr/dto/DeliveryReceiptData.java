package com.cargosetu.lr.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** A delivery receipt as the apps send and get it. Labels, number and LR fields are filled by the server. */
@Data
public class DeliveryReceiptData {
    private String uuid;

    /** Language (EN / HI) for messages to this document's customer; null when not set. Detail view only. */
    private String customerLanguage;
    private String receiptNo;
    private String lrUuid;
    private String lrNo;
    private LocalDateTime deliveredAt;
    private String receivedBy;
    private String receiverPhone;
    /** POD_CONDITION option code. */
    private String condition;
    private String conditionLabel;
    private String remarks;
    private String status;
    private List<Item> items = new ArrayList<>();
    private LocalDateTime createdAt;

    @Data
    public static class Item {
        private String description;
        /** DAMAGE_TYPE option code. */
        private String damageType;
        private String damageTypeLabel;
        private Integer quantity;
        private String remark;
    }
}
