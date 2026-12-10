package com.cargosetu.sms;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** Every SMS attempt; today's SENT rows decide the daily SIM cap. */
@Entity
@Table(name = "tblt_sms_log")
@Data
public class SmsLog {

    public enum Status { SENT, FAILED, CAP_REACHED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "phone_e164", nullable = false, length = 20)
    private String phoneE164;

    @Column(length = 30)
    private String purpose;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(length = 500)
    private String error;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
