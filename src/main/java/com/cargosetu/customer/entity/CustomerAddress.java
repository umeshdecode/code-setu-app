package com.cargosetu.customer.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Extra address of a customer: a branch, warehouse or consignee location, optionally with its own GSTIN. */
@Entity
@Table(name = "tblm_customer_address")
@Getter
@Setter
@NoArgsConstructor
public class CustomerAddress {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "address_id")
    private Long addressId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "label", length = 100)
    private String label;

    @Column(name = "contact_person", length = 150)
    private String contactPerson;

    @Column(name = "contact_no", length = 20)
    private String contactNo;

    @Column(name = "contact_country_code", length = 6)
    private String contactCountryCode;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "state", length = 100)
    private String state;

    @Column(name = "state_code", length = 2)
    private String stateCode;

    @Column(name = "pincode", length = 10)
    private String pincode;

    @Column(name = "gstin", length = 15)
    private String gstin;

    @Column(name = "is_default_billing")
    private Boolean defaultBilling = false;

    @Column(name = "is_default_delivery")
    private Boolean defaultDelivery = false;
}
