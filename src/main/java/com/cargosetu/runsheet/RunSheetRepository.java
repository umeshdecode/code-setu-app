package com.cargosetu.runsheet;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RunSheetRepository extends JpaRepository<RunSheet, Long>, JpaSpecificationExecutor<RunSheet> {
    Optional<RunSheet> findByUuid(String uuid);

    List<RunSheet> findByCompanyIdAndRunSheetIdIn(Integer companyId, Collection<Long> ids);

    /** LR ids already on an open run sheet of the company. */
    @Query("select s.lrId from RunSheet r join r.stops s where r.companyId = :companyId and r.status = 'OPEN'")
    List<Long> openLrIds(@Param("companyId") Integer companyId);
}
