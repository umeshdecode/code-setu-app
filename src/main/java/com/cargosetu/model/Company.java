package com.cargosetu.model;


import com.cargosetu.abstracts.AbstractModel;
import com.cargosetu.dto.CompanyDTO;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

@Entity
@Table(name = "tblmcompany")
@Data
public class Company extends AbstractModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer companyId;

    @NotBlank
    @Column(name = "company_name", nullable = false, length = 150)
    private String companyName;

    @NotBlank
    @Email
    @Column(name = "company_email", nullable = false, unique = true, length = 150)
    private String companyEmail;

    @NotNull
    @Column(name = "whatsapp_number", nullable = false)
    private Long whatsappNumber;

    @NotNull
    @Column(name = "contact_no_1", nullable = false)
    private Long contactNo1;

    /**
     * contact_no_1 in one comparable form (e.g. +919876543210); unique across companies.
     * NULL for deleted companies and flagged duplicates. Set by MobileOwnershipService.
     */
    @Column(name = "contact_e164", length = 20)
    private String contactE164;

    /** True when contact_no_1 was a duplicate of another company's number and must be changed. */
    @Column(name = "contact_needs_update")
    private Boolean contactNeedsUpdate = false;

    @Column(name = "contact_no_2")
    private Long contactNo2;

    @Column(name = "landline_no")
    private String landlineNo;

    @Column(name = "toll_free_number")
    private String tollFreeNumber;

    @Size(max = 10)
    @Column(name = "pan_number", length = 10)
    private String panNumber;

    /** Optional: unregistered movers and transporters have no GSTIN. */
    @Size(max = 15)
    @Column(name = "gst_number", length = 15)
    private String gstNumber;

    @NotBlank
    @Column(name = "address", nullable = false, length = 300)
    private String address;

    @NotBlank
    @Column(name = "country", nullable = false, length = 100)
    private String country;

    @NotBlank
    @Column(name = "state", nullable = false, length = 100)
    private String state;

    @NotBlank
    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Column(name = "branch", length = 100)
    private String branch;

    @Column(name = "main_branch", length = 100)
    private String mainBranch;

    @Column(name = "company_uuid")
    @JsonProperty("company_uuid")
    private String companyUUID;
    @Column(name = "created_by_id")
    private Long createdById;
    /** The owner admin: cannot be removed or demoted, and alone can remove other admins. */
    @Column(name = "owner_staff_id")
    private Long ownerStaffId;

    private String website;

    // ── Business profile (Phase A onboarding) ────────────────────────────
    /** Code from option list BUSINESS_TYPE (e.g. PACKERS_MOVERS, TRANSPORT, BOTH). */
    @Column(name = "business_type", length = 30)
    private String businessType;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "trade_name", length = 200)
    private String tradeName;

    /** Code from option list GST_REG_TYPE. */
    @Column(name = "gst_reg_type", length = 20)
    private String gstRegType;

    /** Two-digit GST state code, derived from GSTIN or state name. */
    @Column(name = "state_code", length = 2)
    private String stateCode;

    @Column(name = "pincode", length = 10)
    private String pincode;

    /** Code from option list GTA_TAX_MODE; only for businesses that carry freight. */
    @Column(name = "gta_tax_mode", length = 20)
    private String gtaTaxMode;

    @Column(name = "udyam_no", length = 30)
    private String udyamNo;

    @Column(name = "upi_id", length = 100)
    private String upiId;

    @Column(name = "brand_color", length = 9)
    private String brandColor;

    /** Code from option list DOCUMENT_LANGUAGE (EN, HI, BILINGUAL): the language of printed PDFs. */
    @Column(name = "document_language", length = 20)
    private String documentLanguage;

    /** One line under the company name on documents, e.g. "Trusted movers since 2005". */
    @Column(name = "tagline", length = 200)
    private String tagline;

    /** Code from option list WATERMARK_MODE (NONE, LOGO, COPY). */
    @Column(name = "watermark_mode", length = 20)
    private String watermarkMode;

    @Column(name = "default_terms", length = 2000)
    private String defaultTerms;

    @Column(name = "signatory_name", length = 150)
    private String signatoryName;

    @Column(name = "signatory_designation", length = 100)
    private String signatoryDesignation;

    /** Days a new quotation stays valid; null uses QUOTATION_RULE VALIDITY_DAYS. */
    @Column(name = "quotation_validity_days")
    private Integer quotationValidityDays;

    /** Days a customer has to pay an invoice when they have no credit days; null uses INVOICE_RULE DEFAULT_DUE_DAYS. */
    @Column(name = "invoice_due_days")
    private Integer invoiceDueDays;

    /** Terms printed on invoices; null uses INVOICE_RULE DEFAULT_TERMS. */
    @Column(name = "invoice_terms", columnDefinition = "TEXT")
    private String invoiceTerms;

    /** AATO_BAND option code: aggregate yearly turnover band (SAC digits, e-invoice). */
    @Column(name = "aato_band", length = 20)
    private String aatoBand;

    public Company() {
    }

    /** A deleted or flagged company never holds a number, so it can be used again. */
    @PrePersist
    @PreUpdate
    private void releaseContactKey() {
        if (Boolean.TRUE.equals(getIsDeleted()) || Boolean.TRUE.equals(contactNeedsUpdate)) {
            contactE164 = null;
        }
    }
    public Company(CompanyDTO companyDto) {
        if (companyDto == null) return;

        this.companyId = companyDto.getCompanyId();
        this.companyName = companyDto.getCompanyName();
        this.companyEmail = companyDto.getCompanyEmail();
        this.whatsappNumber = companyDto.getWhatsappNumber();
        this.contactNo1 = companyDto.getContactNo1();
        this.contactNo2 = companyDto.getContactNo2();
        this.landlineNo = companyDto.getLandlineNo();
        this.tollFreeNumber = companyDto.getTollFreeNumber();
        this.panNumber = companyDto.getPanNumber();
        this.gstNumber = companyDto.getGstNumber();
        this.address = companyDto.getAddress();
        this.country = companyDto.getCountry();
        this.state = companyDto.getState();
        this.city = companyDto.getCity();
        this.branch = companyDto.getBranch();
        this.mainBranch = companyDto.getMainBranch();
        this.website = companyDto.getWebsite();
        this.businessType = companyDto.getBusinessType();
        this.legalName = companyDto.getLegalName();
        this.tradeName = companyDto.getTradeName();
        this.gstRegType = companyDto.getGstRegType();
        this.pincode = companyDto.getPincode();
        this.gtaTaxMode = companyDto.getGtaTaxMode();
        this.udyamNo = companyDto.getUdyamNo();
        this.upiId = companyDto.getUpiId();
        this.brandColor = companyDto.getBrandColor();
        this.documentLanguage = companyDto.getDocumentLanguage();
        this.tagline = companyDto.getTagline();
        this.watermarkMode = companyDto.getWatermarkMode();
        this.defaultTerms = companyDto.getDefaultTerms();
        this.signatoryName = companyDto.getSignatoryName();
        this.signatoryDesignation = companyDto.getSignatoryDesignation();
    }

}
