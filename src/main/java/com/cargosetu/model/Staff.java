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
