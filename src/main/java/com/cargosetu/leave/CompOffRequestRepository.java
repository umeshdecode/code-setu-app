package com.cargosetu.leave;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CompOffRequestRepository extends JpaRepository<CompOffRequest, Long> {
    List<CompOffRequest> findByStaffIdOrderByRequestIdDesc(Long staffId);

    List<CompOffRequest> findByCompanyIdOrderByRequestIdDesc(Integer companyId);

    List<CompOffRequest> findByStaffIdAndStatusIn(Long staffId, Collection<String> statuses);
}
