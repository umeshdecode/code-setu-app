package com.cargosetu.quotation.repository;

import com.cargosetu.quotation.entity.CompanyChargeHead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CompanyChargeHeadRepository extends JpaRepository<CompanyChargeHead, Long> {

    List<CompanyChargeHead> findByCompanyIdOrderBySortOrderAsc(Integer companyId);

    Optional<CompanyChargeHead> findByCompanyIdAndChargeCode(Integer companyId, String chargeCode);

    /** Adds a row unless the company already has one for the code (unique key uk_company_charge_head). */
    @Modifying
    @Query(value = "INSERT IGNORE INTO tblm_company_charge_head (company_id, charge_code, label, sac_code, gst_rate, "
            + "rate_basis, default_rate, sort_order, is_active, updated_at) VALUES (:companyId, :code, :label, :sac, "
            + ":gst, :basis, :defaultRate, :sortOrder, :active, :updatedAt)", nativeQuery = true)
    int insertIgnore(@Param("companyId") Integer companyId, @Param("code") String code, @Param("label") String label,
                     @Param("sac") String sac, @Param("gst") BigDecimal gst, @Param("basis") String basis,
                     @Param("defaultRate") BigDecimal defaultRate, @Param("sortOrder") Integer sortOrder,
                     @Param("active") Boolean active, @Param("updatedAt") LocalDateTime updatedAt);
}
