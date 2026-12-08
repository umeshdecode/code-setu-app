package com.cargosetu.lr.service;

/** Codes of LR_STATUS and CHALLAN_STATUS that the server's rules depend on. Labels live in the option lists. */
public final class LrStatus {
    public static final String DRAFT = "DRAFT";
    public static final String BOOKED = "BOOKED";
    public static final String IN_TRANSIT = "IN_TRANSIT";
    public static final String DELIVERED = "DELIVERED";
    public static final String CANCELLED = "CANCELLED";

    public static final String CHALLAN_DRAFT = "DRAFT";
    public static final String CHALLAN_DISPATCHED = "DISPATCHED";
    public static final String CHALLAN_ARRIVED = "ARRIVED";

    private LrStatus() {
    }
}
