package com.cargosetu.service;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Company;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MobileOwnershipServiceTest {

    @Mock
    private StaffRepository staffRepository;
    @Mock
    private CompanyRepository companyRepository;

    private MobileOwnershipService service;

    @BeforeEach
    void setUp() {
        service = new MobileOwnershipService(new PhoneNumberService(TestOptionLists.service()),
                staffRepository, companyRepository);
        lenient().when(staffRepository.findByMobileE164(anyString())).thenReturn(List.of());
        lenient().when(companyRepository.findByContactE164(anyString())).thenReturn(List.of());
    }

    private static Staff staff(Long id, Integer companyId) {
        Staff s = new Staff();
        s.setStaffId(id);
        s.setCompanyId(companyId);
        return s;
    }

    private static Company company(Integer id) {
        Company c = new Company();
        c.setCompanyId(id);
        return c;
    }

    @Test
    void allFormatsGiveTheSameKey() {
        assertEquals("+919876543210", service.key("+91", "98765 43210"));
        assertEquals("+919876543210", service.key(null, "+91 9876543210"));
        assertEquals("+919876543210", service.key("+91", "919876543210"));
        assertEquals("+919876543210", service.companyKey(9876543210L));
        assertNull(service.key("+91", "+++"));
    }

    @Test
    void newUserCannotTakeAnotherUsersNumber() {
        when(staffRepository.findByMobileE164("+919876543210")).thenReturn(List.of(staff(5L, 1)));
        Staff s = staff(null, null);
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.applyStaffMobile(s, "+91", "9876543210"));
        assertEquals(MobileOwnershipService.USED_BY_USER, e.getMessage());
    }

    @Test
    void userMayUseOwnCompanyNumberButNotAnotherCompanys() {
        when(companyRepository.findByContactE164("+919876543210")).thenReturn(List.of(company(7)));
        Staff mine = staff(null, 7);
        service.applyStaffMobile(mine, "+91", "9876543210");
        assertEquals("+919876543210", mine.getMobileE164());

        Staff other = staff(null, 8);
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.applyStaffMobile(other, "+91", "9876543210"));
        assertEquals(MobileOwnershipService.USED_BY_COMPANY, e.getMessage());
    }

    @Test
    void savingSameUserAgainIsAllowedAndNormalizes() {
        Staff s = staff(3L, 1);
        when(staffRepository.findByMobileE164("+919876543210")).thenReturn(List.of(s));
        service.applyStaffMobile(s, "+91", "+91 98765-43210");
        assertEquals("+91", s.getMobileCode());
        assertEquals("9876543210", s.getMobileNumber());
        assertFalse(s.getMobileNeedsUpdate());
    }

    @Test
    void unchangedOldNumberIsKeptEvenIfInvalid() {
        Staff s = staff(3L, 1);
        s.setMobileCode("+91");
        s.setMobileNumber("12345");
        service.applyStaffMobile(s, "+91", "12345");
        assertEquals("12345", s.getMobileNumber());
    }

    @Test
    void flaggedUserMustPickAFreeNumber() {
        Staff s = staff(3L, 1);
        s.setMobileCode("+91");
        s.setMobileNumber("9876543210");
        s.setMobileNeedsUpdate(true);
        when(staffRepository.findByMobileE164("+919876543210")).thenReturn(List.of(staff(4L, 2)));
        assertThrows(CustomValidationException.class, () -> service.applyStaffMobile(s, "+91", "9876543210"));

        service.applyStaffMobile(s, "+91", "9876500000");
        assertFalse(s.getMobileNeedsUpdate());
        assertEquals("+919876500000", s.getMobileE164());
    }

    @Test
    void invalidOrMissingNumberIsRejected() {
        assertThrows(CustomValidationException.class, () -> service.applyStaffMobile(staff(null, null), "+91", "12345"));
        assertThrows(CustomValidationException.class, () -> service.applyStaffMobile(staff(null, null), "+91", " "));
    }

    @Test
    void ownerCanGiveNewCompanyTheirOwnNumber() {
        when(staffRepository.findByMobileE164("+919876543210")).thenReturn(List.of(staff(5L, null)));
        assertNull(service.companyConflict("+919876543210", null, 5L));
        assertNotNull(service.companyConflict("+919876543210", null, 6L));
    }

    @Test
    void companyCannotTakeAnotherCompanysOrForeignUsersNumber() {
        when(companyRepository.findByContactE164("+919876543210")).thenReturn(List.of(company(7)));
        assertEquals(MobileOwnershipService.USED_BY_COMPANY, service.companyConflict("+919876543210", 8, null));
        assertNull(service.companyConflict("+919876543210", 7, null));

        when(staffRepository.findByMobileE164("+919876500000")).thenReturn(List.of(staff(5L, 9)));
        assertNotNull(service.companyConflict("+919876500000", 7, null));
        assertNull(service.companyConflict("+919876500000", 9, null));
    }

    @Test
    void companyUpdateBlocksTakenNumberAndKeepsOldOne() {
        Company c = company(8);
        c.setContactNo1(9000000000L);
        when(companyRepository.findByContactE164("+919876543210")).thenReturn(List.of(company(7)));
        assertNotNull(service.applyCompanyContact(c, 9876543210L, null));
        assertEquals(9000000000L, c.getContactNo1());

        assertNull(service.applyCompanyContact(c, 9123456789L, null));
        assertEquals("+919123456789", c.getContactE164());
    }

    @Test
    void availabilityExplainsWhy() {
        when(staffRepository.findByMobileE164("+919876543210")).thenReturn(List.of(staff(5L, 1)));
        assertTrue(service.availability("+91", "9876543210").isPresent());
        assertTrue(service.availability("+91", "9876500000").isEmpty());
        assertTrue(service.availability("+91", "123").isPresent());
    }
}
