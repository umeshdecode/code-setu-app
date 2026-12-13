package com.cargosetu.customer.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CustomerDTO {
    private Long customerId;
    private String firstName;
    private String lastName;
    private String mobileNo;
    private String alternateMobileNo;
    /** Dial code like +91; mobileNo is the national number. Older clients may send "+91…" in mobileNo instead. */
    private String mobileCountryCode;
    private String alternateMobileCountryCode;
    private String email;
    private String workEmail;

    @JsonProperty("isShiftCompleted")
    @JsonAlias({"shiftCompleted", "isShiftCompleted", "is_shift_completed"})
    private boolean isShiftCompleted;

    @JsonProperty("shiftCompleted")
    public boolean getShiftCompletedDuplicate() {
        return isShiftCompleted;
    }

    private String shiftFromCity;
    private String shiftToCity;
    private String toAddress;
    private String fromAddress;
    private String shiftingType;
    private LocalDate shiftingStartDate;
    private LocalDate shiftReachedDate;
    private Integer companyId;
    private String uuid;
    private Boolean isDelete;

    // ── Party profile (Phase B) ──────────────────────────────────────
    /** Read-only, assigned on create. */
    private String customerCode;
    private String customerType;
    /** APP_LANGUAGE code (EN, HI) for messages sent to the customer. */
    private String preferredLanguage;
    private String displayName;
    private String legalName;
    private String gstin;
    private String pan;
    /** Read-only: derived from GSTIN or billing state. */
    private String stateCode;
    private String contactPerson;
    private String billingAddress;
    private String billingCity;
    private String billingState;
    private String billingPincode;
    private Integer creditDays;
    private Double creditLimit;
    private String defaultLrPaymentTerm;
    private String notes;
    private Set<String> roles;
    private Set<String> tags;
    private List<CustomerAddressDTO> addresses;

    @JsonProperty("shiftings")
    List<ShiftingDTO> shiftings = new ArrayList<>();


}
