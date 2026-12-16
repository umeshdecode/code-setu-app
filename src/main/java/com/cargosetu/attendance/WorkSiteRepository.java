package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WorkSiteRepository extends JpaRepository<WorkSite, Long> {
    List<WorkSite> findByCompanyIdAndIsActiveTrueOrderByNameAsc(Integer companyId);
}
