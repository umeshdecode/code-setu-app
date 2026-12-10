package com.cargosetu.service;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * "Continue with Google": verifies the Google ID token from the app and logs the user in,
 * creating a company owner account the first time.
 * <ol>
 *   <li>A user already linked to this Google account (google_sub) logs in.</li>
 *   <li>Else a user with the same (Google-verified) email is linked and logs in.</li>
 *   <li>Else a new owner is created without a mobile.</li>
 * </ol>
 * The response says what the app shows next: ADD_MOBILE (verify a mobile by OTP),
 * COMPANY_SETUP or HOME.
 */
@Slf4j
@Service
public class GoogleAuthService {

    public static final String ADD_MOBILE = "ADD_MOBILE";
    public static final String COMPANY_SETUP = "COMPANY_SETUP";
    public static final String HOME = "HOME";

    /** The fields of a verified Google ID token that we use. */
    public record GoogleUser(String sub, String email, String givenName, String familyName) {
    }

    /** Checks a Google ID token; returns null when it is not valid for our client IDs. */
    public interface TokenVerifier {
        GoogleUser verify(String idToken) throws Exception;
    }

    private final StaffRepository staffRepository;
    private final StaffService staffService;
    private final AuthService authService;
    private final TokenVerifier verifier;

    @org.springframework.beans.factory.annotation.Autowired
    public GoogleAuthService(StaffRepository staffRepository,
                             StaffService staffService,
                             AuthService authService,
                             @Value("${app.auth.google.client-ids:${app.auth.google.client-id:}}") String clientIds) {
        this(staffRepository, staffService, authService, googleVerifier(clientIds));
    }

    GoogleAuthService(StaffRepository staffRepository, StaffService staffService, AuthService authService,
                      TokenVerifier verifier) {
        this.staffRepository = staffRepository;
        this.staffService = staffService;
        this.authService = authService;
        this.verifier = verifier;
    }

    /** Google's verifier: signature, expiry, issuer and audience (any of our client IDs). */
    static TokenVerifier googleVerifier(String clientIds) {
        List<String> audience = Arrays.stream(clientIds.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (audience.isEmpty()) {
            log.warn("GOOGLE_CLIENT_IDS is not set; Google sign-in will be refused");
        }
        GoogleIdTokenVerifier v = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(audience)
                .build();
        return idToken -> {
            if (audience.isEmpty()) return null;
            GoogleIdToken token = v.verify(idToken);
            if (token == null) return null;
            GoogleIdToken.Payload p = token.getPayload();
            if (!Boolean.TRUE.equals(p.getEmailVerified())) {
                throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Your Google email is not verified.");
            }
            return new GoogleUser(p.getSubject(), p.getEmail(),
                    (String) p.get("given_name"), (String) p.get("family_name"));
        };
    }

    /** Logs in or signs up with Google. */
    @Transactional
    public TokenResponse continueWithGoogle(String idToken) {
        GoogleUser g = verify(idToken);

        Staff staff = staffRepository.findByGoogleSub(g.sub()).orElse(null);
        if (staff == null) {
            Optional<Staff> byEmail = staffRepository.findByEmail(g.email());
            if (byEmail.isPresent()) {
                staff = byEmail.get();
                if (staff.getGoogleSub() != null && !staff.getGoogleSub().equals(g.sub())) {
                    throw new CustomValidationException(HttpStatus.CONFLICT.value(),
                            "This email is linked to a different Google account.");
                }
                checkActive(staff);
                staff.setGoogleSub(g.sub());
            } else {
                staff = staffService.createOwnerFromGoogle(g.email(), g.givenName(), g.familyName(), g.sub());
                log.info("New owner {} signed up with Google", staff.getStaffId());
            }
        }
        checkActive(staff);
        staff.setLastLoginAt(LocalDateTime.now());
        staffRepository.save(staff);

        TokenResponse token = authService.issueToken(staff, "google");
        token.setNextStep(nextStep(staff));
        return token;
    }

    static String nextStep(Staff staff) {
        if (staff.getMobileE164() == null) return ADD_MOBILE;
        if (staff.getCompanyId() == null) return COMPANY_SETUP;
        return HOME;
    }

    private GoogleUser verify(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(), "Google ID token is required.");
        }
        GoogleUser g;
        try {
            g = verifier.verify(idToken);
        } catch (CustomValidationException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to verify Google ID token: {}", e.getMessage());
            throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Could not verify your Google sign-in. Please try again.");
        }
        if (g == null || g.email() == null || g.sub() == null) {
            throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Google sign-in is invalid or expired. Please try again.");
        }
        return g;
    }

    private static void checkActive(Staff staff) {
        if (Boolean.TRUE.equals(staff.getIsDeleted()) || Boolean.FALSE.equals(staff.getIsActive())) {
            throw new CustomValidationException(HttpStatus.FORBIDDEN.value(),
                    "Your account is disabled. Please contact your company admin.");
        }
    }
}
