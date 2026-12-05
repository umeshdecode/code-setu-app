package com.cargosetu.quotation.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A company's own settings for one CHARGE_HEAD option: its GST rate, SAC, default rate
 * and whether it appears on new quotations. Seeded from the option list's meta.
 */
@Entity
@Table(name = "tblm_company_charge_head",
        uniqueConstraints = @UniqueConstraint(name = "uk_company_charge_head", columnNames = {"company_id", "charge_code"}))
@Getter
@Setter
@NoArgsConstructor
public class CompanyChargeHead {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "charge_code", nullable = false, length = 50)
    private String chargeCode;
    /** Company's own name for the charge; null uses the option label. */
    @Column(name = "label", length = 150)
    private String label;
    @Column(name = "sac_code", length = 10)
    private String sacCode;
    @Column(name = "gst_rate")
    private BigDecimal gstRate;
    @Column(name = "rate_basis", length = 30)
    private String rateBasis;
    @Column(name = "default_rate")
    private BigDecimal defaultRate;
    @Column(name = "sort_order")
    private Integer sortOrder = 0;
    @Column(name = "is_active")
    private Boolean isActive = true;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
