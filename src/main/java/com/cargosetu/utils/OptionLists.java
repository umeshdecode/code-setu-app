package com.cargosetu.utils;

/**
 * Names of the option lists in {@code tblm_option_list}. The values inside each
 * list live in the database; only the list names are fixed in code.
 */
public final class OptionLists {
    public static final String BUSINESS_TYPE = "BUSINESS_TYPE";
    public static final String GST_REG_TYPE = "GST_REG_TYPE";
    public static final String GTA_TAX_MODE = "GTA_TAX_MODE";
    public static final String DOCUMENT_TYPE = "DOCUMENT_TYPE";
    public static final String BRAND_COLOR = "BRAND_COLOR";
    public static final String INDIAN_STATE = "INDIAN_STATE";
    public static final String CUSTOMER_TYPE = "CUSTOMER_TYPE";
    public static final String CUSTOMER_TAG = "CUSTOMER_TAG";
    public static final String PARTY_ROLE = "PARTY_ROLE";
    public static final String LR_PAYMENT_TERM = "LR_PAYMENT_TERM";
    public static final String SHIFTING_TYPE = "SHIFTING_TYPE";
    public static final String COUNTRY_DIAL_CODE = "COUNTRY_DIAL_CODE";
    public static final String QUOTE_TYPE = "QUOTE_TYPE";
    public static final String CHARGE_HEAD = "CHARGE_HEAD";
    public static final String RATE_BASIS = "RATE_BASIS";
    public static final String QUOTATION_STATUS = "QUOTATION_STATUS";
    public static final String QUOTE_REJECT_REASON = "QUOTE_REJECT_REASON";
    public static final String GST_RATE = "GST_RATE";
    /** How a quotation picks GST: each charge its own rate, or one rate for all (meta common=true). */
    public static final String GST_MODE = "GST_MODE";
    public static final String QUOTATION_RULE = "QUOTATION_RULE";
    public static final String ITEM_VOLUME = "ITEM_VOLUME";
    public static final String TRUCK_SIZE = "TRUCK_SIZE";
    // Phase D: LR, challan and POD
    public static final String LR_STATUS = "LR_STATUS";
    public static final String PACKING_TYPE = "PACKING_TYPE";
    public static final String GST_PAYER = "GST_PAYER";
    public static final String RISK_TYPE = "RISK_TYPE";
    public static final String LR_COPY = "LR_COPY";
    public static final String POD_CONDITION = "POD_CONDITION";
    public static final String LR_CANCEL_REASON = "LR_CANCEL_REASON";
    public static final String LR_BILLING_PARTY = "LR_BILLING_PARTY";
    public static final String LR_CHARGE = "LR_CHARGE";
    public static final String CHALLAN_STATUS = "CHALLAN_STATUS";
    public static final String VEHICLE_SOURCE = "VEHICLE_SOURCE";
    public static final String LR_RULE = "LR_RULE";
    public static final String TEMPLATE_STYLE = "TEMPLATE_STYLE";
    /** Documents on the "Document designs" page; code = template type, meta.for = business types. */
    public static final String TEMPLATE_DOC = "TEMPLATE_DOC";
    public static final String PACKING_CONDITION = "PACKING_CONDITION";
    public static final String INVOICE_KIND = "INVOICE_KIND";
    public static final String INVOICE_STATUS = "INVOICE_STATUS";
    public static final String INVOICE_SOURCE = "INVOICE_SOURCE";
    public static final String INVOICE_COPY = "INVOICE_COPY";
    public static final String INVOICE_CANCEL_REASON = "INVOICE_CANCEL_REASON";
    public static final String INVOICE_RULE = "INVOICE_RULE";
    public static final String PAYMENT_MODE = "PAYMENT_MODE";
    public static final String PAYMENT_STATUS = "PAYMENT_STATUS";
    public static final String RECEIPT_STATUS = "RECEIPT_STATUS";
    public static final String AATO_BAND = "AATO_BAND";
    // Phase G: languages, stamps, titles and declarations on documents
    public static final String APP_LANGUAGE = "APP_LANGUAGE";
    public static final String DOCUMENT_LANGUAGE = "DOCUMENT_LANGUAGE";
    public static final String DOC_STATUS_STAMP = "DOC_STATUS_STAMP";
    public static final String DOC_TITLE = "DOC_TITLE";
    public static final String GST_DECLARATION = "GST_DECLARATION";
    // Phase G3: template details
    public static final String CHARGE_TREATMENT = "CHARGE_TREATMENT";
    public static final String COMPANY_BADGE = "COMPANY_BADGE";
    public static final String WATERMARK_MODE = "WATERMARK_MODE";
    // Phase G4
    public static final String DAMAGE_TYPE = "DAMAGE_TYPE";
    public static final String VOUCHER_TYPE = "VOUCHER_TYPE";
    public static final String HIRE_DEDUCTION = "HIRE_DEDUCTION";
    public static final String MOVED_VEHICLE_TYPE = "MOVED_VEHICLE_TYPE";
    public static final String VEHICLE_REPORT_STAGE = "VEHICLE_REPORT_STAGE";
    public static final String FUEL_LEVEL = "FUEL_LEVEL";
    public static final String VEHICLE_CHECKLIST_ITEM = "VEHICLE_CHECKLIST_ITEM";
    public static final String VEHICLE_CHECK_RESULT = "VEHICLE_CHECK_RESULT";
    public static final String VEHICLE_DAMAGE_TYPE = "VEHICLE_DAMAGE_TYPE";
    public static final String SURVEY_ROOM = "SURVEY_ROOM";
    // Phase G6
    public static final String RUN_SHEET_RESULT = "RUN_SHEET_RESULT";
    public static final String FLEET_DOC_TYPE = "FLEET_DOC_TYPE";
    public static final String FLEET_DOC_STATE = "FLEET_DOC_STATE";
    public static final String CLAIM_STATUS = "CLAIM_STATUS";
    public static final String TRANSIT_COVER_TYPE = "TRANSIT_COVER_TYPE";
    public static final String AGREEMENT_CLAUSE = "AGREEMENT_CLAUSE";
    public static final String AGREEMENT_STATUS = "AGREEMENT_STATUS";
    public static final String CLAIM_PACK_PART = "CLAIM_PACK_PART";
    /** Marketplace truck body types (meta shape) and length buckets (meta minFt, maxFt, bodies). */
    public static final String VEHICLE_BODY_TYPE = "VEHICLE_BODY_TYPE";
    public static final String VEHICLE_LENGTH = "VEHICLE_LENGTH";
    public static final String MKT_CARGO_TYPE = "MKT_CARGO_TYPE";
    public static final String MKT_PAYMENT_TERM = "MKT_PAYMENT_TERM";

    private OptionLists() {
    }
}
