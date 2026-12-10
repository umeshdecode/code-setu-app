package com.cargosetu.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.dto.StaffDTO;
import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.service.OtpService;
import com.cargosetu.utils.BaseURL;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * A signed-in user sets or changes their mobile number by proving it with an OTP
 * (Google sign-ups, users whose number was a duplicate).
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/staff/myprofile/mobile")
@RequiredArgsConstructor
public class MobileVerificationController {

    private final OtpService otpService;

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/send-otp")
    public Map<String, Object> sendOtp(@AuthenticationPrincipal LoggedInUser user,
                                       @RequestBody MobileRequest request, HttpServletRequest http) {
        return otpService.sendVerifyOtp(user == null ? null : user.getStaffId(),
                request.getMobileCountryCode(), request.getMobileNumber(), RateLimiter.clientIp(http));
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/verify")
    public GenericDataDTO verify(@AuthenticationPrincipal LoggedInUser user, @RequestBody MobileRequest request) {
        StaffDTO staff = otpService.verifyMobile(user == null ? null : user.getStaffId(),
                request.getMobileCountryCode(), request.getMobileNumber(), request.getOtpCode());
        GenericDataDTO dto = new GenericDataDTO();
        dto.setData(staff);
        dto.setResponseCode(HttpStatus.OK.value());
        dto.setResponseMessege("Mobile number verified");
        return dto;
    }

    @Data
    public static class MobileRequest {
        private String mobileCountryCode;
        private String mobileNumber;
        private String otpCode;
    }
}
