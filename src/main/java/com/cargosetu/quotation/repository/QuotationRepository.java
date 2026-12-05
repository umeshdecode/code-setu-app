package com.cargosetu.quotation.repository;

import com.cargosetu.quotation.entity.Quotation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface QuotationRepository extends JpaRepository<Quotation, Long>, JpaSpecificationExecutor<Quotation> {

    Optional<Quotation> findByUuidAndIsDeleteFalse(String uuid);

    List<Quotation> findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(Long rootQuotationId);

    List<Quotation> findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(Long shiftingId);

    Optional<Quotation> findFirstByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(Long shiftingId);

    @Query("select coalesce(max(q.revisionNo), 0) from Quotation q where q.rootQuotationId = :rootId")
    int maxRevision(@Param("rootId") Long rootId);

    /** Sent quotations whose validity ended before {@code today} become EXPIRED. */
    @Modifying
    @Query("update Quotation q set q.status = 'EXPIRED', q.updatedAt = :now "
            + "where q.status = 'SENT' and q.validTill < :today and q.isDelete = false")
    int expireSent(@Param("today") LocalDate today, @Param("now") LocalDateTime now);
}
