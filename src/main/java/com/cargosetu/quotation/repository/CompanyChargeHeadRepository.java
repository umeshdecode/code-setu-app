package com.cargosetu.quotation.repository;

import com.cargosetu.quotation.entity.CompanyChargeHead;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CompanyChargeHeadRepository extends JpaRepository<CompanyChargeHead, Long> {

    List<CompanyChargeHead> findByCompanyIdOrderBySortOrderAsc(Integer companyId);

    Optional<CompanyChargeHead> findByCompanyIdAndChargeCode(Integer companyId, String chargeCode);
}
