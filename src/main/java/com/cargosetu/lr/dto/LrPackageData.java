package com.cargosetu.lr.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class LrPackageData {
    private Long packageId;
    private Integer packageCount;
    private String packingType;
    private String packingTypeLabel;
    private String description;
    private String hsnCode;
    private BigDecimal actualWeight;
    private BigDecimal chargedWeight;
}
