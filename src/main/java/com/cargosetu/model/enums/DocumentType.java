package com.cargosetu.model.enums;

/** Documents that get a per-company, per-financial-year number series. */
public enum DocumentType {
    QUOTATION("QTN"),
    PACKING_LIST("PL"),
    LR("LR"),
    CONSIGNMENT("CN"),
    CHALLAN("CH"),
    INVOICE("INV"),
    RECEIPT("RCP");

    private final String defaultPrefix;

    DocumentType(String defaultPrefix) {
        this.defaultPrefix = defaultPrefix;
    }

    public String getDefaultPrefix() {
        return defaultPrefix;
    }
}
