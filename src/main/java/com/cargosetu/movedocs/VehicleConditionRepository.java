package com.cargosetu.movedocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VehicleConditionRepository extends JpaRepository<VehicleCondition, Long> {
    Optional<VehicleCondition> findByUuid(String uuid);

    List<VehicleCondition> findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(Integer companyId, Long shiftingId);

    List<VehicleCondition> findByCompanyIdAndLrIdOrderByCreatedAtDesc(Integer companyId, Long lrId);

    List<VehicleCondition> findByCompanyIdAndReportIdIn(Integer companyId, Collection<Long> ids);
}
