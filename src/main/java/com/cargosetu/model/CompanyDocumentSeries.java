package com.cargosetu.model;

import com.cargosetu.model.enums.DocumentType;
import jakarta.persistence.*;
import lombok.Data;

/**
 * Number series for one document type of one company in one financial year,
 * e.g. INV/26-27/0042. {@code nextNo} is the number the next document will get.
 */
@Entity
@Table(name = "tblm_doc_series",
        uniqueConstraints = @UniqueConstraint(name = "uk_doc_series_company_type_fy",
                columnNames = {"company_id", "doc_type", "financial_year"}))
@Data
public class CompanyDocumentSeries {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Integer companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "doc_type", nullable = false, length = 30)
    private DocumentType docType;

    @Column(name = "prefix", nullable = false, length = 20)
    private String prefix;

    /** Indian financial year label, e.g. "26-27" for Apr 2026 to Mar 2027. */
    @Column(name = "financial_year", nullable = false, length = 5)
    private String financialYear;

    @Column(name = "next_no", nullable = false)
    private Long nextNo = 1L;

    @Column(name = "pad_length", nullable = false)
    private Integer padLength = 4;
}
