package com.cargosetu.agreement;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ServiceAgreementRepository extends JpaRepository<ServiceAgreement, Long>, JpaSpecificationExecutor<ServiceAgreement> {
    Optional<ServiceAgreement> findByUuid(String uuid);

    Optional<ServiceAgreement> findBySignToken(String signToken);

    List<ServiceAgreement> findByCompanyIdAndAgreementIdIn(Integer companyId, Collection<Long> ids);

    List<ServiceAgreement> findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(Integer companyId, Long shiftingId);
}
