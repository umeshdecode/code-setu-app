package com.cargosetu.movedocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GoodsDeclarationRepository extends JpaRepository<GoodsDeclaration, Long> {
    Optional<GoodsDeclaration> findByUuid(String uuid);

    List<GoodsDeclaration> findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(Integer companyId, Long shiftingId);

    List<GoodsDeclaration> findByCompanyIdAndDeclarationIdIn(Integer companyId, Collection<Long> ids);
}
