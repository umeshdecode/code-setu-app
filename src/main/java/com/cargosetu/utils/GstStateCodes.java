package com.cargosetu.utils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** GST state codes (first two digits of a GSTIN) and helpers to derive them. */
public final class GstStateCodes {

    private static final Map<String, String> CODE_TO_STATE;
    private static final Map<String, String> STATE_TO_CODE;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("01", "Jammu and Kashmir");
        m.put("02", "Himachal Pradesh");
        m.put("03", "Punjab");
        m.put("04", "Chandigarh");
        m.put("05", "Uttarakhand");
        m.put("06", "Haryana");
        m.put("07", "Delhi");
        m.put("08", "Rajasthan");
        m.put("09", "Uttar Pradesh");
        m.put("10", "Bihar");
        m.put("11", "Sikkim");
        m.put("12", "Arunachal Pradesh");
        m.put("13", "Nagaland");
        m.put("14", "Manipur");
        m.put("15", "Mizoram");
        m.put("16", "Tripura");
        m.put("17", "Meghalaya");
        m.put("18", "Assam");
        m.put("19", "West Bengal");
        m.put("20", "Jharkhand");
        m.put("21", "Odisha");
        m.put("22", "Chhattisgarh");
        m.put("23", "Madhya Pradesh");
        m.put("24", "Gujarat");
        m.put("26", "Dadra and Nagar Haveli and Daman and Diu");
        m.put("27", "Maharashtra");
        m.put("29", "Karnataka");
        m.put("30", "Goa");
        m.put("31", "Lakshadweep");
        m.put("32", "Kerala");
        m.put("33", "Tamil Nadu");
        m.put("34", "Puducherry");
        m.put("35", "Andaman and Nicobar Islands");
        m.put("36", "Telangana");
        m.put("37", "Andhra Pradesh");
        m.put("38", "Ladakh");
        CODE_TO_STATE = Collections.unmodifiableMap(m);

        Map<String, String> r = new LinkedHashMap<>();
        m.forEach((code, state) -> r.put(normalize(state), code));
        r.put(normalize("Orissa"), "21");
        r.put(normalize("Pondicherry"), "34");
        r.put(normalize("Jammu & Kashmir"), "01");
        r.put(normalize("Andaman & Nicobar Islands"), "35");
        r.put(normalize("New Delhi"), "07");
        r.put(normalize("NCT of Delhi"), "07");
        STATE_TO_CODE = Collections.unmodifiableMap(r);
    }

    private GstStateCodes() {
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace("&", "and").replaceAll("[^a-z]", "");
    }

    /** State code from the first two digits of a GSTIN, or null if not a known code. */
    public static String fromGstin(String gstin) {
        if (gstin == null || gstin.length() < 2) return null;
        String code = gstin.substring(0, 2);
        return CODE_TO_STATE.containsKey(code) ? code : null;
    }

    /** State code from a state name (case and punctuation insensitive), or null. */
    public static String fromStateName(String state) {
        if (state == null || state.isBlank()) return null;
        return STATE_TO_CODE.get(normalize(state));
    }

    public static String stateName(String code) {
        return code == null ? null : CODE_TO_STATE.get(code);
    }
}
