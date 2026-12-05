package com.cargosetu.customer.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.Company;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.service.TestOptionLists;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerProfileServiceTest {

    @Mock
    private CustomerRepository customerRepository;
    @Mock
    private CompanyRepository companyRepository;

    private CustomerProfileService service;

    @BeforeEach
    void setUp() {
        var options = TestOptionLists.service();
        service = new CustomerProfileService(options, customerRepository, companyRepository,
                new com.cargosetu.service.PhoneNumberService(options));
        lenient().when(companyRepository.findById(anyInt())).thenReturn(Optional.empty());
    }

    private void companyIs(String businessType) {
        Company c = new Company();
        c.setBusinessType(businessType);
        when(companyRepository.findById(1)).thenReturn(Optional.of(c));
    }

    @Test
    void individualGetsDisplayNameFromFirstAndLastName() {
        companyIs("PACKERS_MOVERS");
        Customer c = new Customer();
        c.setFirstName(" Ramesh ");
        c.setLastName("Kumar");

        assertNull(service.normalize(c, 1));
        assertEquals("INDIVIDUAL", c.getCustomerType());
        assertEquals("Ramesh Kumar", c.getDisplayName());
    }

    @Test
    void transportCompanyDefaultsToBusinessAndNeedsLegalName() {
        companyIs("TRANSPORT");
        Customer c = new Customer();
        assertEquals("Business name is required.", service.normalize(c, 1));

        Customer ok = new Customer();
        ok.setLegalName("Acme Traders Pvt Ltd");
        assertNull(service.normalize(ok, 1));
        assertEquals("BUSINESS", ok.getCustomerType());
        assertEquals("Acme Traders Pvt Ltd", ok.getDisplayName());
        assertEquals("Acme Traders Pvt Ltd", ok.getFirstName());
    }

    @Test
    void gstinFillsPanAndStateAndMustBeUniquePerCompany() {
        Customer c = new Customer();
        c.setCustomerType("business");
        c.setLegalName("Acme");
        c.setGstin("24abcde1234f1z5");
        when(customerRepository.countByCompanyIdAndGstinAndIsDeleteFalse(1, "24ABCDE1234F1Z5")).thenReturn(0L);

        assertNull(service.normalize(c, 1));
        assertEquals("ABCDE1234F", c.getPan());
        assertEquals("24", c.getStateCode());

        Customer dup = new Customer();
        dup.setCustomerId(9L);
        dup.setCustomerType("BUSINESS");
        dup.setLegalName("Acme 2");
        dup.setGstin("24ABCDE1234F1Z5");
        when(customerRepository.countByCompanyIdAndGstinAndIsDeleteFalseAndCustomerIdNot(1, "24ABCDE1234F1Z5", 9L))
                .thenReturn(1L);
        assertEquals("Another customer already has GSTIN 24ABCDE1234F1Z5.", service.normalize(dup, 1));
    }

    @Test
    void rejectsBadGstinPanMismatchAndStateMismatch() {
        Customer bad = business();
        bad.setGstin("24ABCDE1234F1Z");
        assertTrue(service.normalize(bad, null).startsWith("GSTIN format is invalid"));

        Customer pan = business();
        pan.setGstin("24ABCDE1234F1Z5");
        pan.setPan("ZZZZZ9999Z");
        assertTrue(service.normalize(pan, null).startsWith("PAN doesn't match"));

        Customer state = business();
        state.setGstin("24ABCDE1234F1Z5");
        state.setBillingState("Maharashtra");
        assertTrue(service.normalize(state, null).contains("registered in Gujarat"));
    }

    @Test
    void rolesTagsAndPaymentTermMustBeKnownOptions() {
        Customer c = business();
        c.setRoles(new java.util.LinkedHashSet<>(Set.of("consignor")));
        c.setTags(new java.util.LinkedHashSet<>(Set.of("REPEAT")));
        c.setDefaultLrPaymentTerm("tbb");
        assertNull(service.normalize(c, null));
        assertEquals(Set.of("CONSIGNOR"), c.getRoles());
        assertEquals("TBB", c.getDefaultLrPaymentTerm());

        Customer badRole = business();
        badRole.setRoles(new java.util.LinkedHashSet<>(Set.of("DRIVER")));
        assertEquals("Unknown party role: DRIVER", service.normalize(badRole, null));

        Customer badTerm = business();
        badTerm.setDefaultLrPaymentTerm("CASH");
        assertEquals("Unknown LR payment term: CASH", service.normalize(badTerm, null));
    }

    @Test
    void branchAddressesGetStateCodeAndOnlyOneDefaultBilling() {
        Customer c = business();
        CustomerAddress a = address("Surat branch", "24ABCDE1234F2Z4");
        a.setDefaultBilling(true);
        CustomerAddress b = address("Mumbai godown", null);
        b.setState("Maharashtra");
        c.setAddresses(new java.util.ArrayList<>(List.of(a, b)));

        assertNull(service.normalize(c, null));
        assertEquals("24", a.getStateCode());
        assertEquals("27", b.getStateCode());
        assertSame(c, a.getCustomer());

        b.setDefaultBilling(true);
        assertEquals("Only one address can be the default billing address.", service.normalize(c, null));
    }

    @Test
    void shiftingPincodeAndStateCode() {
        Shifting s = new Shifting();
        s.setFromState("New Delhi");
        s.setToState("Gujarat");
        s.setFromPincode("110001");
        assertNull(service.normalizeShifting(s));
        assertEquals("07", s.getFromStateCode());
        assertEquals("24", s.getToStateCode());

        s.setToPincode("12345");
        assertEquals("To pincode must be 6 digits.", service.normalizeShifting(s));
    }

    private static Customer business() {
        Customer c = new Customer();
        c.setCustomerType("BUSINESS");
        c.setLegalName("Acme Traders");
        return c;
    }

    private static CustomerAddress address(String label, String gstin) {
        CustomerAddress a = new CustomerAddress();
        a.setLabel(label);
        a.setAddress("Plot 1, Ring Road");
        a.setGstin(gstin);
        return a;
    }

    @Test
    void phonesAreStoredAsDialCodePlusNumber() {
        Customer web = new Customer();
        web.setFirstName("Ravi");
        web.setMobileNo("+919876543210");
        web.setAlternateMobileNo("+971501234567");
        assertNull(service.normalize(web, null));
        assertEquals("+91", web.getMobileCountryCode());
        assertEquals("9876543210", web.getMobileNo());
        assertEquals("+971", web.getAlternateMobileCountryCode());
        assertEquals("501234567", web.getAlternateMobileNo());

        Customer app = new Customer();
        app.setFirstName("Ravi");
        app.setMobileNo("9876543210");
        assertNull(service.normalize(app, null));
        assertEquals("+91", app.getMobileCountryCode());
        assertEquals("9876543210", app.getMobileNo());

        Customer bad = new Customer();
        bad.setFirstName("Ravi");
        bad.setMobileCountryCode("+91");
        bad.setMobileNo("98765");
        assertEquals("Mobile number must be 10 digits for +91.", service.normalize(bad, null));
    }
}
