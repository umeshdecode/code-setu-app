package com.cargosetu.repo;

import com.cargosetu.model.CompanyBadge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CompanyBadgeRepository extends JpaRepository<CompanyBadge, Long> {
    List<CompanyBadge> findByCompanyIdOrderBySortOrderAscIdAsc(Integer companyId);

    void deleteByCompanyId(Integer companyId);
}
