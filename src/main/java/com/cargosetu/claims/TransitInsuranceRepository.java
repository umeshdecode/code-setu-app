package com.cargosetu.claims;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TransitInsuranceRepository extends JpaRepository<TransitInsurance, Long> {
    Optional<TransitInsurance> findByUuid(String uuid);

    List<TransitInsurance> findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(Integer companyId, Long shiftingId);

    List<TransitInsurance> findByCompanyIdAndInsuranceIdIn(Integer companyId, Collection<Long> ids);

    /** The company's last certificate, to suggest the same insurer and policy. */
    Optional<TransitInsurance> findFirstByCompanyIdOrderByInsuranceIdDesc(Integer companyId);
}
