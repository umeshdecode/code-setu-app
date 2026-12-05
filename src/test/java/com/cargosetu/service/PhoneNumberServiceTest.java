package com.cargosetu.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PhoneNumberServiceTest {

    private final PhoneNumberService phones = new PhoneNumberService(TestOptionLists.service());

    @Test
    void webAndAppFormsGiveTheSamePhone() {
        var expected = new PhoneNumberService.Phone("+91", "9876543210");
        assertEquals(expected, phones.split(null, "+91 98765 43210"));
        assertEquals(expected, phones.split(null, "9876543210"));
        assertEquals(expected, phones.split("+91", "9876543210"));
        assertEquals(expected, phones.split("91", "919876543210"));
        assertEquals(expected, phones.split(null, "09876543210"));
        assertEquals(expected, phones.split(null, "0091-9876543210"));
        assertEquals("+919876543210", expected.full());
    }

    @Test
    void picksTheLongestMatchingDialCode() {
        assertEquals(new PhoneNumberService.Phone("+971", "501234567"), phones.split(null, "+971501234567"));
        assertEquals(new PhoneNumberService.Phone("+1", "4155550100"), phones.split(null, "+14155550100"));
    }

    @Test
    void normalizeChecksLengthAndCode() {
        assertNull(phones.normalize("+91", "  ").phone());
        assertNull(phones.normalize("+91", "  ").error());
        assertEquals("Mobile number must be 9 digits for +971.", phones.normalize("+971", "5012345678").error());
        assertEquals("Unknown country code +999.", phones.normalize("+999", "12345678").error());
        assertEquals("501234567", phones.normalize("+971", "501234567").phone().number());
    }
}
