package com.cargosetu.agreement;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class ServiceAgreementData {
    private String uuid;
    private String agreementNo;
    private LocalDate agreementDate;
    /** Make from a quotation ({@code quotationUuid}) or a move ({@code shiftingId}). */
    private String quotationUuid;
    private String quotationNo;
    private Long shiftingId;
    private String customerName;
    private String customerPhone;
    private String customerEmail;
    private String customerAddress;
    private String fromCity;
    private String toCity;
    private LocalDate serviceDate;
    private List<ScopeLine> scope = new ArrayList<>();
    private BigDecimal totalAmount;
    private BigDecimal advanceAmount;
    private String paymentTerms;
    private List<Clause> clauses = new ArrayList<>();
    private String status;
    private String statusLabel;
    private String signMethod;
    private String signerName;
    private LocalDateTime signedAt;
    private String signerIp;
    private String contentHash;
    private boolean signed;
    /** The open signing link, while waiting for the customer. */
    private String signUrl;
    private LocalDateTime signUrlExpiresAt;
    private String cancelNote;
    private String customerLanguage;
    private LocalDateTime createdAt;

    @Data
    public static class ScopeLine {
        private String description;
        private BigDecimal amount;
    }

    @Data
    public static class Clause {
        private String code;
        private String title;
        private String text;
    }

    /** Body of POST /service-agreement/{uuid}/send-link. */
    @Data
    public static class LinkRequest {
        private Integer validDays;
    }

    /** What the customer's page shows (public, no login). */
    @Data
    public static class PublicView {
        private String state;
        private String companyName;
        private String companyPhone;
        private String agreementNo;
        private LocalDate agreementDate;
        private String customerName;
        private String fromCity;
        private String toCity;
        private LocalDate serviceDate;
        private List<ScopeLine> scope = new ArrayList<>();
        private BigDecimal totalAmount;
        private BigDecimal advanceAmount;
        private String paymentTerms;
        private List<Clause> clauses = new ArrayList<>();
        private String signerName;
        private LocalDateTime signedAt;
    }

    /** Body of POST /public/agreement/{token}/sign. */
    @Data
    public static class PublicSign {
        private String name;
        /** PNG drawn on the page, as a data URL or plain base64. */
        private String signature;
        private Boolean agree;
    }
}
