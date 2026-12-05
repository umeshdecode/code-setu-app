package com.cargosetu.customer.dtos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CustomerAddressDTO {
    private Long addressId;
    private String label;
    private String contactPerson;
    private String contactNo;
    private String contactCountryCode;
    private String address;
    private String city;
    private String state;
    /** Read-only: derived from GSTIN or state. */
    private String stateCode;
    private String pincode;
    private String gstin;
    private Boolean defaultBilling;
    private Boolean defaultDelivery;
}
