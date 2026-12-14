package com.cargosetu.agreement;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Service agreement (Phase G6) between the company and the customer for a move or a job, with the
 * terms (AGREEMENT_CLAUSE, copied when made) and an electronic signature: drawn on the phone in
 * person, or on a public link the customer opens. The signature keeps who, when, from where, and a
 * SHA-256 fingerprint of what was signed.
 */
@Entity
@Table(name = "tbl_service_agreement")
@Getter
@Setter
@NoArgsConstructor
public class ServiceAgreement {
    public static final String PENDING = "PENDING";
    public static final String SIGNED = "SIGNED";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "agreement_id")
    private Long agreementId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "agreement_no", length = 30)
    private String agreementNo;
    @Column(name = "agreement_date")
    private LocalDate agreementDate;
    @Column(name = "quotation_id")
    private Long quotationId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "customer_id")
    private Long customerId;
    @Column(name = "customer_name", length = 150)
    private String customerName;
    @Column(name = "customer_phone", length = 20)
    private String customerPhone;
    @Column(name = "customer_email", length = 150)
    private String customerEmail;
    @Column(name = "customer_address", length = 500)
    private String customerAddress;
    @Column(name = "from_city", length = 100)
    private String fromCity;
    @Column(name = "to_city", length = 100)
    private String toCity;
    @Column(name = "service_date")
    private LocalDate serviceDate;
    /** JSON list of {description, amount} lines of the work agreed. */
    @Lob
    @Column(name = "scope_json", columnDefinition = "TEXT")
    private String scopeJson;
    @Column(name = "total_amount", precision = 14, scale = 2)
    private BigDecimal totalAmount;
    @Column(name = "advance_amount", precision = 14, scale = 2)
    private BigDecimal advanceAmount;
    @Column(name = "payment_terms", length = 1000)
    private String paymentTerms;
    /** JSON list of {code, title, text}, copied from AGREEMENT_CLAUSE when made. */
    @Lob
    @Column(name = "clauses_json", columnDefinition = "TEXT")
    private String clausesJson;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "sign_token", length = 64, unique = true)
    private String signToken;
    @Column(name = "token_expires_at")
    private LocalDateTime tokenExpiresAt;
    /** LINK (customer signed on the public page) or IN_PERSON (signed on the staff phone). */
    @Column(name = "sign_method", length = 20)
    private String signMethod;
    @Column(name = "signer_name", length = 150)
    private String signerName;
    @Column(name = "signed_at")
    private LocalDateTime signedAt;
    @Column(name = "signer_ip", length = 64)
    private String signerIp;
    @Column(name = "signer_agent", length = 300)
    private String signerAgent;
    @Column(name = "signature_key", length = 500)
    private String signatureKey;
    @Column(name = "content_hash", length = 64)
    private String contentHash;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
