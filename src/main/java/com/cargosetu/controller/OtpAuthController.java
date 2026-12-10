package com.cargosetu.controller;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.service.OtpService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Login with mobile number + OTP (public). Limits and messages: OtpService. */
@Slf4j
@RestController
@RequestMapping("/auth/otp")
@RequiredArgsConstructor
public class OtpAuthController {

    private final OtpService otpService;

    @PostMapping("/send")
    public ResponseEntity<Map<String, Object>> sendOtp(@RequestBody OtpSendRequest request, HttpServletRequest http) {
        return ResponseEntity.ok(otpService.sendLoginOtp(
                request.getMobileCountryCode(), request.getMobileNumber(), RateLimiter.clientIp(http)));
    }

    @PostMapping("/verify")
    public ResponseEntity<TokenResponse> verifyOtp(@RequestBody OtpVerifyRequest request) {
        return ResponseEntity.ok(otpService.verifyLoginOtp(
                request.getMobileCountryCode(), request.getMobileNumber(), request.getOtpCode()));
    }

    @Data
    public static class OtpSendRequest {
        private String mobileNumber;
        private String mobileCountryCode;
    }

    @Data
    public static class OtpVerifyRequest {
        private String mobileNumber;
        private String otpCode;
        private String mobileCountryCode;
    }
}
