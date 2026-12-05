package com.cargosetu.repo;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.model.enums.DocumentType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CompanyDocumentSeriesRepository extends JpaRepository<CompanyDocumentSeries, Long> {

    List<CompanyDocumentSeries> findByCompanyIdAndFinancialYearOrderByDocTypeAsc(Integer companyId, String financialYear);

    Optional<CompanyDocumentSeries> findByCompanyIdAndDocTypeAndFinancialYear(
            Integer companyId, DocumentType docType, String financialYear);

    /** Row lock so two documents saved at the same time never get the same number. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CompanyDocumentSeries s where s.companyId = :companyId "
            + "and s.docType = :docType and s.financialYear = :fy")
    Optional<CompanyDocumentSeries> lockSeries(@Param("companyId") Integer companyId,
                                               @Param("docType") DocumentType docType,
                                               @Param("fy") String financialYear);

    /** Latest series of a type for a company, used to carry the prefix into a new financial year. */
    Optional<CompanyDocumentSeries> findFirstByCompanyIdAndDocTypeOrderByFinancialYearDesc(
            Integer companyId, DocumentType docType);
}
