package com.cargosetu.service;

import com.cargosetu.model.OptionItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OptionListServiceTest {

    private final OptionListService options = TestOptionLists.service();

    @Test
    void businessTypeRulesComeFromMeta() {
        assertTrue(options.modulesFor("PACKERS_MOVERS").contains("PACKING_LIST"));
        assertFalse(options.modulesFor("TRANSPORT").contains("PACKING_LIST"));
        assertTrue(options.isGtaBusiness("TRANSPORT"));
        assertFalse(options.isGtaBusiness("PACKERS_MOVERS"));
        assertEquals("PACKERS_MOVERS", options.defaultCode("BUSINESS_TYPE"));
        assertTrue(options.modulesFor("UNKNOWN").isEmpty());
    }

    @Test
    void documentTypesFollowModules() {
        List<String> pm = options.documentTypesFor("PACKERS_MOVERS").stream().map(OptionItem::getCode).toList();
        assertTrue(pm.containsAll(List.of("QUOTATION", "PACKING_LIST", "LR", "INVOICE", "RECEIPT")));
        assertFalse(pm.contains("CHALLAN"));
        List<String> tr = options.documentTypesFor("TRANSPORT").stream().map(OptionItem::getCode).toList();
        assertTrue(tr.contains("CONSIGNMENT"));
        assertFalse(tr.contains("PACKING_LIST"));
        assertEquals("INV", options.documentPrefix("INVOICE"));
    }

    @Test
    void stateCodes() {
        assertEquals("24", options.stateCodeFromGstin("24ABCDE1234F1Z5"));
        assertNull(options.stateCodeFromGstin("99ABCDE1234F1Z5"));
        assertEquals("24", options.stateCodeFromName(" gujarat "));
        assertEquals("07", options.stateCodeFromName("New Delhi"));
        assertNull(options.stateCodeFromName("Atlantis"));
    }

    @Test
    void gstRequirementFromMeta() {
        assertTrue(options.requiresGstin("REGULAR"));
        assertFalse(options.requiresGstin("UNREGISTERED"));
    }
}
