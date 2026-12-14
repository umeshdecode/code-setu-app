package com.cargosetu.claims;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DamageClaimRepository extends JpaRepository<DamageClaim, Long>, JpaSpecificationExecutor<DamageClaim> {
    Optional<DamageClaim> findByUuid(String uuid);

    List<DamageClaim> findByCompanyIdAndClaimIdIn(Integer companyId, Collection<Long> ids);
}
