package com.cargosetu.tax;

import java.math.BigDecimal;
import java.util.List;

/** A document with charge lines whose totals and GST are worked out by the shared tax service. */
public interface GstDocument {
    List<? extends GstLine> getLines();
    BigDecimal getDeclaredValue();
    BigDecimal getDiscountPercent();
    BigDecimal getDiscountAmount();
    void setDiscountAmount(BigDecimal discountAmount);
    String getGstMode();
    BigDecimal getCommonGstRate();
    void setSubtotal(BigDecimal subtotal);
    void setTaxableTotal(BigDecimal taxableTotal);
    void setCgst(BigDecimal cgst);
    void setSgst(BigDecimal sgst);
    void setIgst(BigDecimal igst);
    void setRcmTax(BigDecimal rcmTax);
    void setPlaceOfSupply(String placeOfSupply);
    void setTaxMode(String taxMode);
    void setRoundOff(BigDecimal roundOff);
    void setGrandTotal(BigDecimal grandTotal);
}
