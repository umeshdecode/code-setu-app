package com.cargosetu.dto;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StaffDTO {
    private Long staffId;
    private String uuid;
    private String userName;
    private String firstName;
    private String lastName;
    private String mobileCode;
    private String mobileNumber;
    /** Read-only: the user's mobile was a duplicate of another account and must be changed. */
    private Boolean mobileNeedsUpdate;
    /** Read-only: the mobile was proved with an OTP. */
    private Boolean mobileVerified;
    private String email;
    private String password;
    private Set<RolesDTO> roles = new HashSet<>();
    private Boolean isActive = false;
    private String staffType;
    /**
     * Viewable image URL (public or presigned) resolved from {@link #profileImageKey}.
     * Read-only for clients — it is regenerated on every read and ignored on writes.
     */
    private String profileImageUrl;
    /** APP_LANGUAGE code (EN, HI). Change it with PUT /api/v2/cargosetu/profile/language. */
    private String preferredLanguage;
    /** Raw S3 object key of the profile photo. This is what is persisted. */
    private String profileImageKey;
    private String alternateMobile;
    private String address;
    private String city;
    private String state;
    private String pincode;
    private String licenseNumber;
    private LocalDate licenseExpiryDate;
    private LocalDateTime lastLoginAt;
    private Integer failedLoginAttempts;
    private LocalDateTime passwordChangedAt;
    private String previousPassword;
    private DepartmentDTO department;
    private Integer companyId;
    private Integer salary;
    private Set<Long> roleIds = new HashSet<>();
}
