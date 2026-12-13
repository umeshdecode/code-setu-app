package com.cargosetu.invoice.dto;

import lombok.Data;

import java.math.BigDecimal;

/** An invoice line as the apps send and receive it. Amounts and tax are filled by the server. */
@Data
public class InvoiceLineData {
    private Long lineId;
    private String chargeCode;
    private String description;
    private String sacCode;
    private String rateBasis;
    private BigDecimal quantity;
    private BigDecimal rate;
    private BigDecimal gstRate;
    private Boolean gstApplicable;
    private Long lrId;

    private BigDecimal amount;
    private BigDecimal discount;
    private BigDecimal taxableValue;
    private BigDecimal cgst;
    private BigDecimal sgst;
    private BigDecimal igst;
    private Boolean reverseCharge;
}
