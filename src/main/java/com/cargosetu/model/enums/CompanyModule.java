package com.cargosetu.model.enums;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** App modules a company can see. The list is derived from the company's {@link BusinessType}. */
public enum CompanyModule {
    CUSTOMERS,
    STAFF,
    FLEET,
    DRIVERS,
    TRIPS,
    MARKETPLACE,
    SURVEY_QUOTATION,
    FREIGHT_QUOTATION,
    SHIFTING,
    PACKING_LIST,
    LR,
    CONSIGNMENT,
    CHALLAN,
    POD,
    INVOICE;

    public static List<CompanyModule> forBusinessType(BusinessType type) {
        BusinessType t = type == null ? BusinessType.PACKERS_MOVERS : type;
        List<CompanyModule> modules = new ArrayList<>(List.of(
                CUSTOMERS, STAFF, FLEET, DRIVERS, TRIPS, MARKETPLACE, LR, INVOICE));
        if (t.hasPackersMovers()) {
            modules.addAll(List.of(SURVEY_QUOTATION, SHIFTING, PACKING_LIST));
        }
        if (t.hasTransport()) {
            modules.addAll(List.of(FREIGHT_QUOTATION, CONSIGNMENT, CHALLAN, POD));
        }
        return Collections.unmodifiableList(modules);
    }
}
