package com.cargosetu.otp;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, Long> {

    Optional<OtpChallenge> findFirstByPhoneE164AndPurposeAndConsumedAtIsNullOrderByIdDesc(String phoneE164, OtpPurpose purpose);

    Optional<OtpChallenge> findFirstByPhoneE164OrderByIdDesc(String phoneE164);

    long countByPhoneE164AndCreatedAtGreaterThanEqual(String phoneE164, LocalDateTime from);

    List<OtpChallenge> findByPhoneE164AndCreatedAtGreaterThanEqual(String phoneE164, LocalDateTime from);

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE OtpChallenge c SET c.consumedAt = :now WHERE c.phoneE164 = :phone AND c.purpose = :purpose AND c.consumedAt IS NULL")
    int consumeOpen(@Param("phone") String phoneE164, @Param("purpose") OtpPurpose purpose, @Param("now") LocalDateTime now);

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("DELETE FROM OtpChallenge c WHERE c.createdAt < :before")
    int deleteOlderThan(@Param("before") LocalDateTime before);
}
