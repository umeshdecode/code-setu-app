package com.cargosetu.quotation.service;

/**
 * Workflow states of a quotation. Their labels and colours live in the QUOTATION_STATUS
 * option list; these codes drive the rules (what can be edited, sent or accepted).
 */
public final class QuotationStatus {
    public static final String DRAFT = "DRAFT";
    public static final String SENT = "SENT";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String REJECTED = "REJECTED";
    public static final String EXPIRED = "EXPIRED";
    public static final String SUPERSEDED = "SUPERSEDED";

    public static final String TAX_INTRA = "INTRA";
    public static final String TAX_INTER = "INTER";
    public static final String TAX_NONE = "NONE";

    private QuotationStatus() {
    }
}
