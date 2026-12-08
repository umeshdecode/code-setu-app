package com.cargosetu.utils;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndianMoneyTest {

    private final IndianMoney inr = new IndianMoney();

    @Test
    void groupsDigitsTheIndianWay() {
        assertEquals("0.00", inr.format(BigDecimal.ZERO));
        assertEquals("999.00", inr.format(999));
        assertEquals("1,000.00", inr.format(1000));
        assertEquals("39,235.00", inr.format(new BigDecimal("39235")));
        assertEquals("1,23,456.50", inr.format(123456.5));
        assertEquals("12,34,56,789.00", inr.format(123456789L));
        assertEquals("-1,750.00", inr.format(new BigDecimal("-1750")));
        assertEquals("", inr.format(null));
    }

    @Test
    void spellsAmountsInWords() {
        assertEquals("Rupees Thirty Nine Thousand Two Hundred Thirty Five Only", inr.words(new BigDecimal("39235")));
        assertEquals("Rupees One Lakh Five Only", inr.words(100005));
        assertEquals("Rupees Twelve Crore Thirty Four Lakh Fifty Six Thousand Seven Hundred Eighty Nine Only",
                inr.words(123456789L));
        assertEquals("Rupees Ten and Fifty Paise Only", inr.words(new BigDecimal("10.50")));
        assertEquals("Rupees Zero Only", inr.words(0));
    }
}
