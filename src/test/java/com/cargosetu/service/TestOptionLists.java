package com.cargosetu.service;

import com.cargosetu.model.OptionItem;
import com.cargosetu.utils.OptionLists;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/** OptionListService backed by an in-memory copy of the seeded option lists. */
public final class TestOptionLists {

    private TestOptionLists() {
    }

    public static OptionListService service() {
        Map<String, List<OptionItem>> lists = new HashMap<>();
        String common = "\"CUSTOMERS\",\"FLEET\",\"LR\",\"INVOICE\"";
        add(lists, OptionLists.BUSINESS_TYPE, "PACKERS_MOVERS", true,
                "{\"modules\":[" + common + ",\"SURVEY_QUOTATION\",\"SHIFTING\",\"PACKING_LIST\"],\"gta\":false}");
        add(lists, OptionLists.BUSINESS_TYPE, "TRANSPORT", false,
                "{\"modules\":[" + common + ",\"CONSIGNMENT\",\"CHALLAN\",\"POD\"],\"gta\":true}");
        add(lists, OptionLists.BUSINESS_TYPE, "BOTH", false,
                "{\"modules\":[" + common + ",\"PACKING_LIST\",\"CONSIGNMENT\",\"CHALLAN\"],\"gta\":true}");
        add(lists, OptionLists.GST_REG_TYPE, "REGULAR", true, "{\"requiresGstin\":true,\"chargesTax\":true}");
        add(lists, OptionLists.GST_REG_TYPE, "COMPOSITION", false, "{\"requiresGstin\":true,\"chargesTax\":false}");
        add(lists, OptionLists.GST_REG_TYPE, "UNREGISTERED", false, "{\"requiresGstin\":false,\"chargesTax\":false}");
        add(lists, OptionLists.GST_MODE, "PER_CHARGE", true, "{\"common\":false}");
        add(lists, OptionLists.CHARGE_TREATMENT, "INCLUDED", true, "{\"counted\":true}");
        add(lists, OptionLists.CHARGE_TREATMENT, "OPTIONAL", false, "{\"counted\":false}");
        add(lists, OptionLists.CHARGE_TREATMENT, "EXTRA_ACTUALS", false, "{\"counted\":false,\"atActuals\":true}");
        add(lists, OptionLists.GST_MODE, "COMMON", false, "{\"common\":true}");
        add(lists, OptionLists.GTA_TAX_MODE, "RCM", true, "{\"ratePercent\":5,\"reverseCharge\":true}");
        add(lists, OptionLists.GTA_TAX_MODE, "FORWARD_18", false, "{\"ratePercent\":18,\"itc\":true}");
        add(lists, OptionLists.DOCUMENT_TYPE, "QUOTATION", false,
                "{\"prefix\":\"QTN\",\"yearly\":false,\"prefixFromCompany\":true,\"separator\":\"-\",\"pad\":3}");
        add(lists, OptionLists.DOCUMENT_TYPE, "PACKING_LIST", false, "{\"prefix\":\"PL\",\"module\":\"PACKING_LIST\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "LR", false, "{\"prefix\":\"LR\",\"module\":\"LR\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "CONSIGNMENT", false, "{\"prefix\":\"CN\",\"module\":\"CONSIGNMENT\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "CHALLAN", false, "{\"prefix\":\"CH\",\"module\":\"CHALLAN\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "INVOICE", false, "{\"prefix\":\"INV\",\"module\":\"INVOICE\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "RECEIPT", false, "{\"prefix\":\"RCP\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "CUSTOMER", false,
                "{\"yearly\":false,\"customerCode\":true,\"prefixFromCompany\":true,\"module\":\"CUSTOMERS\"}");
        add(lists, OptionLists.CUSTOMER_TYPE, "INDIVIDUAL", true, "{\"business\":false,\"defaultFor\":[\"PACKERS_MOVERS\",\"BOTH\"]}");
        add(lists, OptionLists.CUSTOMER_TYPE, "BUSINESS", false, "{\"business\":true,\"defaultFor\":[\"TRANSPORT\"]}");
        add(lists, OptionLists.CUSTOMER_TAG, "BROKER", false, null);
        add(lists, OptionLists.CUSTOMER_TAG, "REPEAT", false, null);
        add(lists, OptionLists.PARTY_ROLE, "CONSIGNOR", false, null);
        add(lists, OptionLists.PARTY_ROLE, "CONSIGNEE", false, null);
        add(lists, OptionLists.PARTY_ROLE, "BILLING_PARTY", true, null);
        add(lists, OptionLists.LR_PAYMENT_TERM, "PAID", false, null);
        add(lists, OptionLists.LR_PAYMENT_TERM, "TBB", true, null);
        add(lists, OptionLists.COUNTRY_DIAL_CODE, "+91", true, "{\"digits\":10,\"iso\":\"IN\"}");
        add(lists, OptionLists.COUNTRY_DIAL_CODE, "+1", false, "{\"digits\":10,\"iso\":\"US\"}");
        add(lists, OptionLists.COUNTRY_DIAL_CODE, "+971", false, "{\"digits\":9,\"iso\":\"AE\"}");
        add(lists, OptionLists.INDIAN_STATE, "07", "Delhi", "{\"aliases\":[\"New Delhi\"]}");
        add(lists, OptionLists.INDIAN_STATE, "24", "Gujarat", null);
        add(lists, OptionLists.INDIAN_STATE, "27", "Maharashtra", null);

        // Phase C: quotations
        add(lists, OptionLists.QUOTE_TYPE, "MOVE", true, "{\"module\":\"SURVEY_QUOTATION\"}");
        add(lists, OptionLists.QUOTE_TYPE, "FREIGHT", false, "{\"module\":\"FREIGHT_QUOTATION\"}");
        add(lists, OptionLists.CHARGE_HEAD, "TRANSPORT", false, "{\"sac\":\"996791\",\"gst\":18,\"basis\":\"LUMP_SUM\",\"types\":[\"MOVE\"],\"gta\":true}");
        add(lists, OptionLists.CHARGE_HEAD, "PACKING", false, "{\"sac\":\"998540\",\"gst\":18,\"basis\":\"LUMP_SUM\",\"types\":[\"MOVE\"]}");
        add(lists, OptionLists.CHARGE_HEAD, "CAR_TRANSPORT", false, "{\"sac\":\"996791\",\"gst\":18,\"basis\":\"LUMP_SUM\",\"types\":[\"MOVE\"],\"gta\":true,\"optional\":true}");
        add(lists, OptionLists.CHARGE_HEAD, "INSURANCE", false, "{\"sac\":\"997136\",\"gst\":18,\"basis\":\"PERCENT\",\"types\":[\"MOVE\",\"FREIGHT\"],\"percentOfDeclared\":true,\"defaultRate\":3}");
        add(lists, OptionLists.CHARGE_HEAD, "FREIGHT", false, "{\"sac\":\"996791\",\"gst\":5,\"basis\":\"PER_TRIP\",\"types\":[\"FREIGHT\"],\"gta\":true}");
        add(lists, OptionLists.CHARGE_HEAD, "OTHER", false, "{\"sac\":\"999799\",\"gst\":18,\"basis\":\"LUMP_SUM\",\"types\":[\"MOVE\",\"FREIGHT\"],\"optional\":true}");
        add(lists, OptionLists.RATE_BASIS, "LUMP_SUM", true, "{\"unit\":\"\"}");
        add(lists, OptionLists.RATE_BASIS, "PER_TRIP", false, "{\"unit\":\"trip\"}");
        add(lists, OptionLists.RATE_BASIS, "PERCENT", false, "{\"unit\":\"%\",\"percentOfDeclared\":true}");
        add(lists, OptionLists.QUOTATION_STATUS, "DRAFT", true, null);
        add(lists, OptionLists.QUOTATION_STATUS, "SENT", false, null);
        add(lists, OptionLists.QUOTATION_STATUS, "ACCEPTED", false, null);
        add(lists, OptionLists.QUOTATION_STATUS, "REJECTED", false, null);
        add(lists, OptionLists.QUOTATION_STATUS, "EXPIRED", false, null);
        add(lists, OptionLists.QUOTATION_STATUS, "SUPERSEDED", false, null);
        add(lists, OptionLists.QUOTE_REJECT_REASON, "PRICE_HIGH", false, null);
        add(lists, OptionLists.QUOTE_REJECT_REASON, "OTHER", true, null);
        add(lists, OptionLists.GST_RATE, "0", false, null);
        add(lists, OptionLists.GST_RATE, "5", false, null);
        add(lists, OptionLists.GST_RATE, "18", true, null);
        add(lists, OptionLists.QUOTATION_RULE, "VALIDITY_DAYS", false, "{\"value\":7}");
        add(lists, OptionLists.QUOTATION_RULE, "PACKING_MARGIN_PERCENT", false, "{\"value\":20}");
        add(lists, OptionLists.ITEM_VOLUME, "SOFA_3", false, "{\"cft\":45,\"kg\":60}");
        add(lists, OptionLists.ITEM_VOLUME, "CARTON_MEDIUM", true, "{\"cft\":4,\"kg\":12}");
        add(lists, OptionLists.TRUCK_SIZE, "MINI", false, "{\"cft\":180,\"payloadKg\":750}");
        add(lists, OptionLists.TRUCK_SIZE, "TRUCK_14FT", false, "{\"cft\":450,\"payloadKg\":2500}");
        add(lists, OptionLists.TRUCK_SIZE, "TRUCK_17FT", false, "{\"cft\":650,\"payloadKg\":4000}");

        // Phase D: LR, challan, POD
        add(lists, OptionLists.LR_STATUS, "DRAFT", true, null);
        add(lists, OptionLists.LR_STATUS, "BOOKED", false, null);
        add(lists, OptionLists.LR_STATUS, "IN_TRANSIT", false, null);
        add(lists, OptionLists.LR_STATUS, "DELIVERED", false, null);
        add(lists, OptionLists.LR_STATUS, "CANCELLED", false, null);
        add(lists, OptionLists.PACKING_TYPE, "CARTON", true, null);
        add(lists, OptionLists.PACKING_TYPE, "HOUSEHOLD", false, "{\"move\":true}");
        add(lists, OptionLists.GST_PAYER, "CONSIGNOR", false, null);
        add(lists, OptionLists.GST_PAYER, "TRANSPORTER", true, null);
        add(lists, OptionLists.RISK_TYPE, "OWNER", true, null);
        add(lists, OptionLists.RISK_TYPE, "CARRIER", false, null);
        add(lists, OptionLists.LR_COPY, "CONSIGNOR", true, "{\"color\":\"#1565c0\"}");
        add(lists, OptionLists.LR_COPY, "DRIVER", true, "{\"color\":\"#ef6c00\"}");
        add(lists, OptionLists.POD_CONDITION, "OK", true, null);
        add(lists, OptionLists.POD_CONDITION, "DAMAGED", false, "{\"needsRemarks\":true}");
        add(lists, OptionLists.LR_CANCEL_REASON, "OTHER", true, null);
        add(lists, OptionLists.LR_BILLING_PARTY, "CONSIGNOR", true, null);
        add(lists, OptionLists.LR_BILLING_PARTY, "CONSIGNEE", false, null);
        add(lists, OptionLists.LR_BILLING_PARTY, "OTHER", false, null);
        add(lists, OptionLists.LR_CHARGE, "FREIGHT", true, "{\"basis\":\"PER_TRIP\"}");
        add(lists, OptionLists.LR_CHARGE, "HAMALI", false, "{\"basis\":\"LUMP_SUM\"}");
        add(lists, OptionLists.LR_CHARGE, "OTHER", false, "{\"basis\":\"LUMP_SUM\"}");
        add(lists, OptionLists.CHALLAN_STATUS, "DRAFT", true, null);
        add(lists, OptionLists.CHALLAN_STATUS, "DISPATCHED", false, null);
        add(lists, OptionLists.CHALLAN_STATUS, "ARRIVED", false, null);
        add(lists, OptionLists.VEHICLE_SOURCE, "OWN", true, null);
        add(lists, OptionLists.VEHICLE_SOURCE, "HIRED", false, "{\"hire\":true}");
        add(lists, OptionLists.LR_RULE, "DEFAULT_TERMS", false, "{\"value\":\"Owner's risk.\"}");
        add(lists, OptionLists.LR_CHARGE, "DETENTION", false, "{\"basis\":\"PER_DAY\"}");
        add(lists, OptionLists.CHARGE_HEAD, "DETENTION", false, "{\"sac\":\"996791\",\"gst\":5,\"basis\":\"LUMP_SUM\",\"types\":[\"FREIGHT\"],\"gta\":true,\"optional\":true}");

        // Phase E: invoices and payments
        add(lists, OptionLists.INVOICE_KIND, "TAX_INVOICE", true, "{\"title\":\"TAX INVOICE\"}");
        add(lists, OptionLists.INVOICE_KIND, "BILL_OF_SUPPLY", false, "{\"title\":\"BILL OF SUPPLY\"}");
        add(lists, OptionLists.INVOICE_STATUS, "DRAFT", true, null);
        add(lists, OptionLists.INVOICE_STATUS, "ISSUED", false, null);
        add(lists, OptionLists.INVOICE_STATUS, "PARTLY_PAID", false, null);
        add(lists, OptionLists.INVOICE_STATUS, "PAID", false, null);
        add(lists, OptionLists.INVOICE_STATUS, "CANCELLED", false, null);
        add(lists, OptionLists.INVOICE_STATUS, "PROFORMA", false, null);
        add(lists, OptionLists.INVOICE_STATUS, "CONVERTED", false, null);
        add(lists, OptionLists.DOCUMENT_TYPE, "PROFORMA", false, "{\"module\":\"INVOICE\",\"yearly\":false,\"separator\":\"-PI-\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "DELIVERY_RECEIPT", false, "{\"module\":\"LR\",\"yearly\":false,\"separator\":\"-DR-\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "VOUCHER", false, "{\"yearly\":false,\"separator\":\"-V-\"}");
        add(lists, OptionLists.DAMAGE_TYPE, "SHORT", true, null);
        add(lists, OptionLists.DAMAGE_TYPE, "DAMAGED", false, null);
        add(lists, OptionLists.DAMAGE_TYPE, "OTHER", false, "{\"needsRemark\":true}");
        add(lists, OptionLists.VOUCHER_TYPE, "DRIVER_ADVANCE", true, null);
        add(lists, OptionLists.VOUCHER_TYPE, "DIESEL", false, null);
        add(lists, OptionLists.VOUCHER_TYPE, "TOLL", false, null);
        add(lists, OptionLists.VOUCHER_TYPE, "BROKER_PAYMENT", false, null);
        add(lists, OptionLists.VOUCHER_TYPE, "OTHER", false, "{\"needsNarration\":true}");
        add(lists, OptionLists.HIRE_DEDUCTION, "TDS", true, null);
        add(lists, OptionLists.HIRE_DEDUCTION, "SHORTAGE", false, null);
        add(lists, OptionLists.HIRE_DEDUCTION, "OTHER", false, "{\"needsNote\":true}");
        add(lists, OptionLists.DOCUMENT_TYPE, "GOODS_DECLARATION", false, "{\"yearly\":false,\"separator\":\"-GD-\"}");
        add(lists, OptionLists.DOCUMENT_TYPE, "VEHICLE_CONDITION", false, "{\"yearly\":false,\"separator\":\"-VC-\"}");
        add(lists, OptionLists.MOVED_VEHICLE_TYPE, "CAR", "Car", "{\"diagram\":\"CAR\"}");
        add(lists, OptionLists.MOVED_VEHICLE_TYPE, "BIKE", "Motorcycle", "{\"diagram\":\"BIKE\"}");
        add(lists, OptionLists.VEHICLE_REPORT_STAGE, "PICKUP", "At pickup", null);
        add(lists, OptionLists.VEHICLE_REPORT_STAGE, "DELIVERY", "At delivery", null);
        add(lists, OptionLists.FUEL_LEVEL, "HALF", "1/2", "{\"fraction\":0.5}");
        add(lists, OptionLists.FUEL_LEVEL, "FULL", "Full", "{\"fraction\":1}");
        add(lists, OptionLists.VEHICLE_CHECKLIST_ITEM, "HEADLIGHTS", "Headlights", null);
        add(lists, OptionLists.VEHICLE_CHECKLIST_ITEM, "MIRRORS", "Mirrors", null);
        add(lists, OptionLists.VEHICLE_CHECKLIST_ITEM, "SPARE_TYRE", "Spare tyre", "{\"types\":[\"CAR\"]}");
        add(lists, OptionLists.VEHICLE_CHECK_RESULT, "OK", "OK", "{\"color\":\"#15803d\"}");
        add(lists, OptionLists.VEHICLE_CHECK_RESULT, "DAMAGED", "Damaged", "{\"color\":\"#b91c1c\",\"needsNote\":true}");
        add(lists, OptionLists.VEHICLE_CHECK_RESULT, "MISSING", "Missing", "{\"color\":\"#b45309\"}");
        add(lists, OptionLists.VEHICLE_DAMAGE_TYPE, "SCRATCH", "Scratch", "{\"short\":\"S\",\"color\":\"#7c3aed\"}");
        add(lists, OptionLists.VEHICLE_DAMAGE_TYPE, "DENT", "Dent", "{\"short\":\"D\",\"color\":\"#b91c1c\"}");
        add(lists, OptionLists.SURVEY_ROOM, "LIVING", "Living room", null);
        add(lists, OptionLists.SURVEY_ROOM, "KITCHEN", "Kitchen", null);
        add(lists, OptionLists.SURVEY_ROOM, "OTHER", "Other", null);
        add(lists, OptionLists.PACKING_CONDITION, "GOOD", "Good", "{\"short\":\"G\"}");
        add(lists, OptionLists.PACKING_CONDITION, "MINOR_SCRATCH", "Minor scratch", null);
        add(lists, OptionLists.INVOICE_SOURCE, "QUOTATION", true, null);
        add(lists, OptionLists.INVOICE_SOURCE, "LR", false, null);
        add(lists, OptionLists.INVOICE_SOURCE, "SHIFTING", false, null);
        add(lists, OptionLists.INVOICE_SOURCE, "MANUAL", false, null);
        add(lists, OptionLists.INVOICE_COPY, "ORIGINAL", true, "{\"color\":\"#1565c0\"}");
        add(lists, OptionLists.INVOICE_COPY, "DUPLICATE", false, "{\"color\":\"#2e7d32\"}");
        add(lists, OptionLists.INVOICE_CANCEL_REASON, "DATA_ENTRY_MISTAKE", true, "{\"irpCode\":\"2\"}");
        add(lists, OptionLists.INVOICE_CANCEL_REASON, "OTHER", false, "{\"irpCode\":\"4\",\"needsNote\":true}");
        add(lists, OptionLists.PAYMENT_MODE, "CASH", false, null);
        add(lists, OptionLists.PAYMENT_MODE, "UPI", true, "{\"needsReference\":true,\"referenceLabel\":\"UPI reference / UTR\"}");
        add(lists, OptionLists.PAYMENT_MODE, "CHEQUE", false, "{\"needsReference\":true,\"referenceLabel\":\"Cheque number\",\"needsChequeDate\":true,\"canBounce\":true}");
        add(lists, OptionLists.PAYMENT_STATUS, "UNPAID", true, null);
        add(lists, OptionLists.PAYMENT_STATUS, "PARTLY_PAID", false, null);
        add(lists, OptionLists.PAYMENT_STATUS, "PAID", false, null);
        add(lists, OptionLists.PAYMENT_STATUS, "OVERDUE", false, null);
        add(lists, OptionLists.RECEIPT_STATUS, "RECEIVED", true, null);
        add(lists, OptionLists.RECEIPT_STATUS, "BOUNCED", false, null);
        add(lists, OptionLists.RECEIPT_STATUS, "CANCELLED", false, null);
        add(lists, OptionLists.AATO_BAND, "UPTO_5CR", true, "{\"sacDigits\":4}");
        add(lists, OptionLists.AATO_BAND, "ABOVE_10CR", false, "{\"sacDigits\":6,\"reportWithinDays\":30}");
        add(lists, OptionLists.INVOICE_RULE, "DEFAULT_DUE_DAYS", false, "{\"value\":15}");
        add(lists, OptionLists.INVOICE_RULE, "CANCEL_SAME_DAY", false, "{\"value\":true}");
        add(lists, OptionLists.INVOICE_RULE, "DEFAULT_TERMS", false, "{\"value\":\"Pay by the due date.\"}");

        OptionCatalog catalog = mock(OptionCatalog.class);
        lenient().when(catalog.activeList(anyString()))
                .thenAnswer(inv -> lists.getOrDefault(inv.getArgument(0, String.class), List.of()));
        return new OptionListService(catalog);
    }

    private static void add(Map<String, List<OptionItem>> lists, String list, String code, boolean def, String meta) {
        OptionItem o = item(list, code, code, meta);
        o.setIsDefault(def);
        lists.computeIfAbsent(list, k -> new ArrayList<>()).add(o);
    }

    private static void add(Map<String, List<OptionItem>> lists, String list, String code, String label, String meta) {
        lists.computeIfAbsent(list, k -> new ArrayList<>()).add(item(list, code, label, meta));
    }

    private static OptionItem item(String list, String code, String label, String meta) {
        OptionItem o = new OptionItem();
        o.setListCode(list);
        o.setCode(code);
        o.setLabel(label);
        o.setMetaJson(meta);
        return o;
    }
}
