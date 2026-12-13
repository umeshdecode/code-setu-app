package com.cargosetu.lr.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.lr.entity.LrParty;
import org.springframework.util.StringUtils;

import java.util.Optional;

/** Builds printed parties (name, address, GSTIN, phone) for LRs and invoices. */
public final class Parties {

    private Parties() {
    }

    /** A customer as a party: billing address, or the default billing/delivery address. */
    public static LrParty fromCustomer(Customer c) {
        LrParty p = new LrParty();
        p.setCustomerId(c.getCustomerId());
        String name = StringUtils.hasText(c.getDisplayName()) ? c.getDisplayName()
                : (Optional.ofNullable(c.getFirstName()).orElse("") + " " + Optional.ofNullable(c.getLastName()).orElse("")).trim();
        p.setName(StringUtils.hasText(c.getLegalName()) && StringUtils.hasText(c.getGstin()) ? c.getLegalName() : name);
        p.setGstin(c.getGstin());
        p.setStateCode(c.getStateCode());
        p.setPhone(LrService.phone(c.getMobileCountryCode(), c.getMobileNo()));
        if (StringUtils.hasText(c.getBillingAddress()) || StringUtils.hasText(c.getBillingCity())) {
            p.setAddress(c.getBillingAddress());
            p.setCity(c.getBillingCity());
            p.setPincode(c.getBillingPincode());
        } else if (c.getAddresses() != null && !c.getAddresses().isEmpty()) {
            CustomerAddress a = c.getAddresses().stream().filter(x -> Boolean.TRUE.equals(x.getDefaultBilling())).findFirst()
                    .orElse(c.getAddresses().get(0));
            p.setAddress(a.getAddress());
            p.setCity(a.getCity());
            p.setPincode(a.getPincode());
            if (a.getStateCode() != null) p.setStateCode(a.getStateCode());
            if (a.getGstin() != null) p.setGstin(a.getGstin());
        }
        if (p.getPincode() != null && !p.getPincode().matches("\\d{6}")) p.setPincode(null);
        return p;
    }

    /** A field-by-field copy, so two documents never share one embedded party. */
    public static LrParty copy(LrParty in) {
        LrParty p = new LrParty();
        if (in == null) return p;
        p.setCustomerId(in.getCustomerId());
        p.setName(in.getName());
        p.setAddress(in.getAddress());
        p.setCity(in.getCity());
        p.setStateCode(in.getStateCode());
        p.setPincode(in.getPincode());
        p.setGstin(in.getGstin());
        p.setPhone(in.getPhone());
        return p;
    }

}
