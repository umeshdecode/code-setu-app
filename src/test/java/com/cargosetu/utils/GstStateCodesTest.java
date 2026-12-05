package com.cargosetu.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GstStateCodesTest {

    @Test
    void readsStateFromGstin() {
        assertEquals("24", GstStateCodes.fromGstin("24ABCDE1234F1Z5"));
        assertNull(GstStateCodes.fromGstin("99ABCDE1234F1Z5"));
        assertNull(GstStateCodes.fromGstin(null));
    }

    @Test
    void readsStateFromName() {
        assertEquals("24", GstStateCodes.fromStateName("Gujarat"));
        assertEquals("27", GstStateCodes.fromStateName("  maharashtra "));
        assertEquals("01", GstStateCodes.fromStateName("Jammu & Kashmir"));
        assertEquals("07", GstStateCodes.fromStateName("New Delhi"));
        assertNull(GstStateCodes.fromStateName("Atlantis"));
    }
}
