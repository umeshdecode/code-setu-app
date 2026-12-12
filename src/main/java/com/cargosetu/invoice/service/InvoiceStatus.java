package com.cargosetu.invoice.service;

/** INVOICE_STATUS, INVOICE_KIND, PAYMENT_STATUS and RECEIPT_STATUS codes used in code. Labels come from option lists. */
public final class InvoiceStatus {
    public static final String DRAFT = "DRAFT";
    public static final String ISSUED = "ISSUED";
    public static final String PARTLY_PAID = "PARTLY_PAID";
    public static final String PAID = "PAID";
    public static final String CANCELLED = "CANCELLED";

    public static final String KIND_TAX_INVOICE = "TAX_INVOICE";
    public static final String KIND_BILL_OF_SUPPLY = "BILL_OF_SUPPLY";

    public static final String PAY_UNPAID = "UNPAID";
    public static final String PAY_PARTLY_PAID = "PARTLY_PAID";
    public static final String PAY_PAID = "PAID";
    public static final String PAY_OVERDUE = "OVERDUE";

    public static final String RECEIPT_RECEIVED = "RECEIVED";
    public static final String RECEIPT_BOUNCED = "BOUNCED";
    public static final String RECEIPT_CANCELLED = "CANCELLED";

    public static final String SOURCE_QUOTATION = "QUOTATION";
    public static final String SOURCE_LR = "LR";
    public static final String SOURCE_SHIFTING = "SHIFTING";
    public static final String SOURCE_MANUAL = "MANUAL";

    private InvoiceStatus() {
    }

    /** Issued and not fully paid. */
    public static boolean isOpen(String status) {
        return ISSUED.equals(status) || PARTLY_PAID.equals(status);
    }
}
