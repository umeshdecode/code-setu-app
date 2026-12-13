package com.cargosetu.customer.entity;

import com.cargosetu.document.model.DocumentUpload;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "tblm_customers")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "firstname")
    private String firstName;

    @Column(name = "lastname")
    private String lastName;

    @Column(name = "mobile_no")
    private String mobileNo;

    @Column(name = "alternate_mobile_no")
    private String alternateMobileNo;

    /** Dial code of mobileNo, e.g. +91 (option list COUNTRY_DIAL_CODE). mobileNo holds the national number only. */
    @Column(name = "mobile_country_code", length = 6)
    private String mobileCountryCode;

    @Column(name = "alternate_mobile_country_code", length = 6)
    private String alternateMobileCountryCode;

    @Column(name = "email")
    private String email;

    @Column(name = "work_email")
    private String workEmail;

    @Column(name = "company_id")
    private Integer companyId;

    @Column(name = "uuid")
    private String uuid;

    @Column(name = "is_delete")
    private Boolean isDelete  = false;
    @Column(name = "createdbyid")
    private Long createdById;

    // ── Party profile (Phase B) ──────────────────────────────────────
    /** Customer code shown on documents, e.g. SM-R0001. Assigned once, never changes. */
    @Column(name = "customer_code", length = 30)
    private String customerCode;

    /** APP_LANGUAGE code (EN, HI) for messages sent to this customer; null means English. */
    @Column(name = "preferred_language", length = 10)
    private String preferredLanguage;

    /** Code from option list CUSTOMER_TYPE (e.g. INDIVIDUAL, BUSINESS). */
    @Column(name = "customer_type", length = 30)
    private String customerType;

    @Column(name = "display_name", length = 200)
    private String displayName;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "gstin", length = 15)
    private String gstin;

    @Column(name = "pan", length = 10)
    private String pan;

    /** GST state code of the billing address (from GSTIN or billing state). */
    @Column(name = "state_code", length = 2)
    private String stateCode;

    @Column(name = "contact_person", length = 150)
    private String contactPerson;

    @Column(name = "billing_address", length = 500)
    private String billingAddress;

    @Column(name = "billing_city", length = 100)
    private String billingCity;

    @Column(name = "billing_state", length = 100)
    private String billingState;

    @Column(name = "billing_pincode", length = 10)
    private String billingPincode;

    @Column(name = "credit_days")
    private Integer creditDays;

    /** Stored only; enforced at invoicing (Phase E). */
    @Column(name = "credit_limit")
    private Double creditLimit;

    /** Code from option list LR_PAYMENT_TERM. */
    @Column(name = "default_lr_payment_term", length = 30)
    private String defaultLrPaymentTerm;

    @Column(name = "notes", length = 1000)
    private String notes;

    /** Codes from option list PARTY_ROLE (consignor, consignee, billing party). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tblm_customer_role", joinColumns = @JoinColumn(name = "customer_id"))
    @Column(name = "role_code", length = 30)
    private Set<String> roles = new LinkedHashSet<>();

    /** Codes from option list CUSTOMER_TAG. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tblm_customer_tag", joinColumns = @JoinColumn(name = "customer_id"))
    @Column(name = "tag_code", length = 30)
    private Set<String> tags = new LinkedHashSet<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JsonIgnoreProperties("customer")
    private List<CustomerAddress> addresses = new ArrayList<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL,fetch = FetchType.LAZY)
    @JsonIgnoreProperties("customer")
    private List<Shifting> shiftings = new ArrayList<>();

    @OneToMany(mappedBy = "customer")
    private List<DocumentUpload> documentUploads = new ArrayList<>();
}
