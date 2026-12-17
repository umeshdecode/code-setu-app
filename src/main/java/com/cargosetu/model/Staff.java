package com.cargosetu.model;

import com.cargosetu.abstracts.AbstractModel;
import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "tblm_staff")
@Data
public class Staff extends AbstractModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "staff_id")
    private Long staffId;

    @Column(name = "uuid",nullable = false,unique = true)
    private String uuid; // unique for each user or staff

    @Column(name = "user_name",nullable = false)
    private String userName;

    private String firstName;

    private String lastName;

    private String mobileNumber;

    private String mobileCode;

    /**
     * Mobile in one comparable form (e.g. +919876543210); unique across users.
     * NULL for deleted users and for users whose number was a duplicate (see
     * {@link #mobileNeedsUpdate}), so the unique index allows them. Set by MobileOwnershipService.
     */
    @Column(name = "mobile_e164", length = 20)
    private String mobileE164;

    /** True when this user's number was taken by another account and they must enter a new one. */
    @Column(name = "mobile_needs_update")
    private Boolean mobileNeedsUpdate = false;

    /** Google account id ("sub" claim) linked to this user; unique. */
    @Column(name = "google_sub", length = 64)
    private String googleSub;

    /** True once the user proved this mobile with an OTP; reset when the number changes. */
    @Column(name = "mobile_verified")
    private Boolean mobileVerified = false;

    private String email;

    private String password;

    @ManyToMany(fetch = FetchType.LAZY)

    @JoinTable(
            name = "tblm_user_roles",
            joinColumns = @JoinColumn(name = "staff_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private Set<Role> roles = new HashSet<>();

    @Column(name = "staff_type", length = 100)
    private String staffType; // SUPERADMIN, COMPANY_ADMIN, MANAGER, DRIVER, ACCOUNTANT

    /** APP_LANGUAGE code (EN, HI): the language this user runs the apps in. null = not chosen yet. */
    @Column(name = "preferred_language", length = 10)
    private String preferredLanguage;

    @Column(name = "profile_image_url")
    private String profileImageUrl;

    @Column(name = "alternate_mobile")
    private String alternateMobile;

    @Column(name = "address_line")
    private String address;

    @Column(name = "city")
    private String city;

    @Column(name = "state")
    private String state;

    @Column(name = "pincode")
    private String pincode;

    @Column(name = "license_number")
    private String licenseNumber;

    @Column(name = "license_expiry_date")
    private LocalDate licenseExpiryDate;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "failed_login_attempts")
    private Integer failedLoginAttempts = 0;

    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;

    @Column(name = "previous_password")
    private String previousPassword;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @Column(name = "company_id")
    private Integer companyId;

    private Integer salary;

    // ── Job profile (staff management S1) ─────────────────────────────────────
    /** Company employee code, e.g. ACV-E0001 (DOCUMENT_TYPE EMPLOYEE series). */
    @Column(name = "employee_code", length = 30)
    private String employeeCode;
    /** DESIGNATION option code (OWNER, ACCOUNTANT, DRIVER, PACKER ...). */
    @Column(name = "designation_code", length = 50)
    private String designationCode;
    /** EMPLOYMENT_TYPE option code. */
    @Column(name = "employment_type", length = 30)
    private String employmentType;
    /** PAY_TYPE option code. */
    @Column(name = "pay_type", length = 30)
    private String payType;
    @Column(name = "joining_date")
    private LocalDate joiningDate;
    @Column(name = "confirmation_date")
    private LocalDate confirmationDate;
    @Column(name = "exit_date")
    private LocalDate exitDate;
    /** EXIT_REASON option code. */
    @Column(name = "exit_reason", length = 50)
    private String exitReason;
    @Column(name = "exit_note", length = 500)
    private String exitNote;
    /** EMPLOYMENT_STATUS option code: ACTIVE, ON_NOTICE, EXITED. null = ACTIVE (rows from before S1). */
    @Column(name = "employment_status", length = 20)
    private String employmentStatus;
    /** Staff this person reports to (same company); drives the TEAM permission scope. */
    @Column(name = "reporting_manager_id")
    private Long reportingManagerId;
    /** branch.branch_id; drives the BRANCH permission scope. */
    @Column(name = "branch_id")
    private Long branchId;
    /** tblm_shift.shift_id; null = the company's default shift. */
    @Column(name = "shift_id")
    private Long shiftId;
    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;
    @Column(name = "gender", length = 20)
    private String gender;
    @Column(name = "blood_group", length = 10)
    private String bloodGroup;
    @Column(name = "emergency_contact_name", length = 150)
    private String emergencyContactName;
    @Column(name = "emergency_contact_phone", length = 20)
    private String emergencyContactPhone;
    @Column(name = "permanent_address", length = 500)
    private String permanentAddress;

    // ── Private details: only for STAFF_PII_VIEW holders and the person themself ──
    @Column(name = "bank_account_holder", length = 150)
    private String bankAccountHolder;
    @Column(name = "bank_account_number", length = 40)
    private String bankAccountNumber;
    @Column(name = "bank_ifsc", length = 20)
    private String bankIfsc;
    @Column(name = "bank_name", length = 150)
    private String bankName;
    @Column(name = "upi_id", length = 100)
    private String upiId;
    @Column(name = "pan_number", length = 15)
    private String panNumber;
    /** Only the last 4 digits of Aadhaar are kept. */
    @Column(name = "aadhaar_last4", length = 4)
    private String aadhaarLast4;
    @Column(name = "uan_number", length = 20)
    private String uanNumber;
    @Column(name = "esic_number", length = 20)
    private String esicNumber;

    public Staff(){
    }

    /** A deleted or flagged user never holds a number, so it can be used again. */
    @PrePersist
    @PreUpdate
    private void releaseMobileKey() {
        if (Boolean.TRUE.equals(getIsDeleted()) || Boolean.TRUE.equals(mobileNeedsUpdate)) {
            mobileE164 = null;
        }
    }

    public Staff(String uuid, String userName, String firstName, String lastName, String mobileCode, String mobileNumber, String email, String password, HashSet<Role> roles) {
        this.uuid = uuid;
        this.userName = userName;
        this.firstName = firstName;
        this.lastName = lastName;
        this.mobileCode = mobileCode;
        this.mobileNumber = mobileNumber;
        this.email = email;
        this.password = password;
        this.roles = roles;
    }
}
