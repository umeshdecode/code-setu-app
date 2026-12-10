package com.cargosetu.otp;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Settings under app.auth.otp.*; defaults are the values agreed in the login plan. */
@Data
@Component
@ConfigurationProperties(prefix = "app.auth.otp")
public class OtpProperties {
    /** Return the code in the send response (local development only). */
    private boolean mock = false;
    private int length = 6;
    private int expiryMinutes = 5;
    /** Wrong codes allowed per OTP before it stops working. */
    private int maxAttempts = 5;
    private int resendSeconds = 60;
    private int maxPer15Minutes = 3;
    private int maxPerDay = 10;
    private int maxPerIpPerHour = 20;
    /** Wrong codes for one number within 24 hours that lock OTP login for {@link #lockMinutes}. */
    private int lockAfterWrong = 10;
    private int lockMinutes = 60;
    /** HMAC key for stored codes (OTP_SECRET); falls back to the JWT secret when blank. */
    private String secret = "";
    /** Numbers (+91...) that get {@link #testCode} without an SMS. Empty in production. */
    private List<String> testNumbers = new ArrayList<>();
    private String testCode = "";
}
