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
    /** null on a write means "leave as it is". New staff are always active. */
    private Boolean isActive;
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

    // ── Job profile (staff management S1). Codes come from option lists. ──
    private String employeeCode;
    private String designationCode;
    private String employmentType;
    private String payType;
    private LocalDate joiningDate;
    private LocalDate confirmationDate;
    private LocalDate exitDate;
    private String exitReason;
    private String exitNote;
    private String employmentStatus;
    private Long reportingManagerId;
    private Long branchId;
    /** Work shift (tblm_shift); null = company default shift. Send 0 to clear. */
    private Long shiftId;
    private LocalDate dateOfBirth;
    private String gender;
    private String bloodGroup;
    private String emergencyContactName;
    private String emergencyContactPhone;
    private String permanentAddress;
    private String bankAccountHolder;
    private String bankAccountNumber;
    private String bankIfsc;
    private String bankName;
    private String upiId;
    private String panNumber;
    private String aadhaarLast4;
    private String uanNumber;
    private String esicNumber;

    // ── Read-only, filled on reads ──
    /** The company owner (cannot be removed or demoted). */
    private Boolean owner;
    /** Holds the Company Admin role. */
    private Boolean companyAdmin;
    private String reportingManagerName;
    /** True when bank, PAN, Aadhaar, UAN and ESIC were left out because the viewer may not see them. */
    private Boolean privateHidden;
    /** True when salary was left out because the viewer may not see it. */
    private Boolean salaryHidden;
}
