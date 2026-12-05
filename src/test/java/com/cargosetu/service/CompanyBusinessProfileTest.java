package com.cargosetu.service;

import com.cargosetu.model.Company;
import com.cargosetu.model.enums.BusinessType;
import com.cargosetu.model.enums.GstRegistrationType;
import com.cargosetu.model.enums.GtaTaxMode;
import com.cargosetu.service.impl.CompanyServImpl;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

class CompanyBusinessProfileTest {

    private String normalize(Company c) throws Exception {
        Method m = CompanyServImpl.class.getDeclaredMethod("normalizeBusinessProfile", Company.class);
        m.setAccessible(true);
        return (String) m.invoke(new CompanyServImpl(), c);
    }

    private Company base() {
        Company c = new Company();
        c.setCompanyName("Setu Movers");
        c.setState("Gujarat");
        return c;
    }

    @Test
    void defaultsToPackersMoversAndUnregisteredWithoutGstin() throws Exception {
        Company c = base();
        c.setBusinessType(null);
        assertNull(normalize(c));
        assertEquals(BusinessType.PACKERS_MOVERS, c.getBusinessType());
        assertEquals(GstRegistrationType.UNREGISTERED, c.getGstRegType());
        assertEquals("24", c.getStateCode());
        assertNull(c.getGtaTaxMode());
        assertEquals("Setu Movers", c.getLegalName());
    }

    @Test
    void registeredCompanyNeedsGstin() throws Exception {
        Company c = base();
        c.setGstRegType(GstRegistrationType.REGULAR);
        assertNotNull(normalize(c));
    }

    @Test
    void gstinFillsPanAndStateCode() throws Exception {
        Company c = base();
        c.setGstNumber("24abcde1234f1z5");
        assertNull(normalize(c));
        assertEquals(GstRegistrationType.REGULAR, c.getGstRegType());
        assertEquals("ABCDE1234F", c.getPanNumber());
        assertEquals("24", c.getStateCode());
    }

    @Test
    void rejectsGstinFromAnotherState() throws Exception {
        Company c = base();
        c.setGstNumber("27ABCDE1234F1Z5");
        assertNotNull(normalize(c));
    }

    @Test
    void rejectsPanMismatch() throws Exception {
        Company c = base();
        c.setGstNumber("24ABCDE1234F1Z5");
        c.setPanNumber("ZZZZZ9999Z");
        assertNotNull(normalize(c));
    }

    @Test
    void unregisteredClearsGstin() throws Exception {
        Company c = base();
        c.setGstRegType(GstRegistrationType.UNREGISTERED);
        c.setGstNumber("24ABCDE1234F1Z5");
        assertNull(normalize(c));
        assertNull(c.getGstNumber());
    }

    @Test
    void transportDefaultsToReverseCharge() throws Exception {
        Company c = base();
        c.setBusinessType(BusinessType.TRANSPORT);
        assertNull(normalize(c));
        assertEquals(GtaTaxMode.RCM, c.getGtaTaxMode());
    }
}
