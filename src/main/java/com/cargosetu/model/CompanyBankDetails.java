package com.cargosetu.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/** Bank account printed on invoices and quotations. One primary account per company. */
@Entity
@Table(name = "tblm_company_bank")
@Data
public class CompanyBankDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, unique = true)
    private Integer companyId;

    @Column(name = "bank_name", length = 150)
    private String bankName;

    @Column(name = "account_holder", length = 150)
    private String accountHolder;

    @Column(name = "account_no", length = 34)
    private String accountNo;

    @Column(name = "ifsc_code", length = 11)
    private String ifscCode;

    @Column(name = "branch_name", length = 150)
    private String branchName;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
