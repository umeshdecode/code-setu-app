package com.cargosetu.tax;

import java.math.BigDecimal;

/** A charge line that the shared GST calculation works on (quotation and invoice lines). */
public interface GstLine {
    String getChargeCode();
    String getRateBasis();
    BigDecimal getQuantity();
    BigDecimal getRate();
    BigDecimal getAmount();
    void setAmount(BigDecimal amount);
    BigDecimal getDiscount();
    void setDiscount(BigDecimal discount);
    void setTaxableValue(BigDecimal taxableValue);
    BigDecimal getGstRate();
    void setGstRate(BigDecimal gstRate);
    Boolean getGstApplicable();
    void setCgst(BigDecimal cgst);
    void setSgst(BigDecimal sgst);
    void setIgst(BigDecimal igst);
    void setReverseCharge(Boolean reverseCharge);

    /** CHARGE_TREATMENT code; lines whose treatment has meta counted=false stay out of the totals. */
    default String getChargeTreatment() {
        return null;
    }
}
