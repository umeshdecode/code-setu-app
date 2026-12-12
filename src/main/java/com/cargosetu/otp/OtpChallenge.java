package com.cargosetu.otp;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** One OTP sent to a number. The code itself is never stored, only its HMAC. */
@Entity
@Table(name = "tblt_otp_challenge")
@Data
public class OtpChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "phone_e164", nullable = false, length = 20)
    private String phoneE164;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OtpPurpose purpose;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    /** The signed-in user who asked to verify a new number (VERIFY_MOBILE only). */
    @Column(name = "staff_id")
    private Long staffId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** Wrong codes entered for this OTP. */
    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    /** Set when used, replaced by a newer OTP, or killed by too many wrong codes. */
    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "request_ip", length = 64)
    private String requestIp;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
