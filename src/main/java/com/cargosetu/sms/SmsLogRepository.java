package com.cargosetu.sms;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;

public interface SmsLogRepository extends JpaRepository<SmsLog, Long> {

    long countByProviderAndStatusAndCreatedAtGreaterThanEqual(String provider, SmsLog.Status status, LocalDateTime from);
}
