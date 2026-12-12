package com.cargosetu.lr.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** Proof of delivery details sent with the photo and signature. */
@Data
public class PodData {
    private String receivedBy;
    private String receiverPhone;
    /** POD_CONDITION option code. */
    private String condition;
    private String remarks;
    /** When the goods were delivered; now if empty. */
    private LocalDateTime deliveredAt;
}
