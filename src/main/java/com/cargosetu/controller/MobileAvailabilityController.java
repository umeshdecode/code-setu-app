package com.cargosetu.controller;

import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.service.MobileOwnershipService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Lets the signup screen warn while the user types that a mobile number is already taken.
 * Public, answers only available yes/no with a message, and is limited per IP.
 */
@RestController
@RequestMapping("/auth/mobile")
@RequiredArgsConstructor
public class MobileAvailabilityController {

    static final int MAX_PER_HOUR = 60;

    private final MobileOwnershipService mobileOwnershipService;
    private final RateLimiter rateLimiter;

    @GetMapping("/available")
    public ResponseEntity<Map<String, Object>> available(@RequestParam(required = false) String code,
                                                         @RequestParam String number,
                                                         HttpServletRequest request) {
        if (!rateLimiter.tryAcquire("mobile-available:" + RateLimiter.clientIp(request), MAX_PER_HOUR, Duration.ofHours(1))) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", "Too many checks. Please try again later."));
        }
        Optional<String> problem = mobileOwnershipService.availability(code, number);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("available", problem.isEmpty());
        problem.ifPresent(m -> body.put("message", m));
        return ResponseEntity.ok(body);
    }
}
