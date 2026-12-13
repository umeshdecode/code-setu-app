package com.cargosetu.quotation.dto;

import lombok.Data;

import java.math.BigDecimal;

/** A quotation line as the apps send and receive it. Amounts and tax are filled by the server. */
@Data
public class QuotationLineData {
    private Long lineId;
    private Integer sortOrder;
    private String chargeCode;
    private String description;
    private String sacCode;
    private String rateBasis;
    private BigDecimal quantity;
    private BigDecimal rate;
    private BigDecimal gstRate;
    /** Null means true. */
    private Boolean gstApplicable;
    // Filled by the server
    private BigDecimal amount;
    private BigDecimal discount;
    private BigDecimal taxableValue;
    private BigDecimal cgst;
    private BigDecimal sgst;
    private BigDecimal igst;
    private Boolean reverseCharge;
    private Boolean percentOfDeclared;
    /** CHARGE_TREATMENT code; null = included in the total. */
    private String chargeTreatment;
    /** Read-only: false when the line is not added to the total. */
    private Boolean counted;
}
