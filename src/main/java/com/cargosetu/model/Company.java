package com.cargosetu.model;

import com.cargosetu.model.enums.BusinessType;
import com.cargosetu.model.enums.GstRegistrationType;
import com.cargosetu.model.enums.GtaTaxMode;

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

    private String website;

    // ── Business profile (Phase A onboarding) ────────────────────────────
    @Enumerated(EnumType.STRING)
    @Column(name = "business_type", length = 30)
    private BusinessType businessType = BusinessType.PACKERS_MOVERS;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "trade_name", length = 200)
    private String tradeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "gst_reg_type", length = 20)
    private GstRegistrationType gstRegType;

    /** Two-digit GST state code, derived from GSTIN or state name. */
    @Column(name = "state_code", length = 2)
    private String stateCode;

    @Column(name = "pincode", length = 10)
    private String pincode;

    @Enumerated(EnumType.STRING)
    @Column(name = "gta_tax_mode", length = 20)
    private GtaTaxMode gtaTaxMode;

    @Column(name = "udyam_no", length = 30)
    private String udyamNo;

    @Column(name = "upi_id", length = 100)
    private String upiId;

    @Column(name = "brand_color", length = 9)
    private String brandColor;

    @Column(name = "default_terms", length = 2000)
    private String defaultTerms;

    @Column(name = "signatory_name", length = 150)
    private String signatoryName;

    @Column(name = "signatory_designation", length = 100)
    private String signatoryDesignation;

    public Company() {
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
        this.defaultTerms = companyDto.getDefaultTerms();
        this.signatoryName = companyDto.getSignatoryName();
        this.signatoryDesignation = companyDto.getSignatoryDesignation();
    }

}
