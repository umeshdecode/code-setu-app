package com.cargosetu.controller;

import com.cargosetu.config.dto.TokenResponse;
import com.cargosetu.service.GoogleAuthService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Continue with Google". POST /auth/google logs in or signs up and returns our JWT plus
 * nextStep. /login and /signup are kept for older app builds and behave the same.
 */
@RestController
@RequestMapping("/auth/google")
@RequiredArgsConstructor
public class GoogleAuthController {

    private final GoogleAuthService googleAuthService;

    @PostMapping
    public ResponseEntity<TokenResponse> continueWithGoogle(@RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok(googleAuthService.continueWithGoogle(request.getIdToken()));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@RequestBody GoogleLoginRequest request) {
        return continueWithGoogle(request);
    }

    @PostMapping("/signup")
    public ResponseEntity<TokenResponse> signup(@RequestBody GoogleLoginRequest request) {
        return continueWithGoogle(request);
    }

    @Data
    public static class GoogleLoginRequest {
        private String idToken;
    }
}
