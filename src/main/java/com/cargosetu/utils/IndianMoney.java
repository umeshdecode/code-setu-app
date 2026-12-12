package com.cargosetu.utils;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Rupee amounts for printed documents: Indian digit grouping (1,23,456.00) and amount in words.
 * Templates get an instance as {@code inr}: {@code ${inr.format(quotation.grandTotal)}},
 * {@code ${inr.words(quotation.grandTotal)}}.
 */
public class IndianMoney {

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight",
            "Nine", "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen",
            "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy",
            "Eighty", "Ninety"};

    /** 1234567.5 → "12,34,567.50"; null → "". */
    public String format(Object value) {
        BigDecimal v = toDecimal(value);
        if (v == null) return "";
        v = v.setScale(2, RoundingMode.HALF_UP);
        boolean negative = v.signum() < 0;
        String plain = v.abs().toPlainString();
        int dot = plain.indexOf('.');
        String whole = plain.substring(0, dot);
        String fraction = plain.substring(dot);
        StringBuilder out = new StringBuilder();
        if (whole.length() > 3) {
            String head = whole.substring(0, whole.length() - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) out.append(',');
                out.append(head.charAt(i));
            }
            out.append(',').append(whole.substring(whole.length() - 3));
        } else {
            out.append(whole);
        }
        return (negative ? "-" : "") + out + fraction;
    }

    /** A count or weight with Indian grouping and no needless decimals: 8200.00 → "8,200", 12.50 → "12.5". */
    public String number(Object value) {
        String f = format(value);
        if (f.isEmpty()) return f;
        if (f.endsWith(".00")) return f.substring(0, f.length() - 3);
        if (f.endsWith("0")) return f.substring(0, f.length() - 1);
        return f;
    }

    /** 39235.5 → "Rupees Thirty Nine Thousand Two Hundred Thirty Five and Fifty Paise Only". */
    public String words(Object value) {
        BigDecimal v = toDecimal(value);
        if (v == null) return "";
        v = v.abs().setScale(2, RoundingMode.HALF_UP);
        long rupees = v.longValue();
        int paise = v.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        String text = "Rupees " + (rupees == 0 ? "Zero" : spell(rupees));
        if (paise > 0) text += " and " + spell(paise) + " Paise";
        return text + " Only";
    }

    private static String spell(long n) {
        StringBuilder sb = new StringBuilder();
        long[] units = {10000000L, 100000L, 1000L, 100L};
        String[] names = {"Crore", "Lakh", "Thousand", "Hundred"};
        for (int i = 0; i < units.length; i++) {
            if (n >= units[i]) {
                long part = n / units[i];
                sb.append(i == 0 ? spell(part) : below100((int) part)).append(' ').append(names[i]).append(' ');
                n %= units[i];
            }
        }
        if (n > 0) sb.append(below100((int) n));
        return sb.toString().trim();
    }

    private static String below100(int n) {
        if (n < 20) return ONES[n];
        return (TENS[n / 10] + (n % 10 > 0 ? " " + ONES[n % 10] : "")).trim();
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal b) return b;
        if (value instanceof Number num) return new BigDecimal(num.toString());
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
