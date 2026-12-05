package com.cargosetu.service;

import com.cargosetu.model.Company;
import com.cargosetu.service.impl.CompanyServImpl;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

class CompanyBusinessProfileTest {

    private String normalize(Company c) throws Exception {
        Method m = CompanyServImpl.class.getDeclaredMethod("normalizeBusinessProfile", Company.class);
        m.setAccessible(true);
        CompanyServImpl impl = new CompanyServImpl();
        java.lang.reflect.Field f = CompanyServImpl.class.getDeclaredField("optionListService");
        f.setAccessible(true);
        f.set(impl, TestOptionLists.service());
        return (String) m.invoke(impl, c);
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
        assertEquals("PACKERS_MOVERS", c.getBusinessType());
        assertEquals("UNREGISTERED", c.getGstRegType());
        assertEquals("24", c.getStateCode());
        assertNull(c.getGtaTaxMode());
        assertEquals("Setu Movers", c.getLegalName());
    }

    @Test
    void registeredCompanyNeedsGstin() throws Exception {
        Company c = base();
        c.setGstRegType("REGULAR");
        assertNotNull(normalize(c));
    }

    @Test
    void gstinFillsPanAndStateCode() throws Exception {
        Company c = base();
        c.setGstNumber("24abcde1234f1z5");
        assertNull(normalize(c));
        assertEquals("REGULAR", c.getGstRegType());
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
        c.setGstRegType("UNREGISTERED");
        c.setGstNumber("24ABCDE1234F1Z5");
        assertNull(normalize(c));
        assertNull(c.getGstNumber());
    }

    @Test
    void rejectsUnknownBusinessType() throws Exception {
        Company c = base();
        c.setBusinessType("SPACESHIP");
        assertNotNull(normalize(c));
    }

    @Test
    void transportDefaultsToReverseCharge() throws Exception {
        Company c = base();
        c.setBusinessType("TRANSPORT");
        assertNull(normalize(c));
        assertEquals("RCM", c.getGtaTaxMode());
    }
}
