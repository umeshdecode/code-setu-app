package com.cargosetu.service;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.dto.StaffDTO;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Staff;
import com.cargosetu.otp.OtpChallenge;
import com.cargosetu.otp.OtpChallengeRepository;
import com.cargosetu.otp.OtpProperties;
import com.cargosetu.otp.OtpPurpose;
import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.sms.SmsCapReachedException;
import com.cargosetu.sms.SmsSendException;
import com.cargosetu.sms.SmsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mobile OTP for company users (owners and staff) and customers.
 * <ul>
 *   <li>LOGIN: a registered mobile (staff, checked active; otherwise a customer) gets a code;
 *       the right code logs the matching account in. Staff is matched first.</li>
 *   <li>VERIFY_MOBILE: a signed-in staff member proves a new number, which then becomes their
 *       mobile (customers don't use this; they have no mobile-change flow yet).</li>
 * </ul>
 * Codes are random, stored only as HMAC-SHA256, expire, allow a few wrong tries, and sends are
 * limited per number, per IP and by the SIM's daily cap (SmsService). Limits: {@link OtpProperties}.
 */
@Slf4j
@Service
public class OtpService {

    private final OtpChallengeRepository challengeRepository;
    private final StaffRepository staffRepository;
    private final CustomerRepository customerRepository;
    private final PhoneNumberService phoneNumberService;
    private final MobileOwnershipService mobileOwnershipService;
    private final SmsService smsService;
    private final AuthService authService;
    private final StaffService staffService;
    private final RateLimiter rateLimiter;
    private final OtpProperties props;
    private final byte[] hmacKey;
    private final SecureRandom random = new SecureRandom();
    Clock clock = Clock.systemDefaultZone();

    public OtpService(OtpChallengeRepository challengeRepository,
                      StaffRepository staffRepository,
                      CustomerRepository customerRepository,
                      PhoneNumberService phoneNumberService,
                      MobileOwnershipService mobileOwnershipService,
                      SmsService smsService,
                      AuthService authService,
                      StaffService staffService,
                      RateLimiter rateLimiter,
                      OtpProperties props,
                      @Value("${app.jwt.secret:}") String jwtSecret) {
        this.challengeRepository = challengeRepository;
        this.staffRepository = staffRepository;
        this.customerRepository = customerRepository;
        this.phoneNumberService = phoneNumberService;
        this.mobileOwnershipService = mobileOwnershipService;
        this.smsService = smsService;
        this.authService = authService;
        this.staffService = staffService;
        this.rateLimiter = rateLimiter;
        this.props = props;
        String secret = !props.getSecret().isBlank() ? props.getSecret() : jwtSecret;
        if (secret == null || secret.isBlank()) {
            log.warn("No OTP_SECRET or JWT secret set; OTPs use a per-start random key");
            byte[] k = new byte[32];
            random.nextBytes(k);
            this.hmacKey = k;
        } else {
            this.hmacKey = ("otp:" + secret).getBytes(StandardCharsets.UTF_8);
        }
        if (!props.getTestNumbers().isEmpty()) {
            log.warn("OTP test numbers are enabled ({}); remove app.auth.otp.test-numbers for real users",
                    props.getTestNumbers().size());
        }
    }

    // ── LOGIN ────────────────────────────────────────────────────────────

    /** Sends a login OTP to a registered mobile: a staff member's, or else a customer's. */
    public Map<String, Object> sendLoginOtp(String code, String number, String ip) {
        String phone = normalize(code, number);
        Staff staff = findStaffByPhone(phone);
        if (staff != null) {
            checkActive(staff);
        } else if (findCustomerByPhone(code, number) == null) {
            throw bad("No account with this mobile number. Sign up first.");
        }
        return send(phone, OtpPurpose.LOGIN, null, ip);
    }

    /** Checks the code and logs the matching account in: staff is matched first, then customer. */
    public TokenResponse verifyLoginOtp(String code, String number, String otp) {
        String phone = normalize(code, number);
        checkCode(phone, OtpPurpose.LOGIN, otp, null);
        Staff staff = findStaffByPhone(phone);
        if (staff != null) {
            checkActive(staff);
            staff.setMobileVerified(true);
            staff.setLastLoginAt(LocalDateTime.now(clock));
            staffRepository.save(staff);
            return authService.issueToken(staff, "mobile-otp");
        }
        Customer customer = findCustomerByPhone(code, number);
        if (customer != null) {
            return authService.issueCustomerToken(customer, "mobile-otp");
        }
        throw bad("No account with this mobile number. Sign up first.");
    }

    // ── VERIFY A NEW NUMBER (signed in) ─────────────────────────────────

    /** Sends an OTP to the number a signed-in user wants as their mobile. */
    public Map<String, Object> sendVerifyOtp(Long staffId, String code, String number, String ip) {
        Staff staff = currentStaff(staffId);
        String phone = normalize(code, number);
        String conflict = mobileOwnershipService.staffConflict(phone, staff.getStaffId(), staff.getCompanyId());
        if (conflict != null) throw new CustomValidationException(HttpStatus.CONFLICT.value(), conflict);
        return send(phone, OtpPurpose.VERIFY_MOBILE, staffId, ip);
    }

    /** Checks the code and saves the number as the user's verified mobile. */
    public StaffDTO verifyMobile(Long staffId, String code, String number, String otp) {
        Staff staff = currentStaff(staffId);
        String phone = normalize(code, number);
        checkCode(phone, OtpPurpose.VERIFY_MOBILE, otp, staffId);
        PhoneNumberService.Phone p = phoneNumberService.split(code, number);
        mobileOwnershipService.applyStaffMobile(staff, p.countryCode(), p.number());
        staff.setMobileVerified(true);
        staffRepository.save(staff);
        return staffService.getMyProfile(staffId);
    }

    // ── shared ───────────────────────────────────────────────────────────

    Map<String, Object> send(String phone, OtpPurpose purpose, Long staffId, String ip) {
        LocalDateTime now = LocalDateTime.now(clock);
        checkNotLocked(phone, now);
        checkSendLimits(phone, now, ip);

        boolean testNumber = props.getTestNumbers().contains(phone) && !props.getTestCode().isBlank();
        String otp = testNumber ? props.getTestCode() : newCode();

        challengeRepository.consumeOpen(phone, purpose, now);
        OtpChallenge c = new OtpChallenge();
        c.setPhoneE164(phone);
        c.setPurpose(purpose);
        c.setStaffId(staffId);
        c.setCodeHash(hash(purpose, phone, otp));
        c.setExpiresAt(now.plusMinutes(props.getExpiryMinutes()));
        c.setRequestIp(ip);
        c.setCreatedAt(now);
        challengeRepository.save(c);

        if (!testNumber) {
            try {
                smsService.send(phone, smsText(otp), "OTP_" + purpose.name());
            } catch (SmsCapReachedException e) {
                kill(c, now);
                throw new CustomValidationException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                        "OTP service is busy today. Please log in with email or Google.");
            } catch (SmsSendException e) {
                kill(c, now);
                throw new CustomValidationException(HttpStatus.BAD_GATEWAY.value(),
                        "Could not send the OTP right now. Please try again in a minute.");
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "SUCCESS");
        response.put("message", "OTP sent to " + masked(phone) + ".");
        response.put("expiresInSeconds", props.getExpiryMinutes() * 60);
        response.put("resendAfterSeconds", props.getResendSeconds());
        if (props.isMock()) response.put("mockOtp", otp);
        return response;
    }

    void checkCode(String phone, OtpPurpose purpose, String otp, Long staffId) {
        if (otp == null || !otp.trim().matches("\\d{4,8}")) {
            throw bad("Please enter the " + props.getLength() + "-digit OTP.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        checkNotLocked(phone, now);
        OtpChallenge c = challengeRepository
                .findFirstByPhoneE164AndPurposeAndConsumedAtIsNullOrderByIdDesc(phone, purpose)
                .orElseThrow(() -> bad("No active OTP. Please request a new one."));
        if (staffId != null && !staffId.equals(c.getStaffId())) {
            throw bad("No active OTP. Please request a new one.");
        }
        if (!c.getExpiresAt().isAfter(now)) {
            kill(c, now);
            throw bad("This OTP has expired. Please request a new one.");
        }
        boolean match = MessageDigest.isEqual(
                hash(purpose, phone, otp.trim()).getBytes(StandardCharsets.US_ASCII),
                c.getCodeHash().getBytes(StandardCharsets.US_ASCII));
        if (!match) {
            c.setAttempts(c.getAttempts() + 1);
            c.setLastAttemptAt(now);
            int left = props.getMaxAttempts() - c.getAttempts();
            if (left <= 0) c.setConsumedAt(now);
            challengeRepository.save(c);
            throw bad(left > 0
                    ? "Incorrect OTP. " + left + (left == 1 ? " try" : " tries") + " left."
                    : "Too many wrong tries. Please request a new OTP.");
        }
        c.setConsumedAt(now);
        challengeRepository.save(c);
    }

    private void checkSendLimits(String phone, LocalDateTime now, String ip) {
        challengeRepository.findFirstByPhoneE164OrderByIdDesc(phone).ifPresent(last -> {
            long wait = props.getResendSeconds() - Duration.between(last.getCreatedAt(), now).getSeconds();
            if (wait > 0) {
                throw new CustomValidationException(HttpStatus.TOO_MANY_REQUESTS.value(),
                        "Please wait " + wait + " seconds before asking for a new OTP.");
            }
        });
        if (challengeRepository.countByPhoneE164AndCreatedAtGreaterThanEqual(phone, now.minusMinutes(15)) >= props.getMaxPer15Minutes()) {
            throw new CustomValidationException(HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Too many OTP requests. Please try again in 15 minutes.");
        }
        if (challengeRepository.countByPhoneE164AndCreatedAtGreaterThanEqual(phone, now.minusDays(1)) >= props.getMaxPerDay()) {
            throw new CustomValidationException(HttpStatus.TOO_MANY_REQUESTS.value(),
                    "OTP limit for this number is reached for today. Please log in with email or Google.");
        }
        if (ip != null && !rateLimiter.tryAcquire("otp-send:" + ip, props.getMaxPerIpPerHour(), Duration.ofHours(1))) {
            throw new CustomValidationException(HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Too many OTP requests from this network. Please try again later.");
        }
    }

    /** Locked when too many wrong codes were entered for this number in the last day. */
    private void checkNotLocked(String phone, LocalDateTime now) {
        List<OtpChallenge> recent = challengeRepository.findByPhoneE164AndCreatedAtGreaterThanEqual(phone, now.minusDays(1));
        int wrong = recent.stream().mapToInt(OtpChallenge::getAttempts).sum();
        if (wrong < props.getLockAfterWrong()) return;
        LocalDateTime lastWrong = recent.stream().map(OtpChallenge::getLastAttemptAt)
                .filter(java.util.Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);
        if (lastWrong != null && lastWrong.plusMinutes(props.getLockMinutes()).isAfter(now)) {
            long minutes = Math.max(1, Duration.between(now, lastWrong.plusMinutes(props.getLockMinutes())).toMinutes());
            throw new CustomValidationException(HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Too many wrong OTPs. OTP login for this number is locked for " + minutes + " more minutes.");
        }
    }

    private Staff findStaffByPhone(String phone) {
        List<Staff> users = staffRepository.findByMobileE164(phone);
        return users.isEmpty() ? null : users.get(0);
    }

    /**
     * A customer's mobile isn't stored as E164 ({@link #normalize}'s format); it's a dial code
     * plus national digits, like {@link com.cargosetu.service.MobileOwnershipService} compares.
     * A customer row with no dial code on file (legacy data) still matches on digits alone.
     */
    private Customer findCustomerByPhone(String code, String number) {
        PhoneNumberService.Phone p = phoneNumberService.split(code, number);
        if (p == null) return null;
        return customerRepository.findByMobileNoAndIsDelete(p.number(), false)
                .filter(c -> c.getMobileCountryCode() == null || c.getMobileCountryCode().equals(p.countryCode()))
                .orElse(null);
    }

    private void checkActive(Staff staff) {
        if (Boolean.TRUE.equals(staff.getIsDeleted()) || Boolean.FALSE.equals(staff.getIsActive())) {
            throw new CustomValidationException(HttpStatus.FORBIDDEN.value(),
                    "Your account is disabled. Please contact your company admin.");
        }
    }

    private Staff currentStaff(Long staffId) {
        if (staffId == null) throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Please log in again.");
        return staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Please log in again."));
    }

    private String normalize(String code, String number) {
        PhoneNumberService.Result r = phoneNumberService.normalize(code, number);
        if (r.error() != null) throw bad(r.error());
        if (r.phone() == null) throw bad("Mobile number is required.");
        return r.phone().full();
    }

    private void kill(OtpChallenge c, LocalDateTime now) {
        c.setConsumedAt(now);
        challengeRepository.save(c);
    }

    private String newCode() {
        int bound = (int) Math.pow(10, props.getLength());
        return String.format("%0" + props.getLength() + "d", random.nextInt(bound));
    }

    String smsText(String otp) {
        return smsText(otp, com.cargosetu.i18n.Lang.current());
    }

    /** OTP text in the app's language. The Hindi one stays within one 70-character Unicode SMS. */
    String smsText(String otp, String lang) {
        if (com.cargosetu.i18n.Lang.HI.equals(lang)) {
            return otp + " आपका CargoSetu कोड है। " + props.getExpiryMinutes()
                    + " मिनट तक मान्य। किसी को न बताएं।";
        }
        return otp + " is your CargoSetu verification code. It expires in "
                + props.getExpiryMinutes() + " minutes. Do not share it with anyone.";
    }

    String hash(OtpPurpose purpose, String phone, String otp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            byte[] h = mac.doFinal((purpose.name() + ":" + phone + ":" + otp).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC not available", e);
        }
    }

    static String masked(String phone) {
        return phone.length() <= 4 ? phone : "******" + phone.substring(phone.length() - 4);
    }

    private static CustomValidationException bad(String message) {
        return new CustomValidationException(HttpStatus.BAD_REQUEST.value(), message);
    }

    /** OTP rows older than a week are no longer needed for limits. */
    @Scheduled(cron = "0 30 3 * * *")
    public void purgeOld() {
        int n = challengeRepository.deleteOlderThan(LocalDateTime.now(clock).minusDays(7));
        if (n > 0) log.info("Deleted {} old OTP rows", n);
    }
}
