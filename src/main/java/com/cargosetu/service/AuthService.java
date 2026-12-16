package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.config.dto.LoginRequest;
import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.config.JwtUtils;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Staff;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.repo.StaffRepository;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AuthService {
    private static final String EMAIL_REGEX =
            "^[a-zA-Z0-9_+&*-]+(?:\\.[a-zA-Z0-9_+&*-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,7}$";

    private static final Pattern PATTERN = Pattern.compile(EMAIL_REGEX);
    private final StaffRepository staffRepository;
    @Autowired
    private JwtUtils jwtUtils;

    private final BCryptPasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    public AuthService(StaffRepository staffRepository, BCryptPasswordEncoder bCryptPasswordEncoder, JwtUtils jwtUtils, ApplicationEventPublisher eventPublisher) {
        this.staffRepository = staffRepository;
        this.passwordEncoder = bCryptPasswordEncoder;
        this.eventPublisher = eventPublisher;
    }

    public static boolean isValidEmail(String email) {
        Matcher matcher = PATTERN.matcher(email);
        return matcher.matches();
    }

    public boolean isValidRequest(LoginRequest loginDto){
        if(loginDto == null){
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(),"Login Request cannot be null");
        }
        if(!StringUtils.hasText(loginDto.getEmail())){
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(),"please enter valid email!!");
        }
        if(loginDto.getPassword() == null || loginDto.getPassword().trim().isEmpty()){
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(),"please enter valid password!!");
        }
//        if(  loginDto.getEmail() !=null && !loginDto.getEmail().isEmpty()  ){
//            boolean validEmail = isValidEmail(loginDto.getEmail());
//            if(!validEmail){
//                throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(),"email address is invalid");
//            }
//        }
        return true;
    }

    public boolean userExists(String email) {
        if (!StringUtils.hasText(email)) {
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(), "please enter valid email!!");
        }
        return staffRepository.findByEmailOrUserName(email, email).isPresent();
    }

    public TokenResponse loginUser(LoginRequest loginDto) {
        Staff staff = null;

         if(loginDto.getEmail() != null){
            staff = loginWithEmailAndPassword(loginDto.getEmail(),loginDto.getPassword());
        }
        if(staff == null){
            throw new CustomValidationException(HttpStatus.BAD_REQUEST.value(),"User not found,try with correct credentials!!");
        }

        return issueToken(staff, "web");
    }

    /**
     * Our JWT for an authenticated staff member, whatever the login method
     * (password, OTP, Google), and the login push notification.
     *
     * @param device shown in the login notification, e.g. "web", "mobile-otp", "google"
     */
    public TokenResponse issueToken(Staff staff, String device) {
        // Staff who left the company (or were deactivated or deleted) cannot log in by any method.
        if (Boolean.TRUE.equals(staff.getIsDeleted()) || Boolean.FALSE.equals(staff.getIsActive())) {
            throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Account is inactive or deactivated.");
        }
        Set<String> staffRoles = staff.getRoles().stream().map(role -> role.getCode()).collect(Collectors.toSet());

        Set<String> staffPermissions =
                staff.getRoles().stream()
                        .flatMap(r -> r.getPermissions().stream())
                        .map(Permission::getCode)
                        .collect(Collectors.toSet());

        LoggedInUser loggedInUser = new LoggedInUser();
        loggedInUser.setUserName(staff.getUserName());
        loggedInUser.setEmail(staff.getEmail());
        loggedInUser.setRoles(staffRoles);
        loggedInUser.setPermissions(staffPermissions);
        loggedInUser.setUuid(staff.getUuid());
        loggedInUser.setStaffId(staff.getStaffId());
        loggedInUser.setFirstName(staff.getFirstName());
        loggedInUser.setLastName(staff.getLastName());
        loggedInUser.setCompanyId(staff.getCompanyId());

        String jwtToken = jwtUtils.generateToken(loggedInUser);

        TokenResponse tokenResponse = new TokenResponse(jwtToken, jwtUtils.getTokenExpirationTime());
        tokenResponse.setStaffId(staff.getStaffId());
        if (staff.getCompanyId() != null) {
            tokenResponse.setCompanyId(staff.getCompanyId());
        }
        tokenResponse.setUserName(staff.getUserName());
        tokenResponse.setEmail(staff.getEmail());
        tokenResponse.setPreferredLanguage(staff.getPreferredLanguage());
        tokenResponse.setRoles(staffRoles);
        tokenResponse.setPermissions(staffPermissions);

        publishLoginNotification(staff, device);

        return tokenResponse;
    }

    /**
     * Our JWT for a customer who logged in with mobile OTP (no password; see
     * OtpService#verifyLoginOtp). Customers get only the fixed CUSTOMER role, no permissions;
     * the JWT subject field is staffId, reused here to carry the customer's own id.
     */
    public TokenResponse issueCustomerToken(Customer customer, String device) {
        Set<String> roles = Set.of("CUSTOMER");
        Set<String> permissions = new HashSet<>();
        String userName = customer.getEmail() != null ? customer.getEmail() : customer.getMobileNo();

        LoggedInUser loggedInUser = new LoggedInUser();
        loggedInUser.setUserName(userName);
        loggedInUser.setEmail(customer.getEmail());
        loggedInUser.setRoles(roles);
        loggedInUser.setPermissions(permissions);
        loggedInUser.setUuid(customer.getUuid());
        loggedInUser.setStaffId(customer.getCustomerId());
        loggedInUser.setFirstName(customer.getFirstName());
        loggedInUser.setLastName(customer.getLastName());
        loggedInUser.setCompanyId(customer.getCompanyId());

        String jwtToken = jwtUtils.generateToken(loggedInUser);

        TokenResponse tokenResponse = new TokenResponse(jwtToken, jwtUtils.getTokenExpirationTime());
        tokenResponse.setStaffId(customer.getCustomerId());
        tokenResponse.setUserName(userName);
        tokenResponse.setEmail(customer.getEmail());
        tokenResponse.setPreferredLanguage(customer.getPreferredLanguage());
        if (customer.getCompanyId() != null) {
            tokenResponse.setCompanyId(customer.getCompanyId());
        }
        tokenResponse.setRoles(roles);
        tokenResponse.setPermissions(permissions);

        publishCustomerLoginNotification(customer, device);

        return tokenResponse;
    }

    private void publishCustomerLoginNotification(Customer customer, String device) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("name", customer.getFirstName() != null ? customer.getFirstName() : customer.getDisplayName());
        variables.put("loginTime", LocalDateTime.now().toString());
        variables.put("device", device);

        eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.LOGIN,
                List.of("CUSTOMER:" + customer.getCustomerId()),
                NotificationChannel.PUSH,
                variables
        ));
    }

    private void publishLoginNotification(Staff staff, String device) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("name", staff.getFirstName() != null ? staff.getFirstName() : staff.getUserName());
        variables.put("loginTime", LocalDateTime.now().toString());
        variables.put("device", device);

        eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.LOGIN,
                List.of("STAFF:" + staff.getStaffId()),
                NotificationChannel.PUSH,
                variables
        ));
    }

    Staff loginWithUserNameAndPassword(String userName,String password){
        Optional<Staff> byUserName = staffRepository.findByUserName(userName);
        if(byUserName.isPresent()){
            if(!passwordEncoder.matches(password,byUserName.get().getPassword())){
                throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(),"Password is incorrect!!");
            }
            return byUserName.get();
        }else throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(),"Account not found for username "+userName+",try with correct credentials!!");

    }

    private Staff loginWithEmailAndPassword(String email, String password) {
        Optional<Staff> byEmail = staffRepository.findByEmailOrUserName(email,email);
        if(byEmail.isPresent()){
            if(!passwordEncoder.matches(password,byEmail.get().getPassword())){
                throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(),"Password is incorrect!!");
            }
            return byEmail.get();
        }else throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(),"Account not found for email "+email+",try with correct credentials!!");
    }

    @Transactional(readOnly = true)
    public TokenResponse refreshToken(String oldToken) {
        try {
            // We parse the claims even if the token is expired to get the user details
            Claims claims = jwtUtils.getClaimsFromExpiredToken(oldToken);
            if (claims == null || claims.getSubject() == null) {
                throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Invalid token claims");
            }

            // Allow refreshing tokens within 30 days of expiration
            Date expiration = claims.getExpiration();
            if (expiration != null) {
                long maxRefreshWindowMs = 1000L * 60 * 60 * 24 * 30; // 30 days
                long diff = System.currentTimeMillis() - expiration.getTime();
                if (diff > maxRefreshWindowMs) {
                    throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Session expired, please login again.");
                }
            }

            // Reconstruct the LoggedInUser object from claims
            LoggedInUser user = new LoggedInUser();
            user.setStaffId(Long.parseLong(claims.getSubject()));
            user.setUuid((String) claims.get("uuid"));
            user.setUserName((String) claims.get("userName"));
            user.setFirstName((String) claims.get("firstName"));
            user.setLastName((String) claims.get("lastName"));
            user.setEmail((String) claims.get("email"));
            List<String> rolesList = claims.get("roles", List.class);
            user.setRoles(rolesList != null ? new HashSet<>(rolesList) : new HashSet<>());
            List<String> permsList = claims.get("permissions", List.class);
            user.setPermissions(permsList != null ? new HashSet<>(permsList) : new HashSet<>());

            if (user.getStaffId() != null) {
                Optional<Staff> byId = staffRepository.findById(user.getStaffId());
                if (byId.isPresent()) {
                    Staff staff = byId.get();
                    if (Boolean.TRUE.equals(staff.getIsDeleted()) || Boolean.FALSE.equals(staff.getIsActive())) {
                        throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Account is inactive or deactivated.");
                    }
                    user.setCompanyId(staff.getCompanyId());
                    // Re-read roles and permissions so changes made since login reach the app.
                    user.setRoles(staff.getRoles().stream().map(role -> role.getCode()).collect(Collectors.toSet()));
                    user.setPermissions(staff.getRoles().stream()
                            .flatMap(r -> r.getPermissions().stream())
                            .map(Permission::getCode)
                            .collect(Collectors.toSet()));
                }
            }
            // Generate a fresh token using your existing method
            String newToken = jwtUtils.generateToken(user);

            TokenResponse tokenResponse = new TokenResponse(newToken, jwtUtils.getTokenExpirationTime());
            tokenResponse.setStaffId(user.getStaffId());
            if (user.getCompanyId() != null) {
                tokenResponse.setCompanyId(user.getCompanyId());
            }
            tokenResponse.setUserName(user.getUsername());
            tokenResponse.setEmail(user.getEmail());
            tokenResponse.setRoles(user.getRoles());
            tokenResponse.setPermissions(user.getPermissions());
            return tokenResponse;

        } catch (CustomValidationException cve) {
            throw cve;
        } catch (Exception e) {
            log.warn("Token refresh failed", e);
            throw new CustomValidationException(HttpStatus.UNAUTHORIZED.value(), "Session expired, please login again.");
        }
    }
}
