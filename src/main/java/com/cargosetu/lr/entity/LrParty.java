package com.cargosetu.lr.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.Data;

/**
 * A consignor, consignee or billing party as printed on the LR. {@code customerId} is set when
 * the party was picked from the customer list; the other fields are what prints, so a one-off
 * party needs no customer record.
 */
@Embeddable
@Data
public class LrParty {
    @Column(name = "customer_id")
    private Long customerId;
    @Column(name = "name", length = 200)
    private String name;
    @Column(name = "address", length = 500)
    private String address;
    @Column(name = "city", length = 100)
    private String city;
    @Column(name = "state_code", length = 2)
    private String stateCode;
    @Column(name = "pincode", length = 10)
    private String pincode;
    @Column(name = "gstin", length = 15)
    private String gstin;
    @Column(name = "phone", length = 20)
    private String phone;

    @JsonIgnore
    public boolean isEmpty() {
        return customerId == null && (name == null || name.isBlank());
    }
}
