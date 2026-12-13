package com.cargosetu.movedocs;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Household goods declaration as the apps send and see it. */
@Data
public class GoodsDeclarationData {
    private String uuid;
    private String declarationNo;
    private Long shiftingId;
    private LocalDate declarationDate;
    private String customerName;
    private String customerPhone;
    private String fromCity;
    private String toCity;
    /** RISK_TYPE code: OWNER (default) or CARRIER. */
    private String riskType;
    private String riskTypeLabel;
    /** Sum of quantity × value per piece. */
    private BigDecimal totalValue;
    private Integer totalPieces;
    private String signedPlace;
    private LocalDateTime signedAt;
    private boolean signed;
    private String remarks;
    private String status;
    private String cancelNote;
    private List<Item> items = new ArrayList<>();
    private LocalDateTime createdAt;

    @Data
    public static class Item {
        private String roomName;
        private String itemName;
        private Integer quantity;
        /** Value of one piece. */
        private BigDecimal declaredValue;
        private BigDecimal amount;
        private String condition;
        private String conditionLabel;
        private String remarks;
    }
}
