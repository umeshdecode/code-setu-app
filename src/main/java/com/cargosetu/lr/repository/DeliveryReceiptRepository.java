package com.cargosetu.lr.repository;

import com.cargosetu.lr.entity.DeliveryReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeliveryReceiptRepository extends JpaRepository<DeliveryReceipt, Long> {
    Optional<DeliveryReceipt> findByUuid(String uuid);

    List<DeliveryReceipt> findByCompanyIdAndLrIdOrderByCreatedAtDesc(Integer companyId, Long lrId);

    List<DeliveryReceipt> findByCompanyIdAndReceiptIdIn(Integer companyId, Collection<Long> ids);
}
