package com.cargosetu.service;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Staff;
import com.cargosetu.otp.OtpChallenge;
import com.cargosetu.otp.OtpChallengeRepository;
import com.cargosetu.otp.OtpProperties;
import com.cargosetu.otp.OtpPurpose;
import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.sms.SmsCapReachedException;
import com.cargosetu.sms.SmsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OtpServiceTest {

    private static final String PHONE = "+919876543210";

    @Mock private OtpChallengeRepository challenges;
    @Mock private StaffRepository staffRepository;
    @Mock private com.cargosetu.customer.repository.CustomerRepository customerRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private SmsService smsService;
    @Mock private AuthService authService;
    @Mock private StaffService staffService;

    private OtpProperties props;
    private OtpService service;
    private final List<OtpChallenge> saved = new ArrayList<>();
    private Staff staff;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        props = new OtpProperties();
        var phones = new PhoneNumberService(TestOptionLists.service());
        var ownership = new MobileOwnershipService(phones, staffRepository, companyRepository);
        service = new OtpService(challenges, staffRepository, customerRepository, phones, ownership, smsService, authService,
                staffService, new RateLimiter(), props, "jwt-secret-for-tests-0123456789abcdef");
        service.clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneId.of("UTC"));
        now = LocalDateTime.now(service.clock);

        staff = new Staff();
        staff.setStaffId(7L);
        staff.setIsActive(true);
        staff.setRoles(new HashSet<>());
        when(staffRepository.findByMobileE164(PHONE)).thenReturn(List.of(staff));
        when(staffRepository.findByMobileE164(argThat(p -> !PHONE.equals(p)))).thenReturn(List.of());
        when(companyRepository.findByContactE164(anyString())).thenReturn(List.of());
        when(challenges.save(any())).thenAnswer(i -> {
            OtpChallenge c = i.getArgument(0);
            if (!saved.contains(c)) saved.add(c);
            return c;
        });
        when(challenges.findFirstByPhoneE164OrderByIdDesc(anyString())).thenReturn(Optional.empty());
        when(challenges.findByPhoneE164AndCreatedAtGreaterThanEqual(anyString(), any())).thenReturn(List.of());
        when(authService.issueToken(any(), anyString())).thenReturn(new TokenResponse("jwt", 3600L));
    }

    private String sentCode() throws Exception {
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(smsService).send(eq(PHONE), text.capture(), eq("OTP_LOGIN"));
        return text.getValue().substring(0, 6);
    }

    private void openChallengeIs(OtpChallenge c) {
        when(challenges.findFirstByPhoneE164AndPurposeAndConsumedAtIsNullOrderByIdDesc(PHONE, c.getPurpose()))
                .thenReturn(Optional.of(c));
    }

    @Test
    void sendThenVerifyLogsIn() throws Exception {
        Map<String, Object> res = service.sendLoginOtp("+91", "98765 43210", "1.2.3.4");
        assertEquals("SUCCESS", res.get("status"));
        assertFalse(res.containsKey("mockOtp"));
        String code = sentCode();
        OtpChallenge c = saved.get(0);
        assertNotEquals(code, c.getCodeHash());
        assertEquals(64, c.getCodeHash().length());
        assertEquals(now.plusMinutes(5), c.getExpiresAt());

        openChallengeIs(c);
        TokenResponse token = service.verifyLoginOtp("+91", "9876543210", code);
        assertEquals("jwt", token.getAccessToken());
        assertNotNull(c.getConsumedAt());
        assertTrue(staff.getMobileVerified());
    }

    @Test
    void unknownNumberIsRejectedWithoutSms() throws Exception {
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9000000000", "ip"));
        assertTrue(e.getMessage().startsWith("No account"));
        verify(smsService, never()).send(any(), any(), any());
    }

    @Test
    void disabledUserCannotUseOtp() {
        staff.setIsActive(false);
        assertThrows(CustomValidationException.class, () -> service.sendLoginOtp("+91", "9876543210", "ip"));
    }

    @Test
    void wrongCodeCountsTriesThenDies() throws Exception {
        service.sendLoginOtp("+91", "9876543210", "ip");
        String code = sentCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        OtpChallenge c = saved.get(0);
        openChallengeIs(c);
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.verifyLoginOtp("+91", "9876543210", wrong));
        assertEquals("Incorrect OTP. 4 tries left.", e.getMessage());
        for (int i = 0; i < 4; i++) {
            assertThrows(CustomValidationException.class, () -> service.verifyLoginOtp("+91", "9876543210", wrong));
        }
        assertNotNull(c.getConsumedAt());
        verify(authService, never()).issueToken(any(), any());
    }

    @Test
    void expiredCodeFails() throws Exception {
        service.sendLoginOtp("+91", "9876543210", "ip");
        String code = sentCode();
        OtpChallenge c = saved.get(0);
        c.setExpiresAt(now.minusSeconds(1));
        openChallengeIs(c);
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.verifyLoginOtp("+91", "9876543210", code));
        assertTrue(e.getMessage().contains("expired"));
    }

    @Test
    void resendNeedsToWait() {
        OtpChallenge last = new OtpChallenge();
        last.setCreatedAt(now.minusSeconds(20));
        when(challenges.findFirstByPhoneE164OrderByIdDesc(PHONE)).thenReturn(Optional.of(last));
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9876543210", "ip"));
        assertEquals("Please wait 40 seconds before asking for a new OTP.", e.getMessage());
    }

    @Test
    void perNumberLimits() {
        when(challenges.countByPhoneE164AndCreatedAtGreaterThanEqual(eq(PHONE), eq(now.minusMinutes(15)))).thenReturn(3L);
        assertTrue(assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9876543210", "ip")).getMessage().contains("15 minutes"));

        when(challenges.countByPhoneE164AndCreatedAtGreaterThanEqual(eq(PHONE), eq(now.minusMinutes(15)))).thenReturn(0L);
        when(challenges.countByPhoneE164AndCreatedAtGreaterThanEqual(eq(PHONE), eq(now.minusDays(1)))).thenReturn(10L);
        assertTrue(assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9876543210", "ip")).getMessage().contains("today"));
    }

    @Test
    void lockedAfterTooManyWrongCodes() {
        OtpChallenge old = new OtpChallenge();
        old.setAttempts(10);
        old.setLastAttemptAt(now.minusMinutes(10));
        when(challenges.findByPhoneE164AndCreatedAtGreaterThanEqual(eq(PHONE), any())).thenReturn(List.of(old));
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9876543210", "ip"));
        assertTrue(e.getMessage().contains("locked for 50 more minutes"));
    }

    @Test
    void dailyCapGivesFriendlyMessageAndKillsCode() throws Exception {
        doThrow(new SmsCapReachedException("cap")).when(smsService).send(any(), any(), any());
        CustomValidationException e = assertThrows(CustomValidationException.class,
                () -> service.sendLoginOtp("+91", "9876543210", "ip"));
        assertEquals(503, e.getErrorCode());
        assertNotNull(saved.get(0).getConsumedAt());
    }

    @Test
    void testNumberUsesFixedCodeWithoutSms() throws Exception {
        props.setTestNumbers(List.of(PHONE));
        props.setTestCode("123456");
        service.sendLoginOtp("+91", "9876543210", "ip");
        verify(smsService, never()).send(any(), any(), any());
        openChallengeIs(saved.get(0));
        assertEquals("jwt", service.verifyLoginOtp("+91", "9876543210", "123456").getAccessToken());
    }

    @Test
    void mockModeReturnsCode() {
        props.setMock(true);
        Map<String, Object> res = service.sendLoginOtp("+91", "9876543210", "ip");
        assertEquals(6, res.get("mockOtp").toString().length());
    }

    @Test
    void loginCodeDoesNotWorkForVerifyMobile() {
        assertNotEquals(service.hash(OtpPurpose.LOGIN, PHONE, "123456"),
                service.hash(OtpPurpose.VERIFY_MOBILE, PHONE, "123456"));
    }

    @Test
    void verifyMobileSavesNewNumber() throws Exception {
        Staff me = new Staff();
        me.setStaffId(9L);
        me.setMobileNeedsUpdate(true);
        when(staffRepository.findByStaffIdAndIsDeleted(9L, false)).thenReturn(Optional.of(me));
        props.setMock(true);
        Map<String, Object> res = service.sendVerifyOtp(9L, "+91", "9123456789", "ip");
        OtpChallenge c = saved.get(0);
        assertEquals(OtpPurpose.VERIFY_MOBILE, c.getPurpose());
        when(challenges.findFirstByPhoneE164AndPurposeAndConsumedAtIsNullOrderByIdDesc("+919123456789", OtpPurpose.VERIFY_MOBILE))
                .thenReturn(Optional.of(c));
        service.verifyMobile(9L, "+91", "9123456789", res.get("mockOtp").toString());
        assertEquals("+919123456789", me.getMobileE164());
        assertTrue(me.getMobileVerified());
        assertFalse(me.getMobileNeedsUpdate());
    }

    @Test
    void verifyMobileRejectsTakenNumber() {
        Staff me = new Staff();
        me.setStaffId(9L);
        when(staffRepository.findByStaffIdAndIsDeleted(9L, false)).thenReturn(Optional.of(me));
        assertThrows(CustomValidationException.class, () -> service.sendVerifyOtp(9L, "+91", "9876543210", "ip"));
    }
}
