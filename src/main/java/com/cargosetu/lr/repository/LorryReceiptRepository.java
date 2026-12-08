package com.cargosetu.lr.repository;

import com.cargosetu.lr.entity.LorryReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LorryReceiptRepository extends JpaRepository<LorryReceipt, Long>, JpaSpecificationExecutor<LorryReceipt> {
    Optional<LorryReceipt> findByUuidAndIsDeleteFalse(String uuid);

    List<LorryReceipt> findByLrIdIn(Collection<Long> ids);

    List<LorryReceipt> findByQuotationIdAndIsDeleteFalse(Long quotationId);

    List<LorryReceipt> findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(Long shiftingId);
}
