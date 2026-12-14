package com.cargosetu.claims;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class TransitInsuranceData {
    private String uuid;
    private String certificateNo;
    private Long shiftingId;
    private LocalDate issueDate;
    private String insurerName;
    private String policyNo;
    private String coverType;
    private String coverTypeLabel;
    private String insuredName;
    private String insuredPhone;
    private String insuredAddress;
    private String fromCity;
    private String toCity;
    private LocalDate transitStart;
    private LocalDate validTill;
    private String vehicleNo;
    private String goodsDescription;
    private Integer packages;
    private BigDecimal declaredValue;
    /** Where the declared value came from: GOODS_DECLARATION, QUOTATION, PACKING_LIST or null (typed). */
    private String valueSource;
    private BigDecimal premiumRate;
    private BigDecimal premium;
    private BigDecimal gstRate;
    private BigDecimal gstAmount;
    private BigDecimal totalPremium;
    private String remarks;
    private String status;
    private String cancelNote;
    private LocalDateTime createdAt;
}
