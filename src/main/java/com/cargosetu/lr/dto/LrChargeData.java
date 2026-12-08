package com.cargosetu.lr.dto;

import lombok.Data;

import java.math.BigDecimal;

/** A charge on an LR. The amount is filled by the server (rate x quantity). */
@Data
public class LrChargeData {
    private Long chargeId;
    private String chargeCode;
    private String description;
    private String rateBasis;
    private BigDecimal quantity;
    private BigDecimal rate;
    private BigDecimal amount;
}
