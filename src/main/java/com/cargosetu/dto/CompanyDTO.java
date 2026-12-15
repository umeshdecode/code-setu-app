package com.cargosetu.dto;


import com.cargosetu.model.Company;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompanyDTO {

    private Integer companyId;

    @NotBlank(message = "Company name is required")
    @Size(max = 150)
    private String companyName;

    @NotBlank(message = "Company email is required")
    @Email(message = "Invalid email format")
    @Size(max = 150)
    private String companyEmail;

    @NotNull(message = "Whatsapp number is required")
    @Digits(integer = 15, fraction = 0)
    private Long whatsappNumber;

    @NotNull(message = "Primary contact number is required")
    @Digits(integer = 15, fraction = 0)
    private Long contactNo1;

    @Digits(integer = 15, fraction = 0)
    private Long contactNo2;

    @Size(max = 20)
    private String landlineNo;

    @Size(max = 20)
    private String tollFreeNumber;

    /** Optional; validated when present. */
    @Pattern(regexp = "^$|[A-Z]{5}[0-9]{4}[A-Z]{1}", message = "Invalid PAN format")
    private String panNumber;

    /** Optional (unregistered businesses have none); validated when present. */
    @Pattern(
            regexp = "^$|[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}",
            message = "Invalid GST format"
    )
    private String gstNumber;

    @NotBlank(message = "Address is required")
    @Size(max = 300)
    private String address;

    @NotBlank(message = "Country is required")
    @Size(max = 100)
    private String country;

    @NotBlank(message = "State is required")
    @Size(max = 100)
    private String state;

    @NotBlank(message = "City is required")
    @Size(max = 100)
    private String city;

    @Size(max = 100)
    private String branch;

    @Size(max = 100)
    private String mainBranch;

    private String companyUUID;
    private String companyNameFirst;
    private String companyNameRest;
    private String logoBase64;
    private String sealBase64;
    private String website;

    // ── Business profile ─────────────────────────────────────────────
    private String businessType;
    @Size(max = 200)
    private String legalName;
    @Size(max = 200)
    private String tradeName;
    private String gstRegType;
    /** Read-only: derived from GSTIN or state. */
    private String stateCode;
    @Pattern(regexp = "^$|[1-9][0-9]{5}", message = "Invalid pincode")
    private String pincode;
    private String gtaTaxMode;
    @Size(max = 30)
    private String udyamNo;
    @Pattern(regexp = "^$|[a-zA-Z0-9._-]{2,256}@[a-zA-Z]{2,64}", message = "Invalid UPI ID")
    private String upiId;
    @Pattern(regexp = "^$|#[0-9A-Fa-f]{6}", message = "Brand colour must look like #1A73E8")
    private String brandColor;
    /** DOCUMENT_LANGUAGE code: EN, HI or BILINGUAL. */
    private String documentLanguage;
    @Size(max = 200)
    private String tagline;
    /** WATERMARK_MODE code: NONE, LOGO or COPY. */
    private String watermarkMode;
    /** Header badges (COMPANY_BADGE). null on update = unchanged; an empty list removes them all. */
    private java.util.List<CompanyBadgeDTO> badges;

    /** Multipart forms can't send an empty list: true with no badges removes them all. */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private Boolean clearBadges;

    /** Badges to save: null = unchanged, empty = remove all. */
    public java.util.List<CompanyBadgeDTO> badgesToSave() {
        if (badges != null) return badges;
        return Boolean.TRUE.equals(clearBadges) ? java.util.List.of() : null;
    }
    @Size(max = 2000)
    private String defaultTerms;
    @Size(max = 150)
    private String signatoryName;
    @Size(max = 100)
    private String signatoryDesignation;
    private String signatureBase64;
    /** Read-only: modules enabled for this company's business type. */
    @Builder.Default
    private List<String> enabledModules = new ArrayList<>();
    /** Read-only: true once GST/legal, address, bank and branding are filled in. */
    private Boolean profileComplete;
    private List<String> missingProfileItems;
    @Builder.Default
    private List<CompanyAssetDTO> assets = new ArrayList<>();

    private String bankName ="";
    private String accountHolder = "";
    private String accountNo = "";
    private String ifscCode = "";
    private String bankBranch = "";

    @JsonProperty("isActive")
    private boolean isActive;

    public static CompanyDTO from(Company c,
                                  String logoBase64, String sealBase64) {
        String name = c.getCompanyName() != null ? c.getCompanyName().trim() : "";
        int spaceIdx = name.indexOf(' ');
        String first = spaceIdx > 0 ? name.substring(0, spaceIdx) : name;
        String rest  = spaceIdx > 0 ? name.substring(spaceIdx)    : "";

        return CompanyDTO.builder()
                .companyName(name)
                .companyNameFirst(first)
                .companyNameRest(rest)
                .address(c.getAddress())
                .city(c.getCity())
                .state(c.getState())
                .contactNo1(c.getContactNo1())
                .contactNo2(c.getContactNo2())
                .landlineNo(c.getLandlineNo())
                .tollFreeNumber(c.getTollFreeNumber())
                .companyEmail(c.getCompanyEmail())
                .whatsappNumber(c.getWhatsappNumber())
                .panNumber(c.getPanNumber())
                .gstNumber(c.getGstNumber())
                .branch(c.getBranch())
                .logoBase64(logoBase64)
                .sealBase64(sealBase64)
                .website(c.getWebsite())
                .businessType(c.getBusinessType())
                .legalName(c.getLegalName())
                .tradeName(c.getTradeName())
                .gstRegType(c.getGstRegType())
                .stateCode(c.getStateCode())
                .pincode(c.getPincode())
                .gtaTaxMode(c.getGtaTaxMode())
                .udyamNo(c.getUdyamNo())
                .upiId(c.getUpiId())
                .brandColor(c.getBrandColor())
                .documentLanguage(c.getDocumentLanguage())
                .tagline(c.getTagline())
                .watermarkMode(c.getWatermarkMode())
                .defaultTerms(c.getDefaultTerms())
                .signatoryName(c.getSignatoryName())
                .signatoryDesignation(c.getSignatoryDesignation())
                .build();
    }
}

