package com.cargosetu.config.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.Map;
import java.util.Set;

@Data
@NoArgsConstructor
public class TokenResponse {
    private String accessToken;
    private String tokenType = "Bearer ";
    private Long expiresIn;

    private Long staffId;
    private Integer companyId;
    private String userName;
    private String email;
    private Set<String> roles;
    private Set<String> permissions;
    private Map<String, Set<String>> moduleRights;

    /**
     * Google login only: what the app shows next. ADD_MOBILE (no usable mobile yet, verify one
     * by OTP), COMPANY_SETUP (no company yet) or HOME.
     */
    private String nextStep;

    /** APP_LANGUAGE code the user chose (EN, HI), or null when not chosen yet (apps then use the phone language). */
    private String preferredLanguage;

    public TokenResponse(String accessToken, Long expiresIn) {
        this.accessToken = accessToken;
        this.expiresIn = expiresIn;
    }
}
