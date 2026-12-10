package com.cargosetu.service;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleAuthServiceTest {

    private final StaffRepository repo = mock(StaffRepository.class);
    private final StaffService staffService = mock(StaffService.class);
    private final AuthService authService = mock(AuthService.class);
    private GoogleAuthService.GoogleUser googleUser =
            new GoogleAuthService.GoogleUser("sub-1", "owner@gmail.com", "Ravi", "Kumar");
    private GoogleAuthService service;

    @BeforeEach
    void setUp() {
        service = new GoogleAuthService(repo, staffService, authService, token -> "good".equals(token) ? googleUser : null);
        when(repo.findByGoogleSub(any())).thenReturn(Optional.empty());
        when(repo.findByEmail(any())).thenReturn(Optional.empty());
        when(authService.issueToken(any(), eq("google"))).thenAnswer(i -> new TokenResponse("jwt", 1L));
    }

    private static Staff staff(Long id) {
        Staff s = new Staff();
        s.setStaffId(id);
        s.setIsActive(true);
        return s;
    }

    @Test
    void newGoogleUserBecomesOwnerAndMustAddMobile() {
        Staff created = staff(5L);
        when(staffService.createOwnerFromGoogle("owner@gmail.com", "Ravi", "Kumar", "sub-1")).thenReturn(created);
        TokenResponse t = service.continueWithGoogle("good");
        assertEquals("jwt", t.getAccessToken());
        assertEquals(GoogleAuthService.ADD_MOBILE, t.getNextStep());
    }

    @Test
    void existingEmailIsLinkedAndGoesHome() {
        Staff s = staff(3L);
        s.setMobileE164("+919876543210");
        s.setCompanyId(1);
        when(repo.findByEmail("owner@gmail.com")).thenReturn(Optional.of(s));
        TokenResponse t = service.continueWithGoogle("good");
        assertEquals("sub-1", s.getGoogleSub());
        assertEquals(GoogleAuthService.HOME, t.getNextStep());
        verify(staffService, never()).createOwnerFromGoogle(any(), any(), any(), any());
    }

    @Test
    void linkedUserWithoutCompanyGoesToCompanySetup() {
        Staff s = staff(3L);
        s.setMobileE164("+919876543210");
        when(repo.findByGoogleSub("sub-1")).thenReturn(Optional.of(s));
        assertEquals(GoogleAuthService.COMPANY_SETUP, service.continueWithGoogle("good").getNextStep());
    }

    @Test
    void emailLinkedToAnotherGoogleAccountIsRefused() {
        Staff s = staff(3L);
        s.setGoogleSub("other");
        when(repo.findByEmail("owner@gmail.com")).thenReturn(Optional.of(s));
        assertThrows(CustomValidationException.class, () -> service.continueWithGoogle("good"));
    }

    @Test
    void disabledUserIsRefused() {
        Staff s = staff(3L);
        s.setIsActive(false);
        when(repo.findByGoogleSub("sub-1")).thenReturn(Optional.of(s));
        assertThrows(CustomValidationException.class, () -> service.continueWithGoogle("good"));
        verify(authService, never()).issueToken(any(), any());
    }

    @Test
    void invalidTokenIsRefused() {
        assertThrows(CustomValidationException.class, () -> service.continueWithGoogle("bad"));
        assertThrows(CustomValidationException.class, () -> service.continueWithGoogle(" "));
    }

    @Test
    void noClientIdsRefusesEverything() throws Exception {
        assertNull(GoogleAuthService.googleVerifier("").verify("anything"));
    }
}
