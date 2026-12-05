package com.cargosetu.repo;

import com.cargosetu.model.CompanyBankDetails;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CompanyBankDetailsRepository extends JpaRepository<CompanyBankDetails, Long> {
    Optional<CompanyBankDetails> findByCompanyId(Integer companyId);
}
