package com.cargosetu.customer.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.PhoneNumberService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cleans up and checks a customer's party profile before it is saved: customer type,
 * names, GSTIN/PAN/state, roles, tags, payment term, branch addresses and shifting
 * address details. Every allowed value comes from the option-list tables.
 */
@Service
@RequiredArgsConstructor
public class CustomerProfileService {

    static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
    static final Pattern PAN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    static final Pattern PINCODE = Pattern.compile("^[1-9][0-9]{5}$");

    private final OptionListService optionListService;
    private final CustomerRepository customerRepository;
    private final CompanyRepository companyRepository;
    private final PhoneNumberService phoneNumberService;

    /** True when the customer type is a business (meta {"business":true}), so it needs a legal name. */
    public boolean isBusinessType(String customerType) {
        return optionListService.meta(OptionLists.CUSTOMER_TYPE, customerType).path("business").asBoolean(false);
    }

    /**
     * Default customer type for a company's business type: the CUSTOMER_TYPE option whose
     * meta "defaultFor" lists it, else the list's default.
     */
    public String defaultCustomerType(Integer companyId) {
        String businessType = companyId == null ? null
                : companyRepository.findById(companyId).map(c -> c.getBusinessType()).orElse(null);
        if (businessType != null) {
            for (OptionItem o : optionListService.list(OptionLists.CUSTOMER_TYPE)) {
                for (JsonNode n : OptionListService.parseMeta(o).path("defaultFor")) {
                    if (businessType.equals(n.asText())) return o.getCode();
                }
            }
        }
        return optionListService.defaultCode(OptionLists.CUSTOMER_TYPE);
    }

    /**
     * Normalizes the customer in place. Returns an error message for the user, or null
     * when the customer can be saved.
     */
    public String normalize(Customer c, Integer companyId) {
        c.setCustomerType(upperOrNull(c.getCustomerType()));
        if (c.getCustomerType() == null) {
            c.setCustomerType(defaultCustomerType(companyId));
        }
        if (!optionListService.isValid(OptionLists.CUSTOMER_TYPE, c.getCustomerType())) {
            return "Unknown customer type: " + c.getCustomerType();
        }

        c.setFirstName(blankToNull(c.getFirstName()));
        c.setLastName(blankToNull(c.getLastName()));
        c.setDisplayName(blankToNull(c.getDisplayName()));
        c.setLegalName(blankToNull(c.getLegalName()));
        c.setContactPerson(blankToNull(c.getContactPerson()));
        c.setEmail(blankToNull(c.getEmail()));

        // Phones are stored as dial code + national number so web and app match.
        PhoneNumberService.Result mobile = phoneNumberService.normalize(c.getMobileCountryCode(), c.getMobileNo());
        if (mobile.error() != null) return mobile.error();
        c.setMobileCountryCode(mobile.phone() == null ? null : mobile.phone().countryCode());
        c.setMobileNo(mobile.phone() == null ? null : mobile.phone().number());
        PhoneNumberService.Result alt = phoneNumberService.normalize(
                c.getAlternateMobileCountryCode(), c.getAlternateMobileNo());
        if (alt.error() != null) return "Alternate " + Character.toLowerCase(alt.error().charAt(0)) + alt.error().substring(1);
        c.setAlternateMobileCountryCode(alt.phone() == null ? null : alt.phone().countryCode());
        c.setAlternateMobileNo(alt.phone() == null ? null : alt.phone().number());

        if (isBusinessType(c.getCustomerType())) {
            if (c.getLegalName() == null) c.setLegalName(c.getDisplayName());
            if (c.getLegalName() == null) return "Business name is required.";
            if (c.getDisplayName() == null) c.setDisplayName(c.getLegalName());
            // Older screens and notifications read firstName, so keep it filled.
            if (c.getFirstName() == null) c.setFirstName(c.getDisplayName());
        } else {
            if (c.getFirstName() == null && c.getDisplayName() == null) return "Customer name is required.";
            if (c.getFirstName() == null) c.setFirstName(c.getDisplayName());
            if (c.getDisplayName() == null) {
                c.setDisplayName((c.getFirstName() + " " + (c.getLastName() == null ? "" : c.getLastName())).trim());
            }
        }

        String error = normalizeTax(c, companyId);
        if (error != null) return error;

        c.setBillingPincode(blankToNull(c.getBillingPincode()));
        if (c.getBillingPincode() != null && !PINCODE.matcher(c.getBillingPincode()).matches()) {
            return "Billing pincode must be 6 digits.";
        }
        if (c.getCreditDays() != null && (c.getCreditDays() < 0 || c.getCreditDays() > 365)) {
            return "Credit days must be between 0 and 365.";
        }
        if (c.getCreditLimit() != null && c.getCreditLimit() < 0) {
            return "Credit limit can't be negative.";
        }

        c.setDefaultLrPaymentTerm(upperOrNull(c.getDefaultLrPaymentTerm()));
        if (c.getDefaultLrPaymentTerm() != null
                && !optionListService.isValid(OptionLists.LR_PAYMENT_TERM, c.getDefaultLrPaymentTerm())) {
            return "Unknown LR payment term: " + c.getDefaultLrPaymentTerm();
        }

        error = normalizeCodes(c.getRoles(), OptionLists.PARTY_ROLE, "party role");
        if (error != null) return error;
        error = normalizeCodes(c.getTags(), OptionLists.CUSTOMER_TAG, "customer tag");
        if (error != null) return error;

        if (c.getAddresses() != null) {
            boolean billing = false;
            boolean delivery = false;
            for (CustomerAddress a : c.getAddresses()) {
                error = normalizeAddress(a);
                if (error != null) return error;
                if (Boolean.TRUE.equals(a.getDefaultBilling())) {
                    if (billing) return "Only one address can be the default billing address.";
                    billing = true;
                }
                if (Boolean.TRUE.equals(a.getDefaultDelivery())) {
                    if (delivery) return "Only one address can be the default delivery address.";
                    delivery = true;
                }
                a.setCustomer(c);
            }
        }

        if (c.getShiftings() != null) {
            for (Shifting s : c.getShiftings()) {
                error = normalizeShifting(s);
                if (error != null) return error;
            }
        }
        return null;
    }

    private String normalizeTax(Customer c, Integer companyId) {
        c.setGstin(upperOrNull(c.getGstin()));
        c.setPan(upperOrNull(c.getPan()));
        if (c.getPan() != null && !PAN.matcher(c.getPan()).matches()) {
            return "PAN format is invalid (example: ABCDE1234F).";
        }
        if (c.getGstin() != null) {
            if (!GSTIN.matcher(c.getGstin()).matches()) {
                return "GSTIN format is invalid (example: 24ABCDE1234F1Z5).";
            }
            String panInGstin = c.getGstin().substring(2, 12);
            if (c.getPan() == null) {
                c.setPan(panInGstin);
            } else if (!c.getPan().equals(panInGstin)) {
                return "PAN doesn't match the PAN inside the GSTIN (" + panInGstin + ").";
            }
            String gstState = optionListService.stateCodeFromGstin(c.getGstin());
            if (gstState == null) return "GSTIN starts with an unknown state code.";
            String billingState = optionListService.stateCodeFromName(c.getBillingState());
            if (billingState != null && !billingState.equals(gstState)) {
                return "GSTIN is registered in " + optionListService.stateName(gstState)
                        + " but the billing state is " + c.getBillingState() + ".";
            }
            c.setStateCode(gstState);
            if (companyId != null) {
                long clash = c.getCustomerId() == null
                        ? customerRepository.countByCompanyIdAndGstinAndIsDeleteFalse(companyId, c.getGstin())
                        : customerRepository.countByCompanyIdAndGstinAndIsDeleteFalseAndCustomerIdNot(
                                companyId, c.getGstin(), c.getCustomerId());
                if (clash > 0) return "Another customer already has GSTIN " + c.getGstin() + ".";
            }
        } else {
            c.setStateCode(optionListService.stateCodeFromName(c.getBillingState()));
        }
        return null;
    }

    private String normalizeCodes(Set<String> codes, String listCode, String what) {
        if (codes == null || codes.isEmpty()) return null;
        Set<String> clean = new LinkedHashSet<>();
        for (String code : codes) {
            String up = upperOrNull(code);
            if (up == null) continue;
            if (!optionListService.isValid(listCode, up)) return "Unknown " + what + ": " + code;
            clean.add(up);
        }
        codes.clear();
        codes.addAll(clean);
        return null;
    }

    private String normalizeAddress(CustomerAddress a) {
        a.setAddress(blankToNull(a.getAddress()));
        if (a.getAddress() == null) return "Each extra address needs the address line.";
        a.setLabel(blankToNull(a.getLabel()));
        PhoneNumberService.Result contact = phoneNumberService.normalize(a.getContactCountryCode(), a.getContactNo());
        if (contact.error() != null) return "Contact number of address '" + labelOf(a) + "': " + contact.error();
        a.setContactCountryCode(contact.phone() == null ? null : contact.phone().countryCode());
        a.setContactNo(contact.phone() == null ? null : contact.phone().number());
        a.setPincode(blankToNull(a.getPincode()));
        if (a.getPincode() != null && !PINCODE.matcher(a.getPincode()).matches()) {
            return "Pincode of address '" + labelOf(a) + "' must be 6 digits.";
        }
        a.setGstin(upperOrNull(a.getGstin()));
        if (a.getGstin() != null) {
            if (!GSTIN.matcher(a.getGstin()).matches()) {
                return "GSTIN of address '" + labelOf(a) + "' is invalid.";
            }
            String gstState = optionListService.stateCodeFromGstin(a.getGstin());
            if (gstState == null) return "GSTIN of address '" + labelOf(a) + "' starts with an unknown state code.";
            a.setStateCode(gstState);
        } else {
            a.setStateCode(optionListService.stateCodeFromName(a.getState()));
        }
        if (a.getDefaultBilling() == null) a.setDefaultBilling(false);
        if (a.getDefaultDelivery() == null) a.setDefaultDelivery(false);
        return null;
    }

    /** Checks floors and pincodes and fills the GST state codes of a shifting's from/to addresses. */
    public String normalizeShifting(Shifting s) {
        if (s.getFromFloor() != null && (s.getFromFloor() < -5 || s.getFromFloor() > 200)) {
            return "From floor looks wrong.";
        }
        if (s.getToFloor() != null && (s.getToFloor() < -5 || s.getToFloor() > 200)) {
            return "To floor looks wrong.";
        }
        s.setFromArea(blankToNull(s.getFromArea()));
        s.setToArea(blankToNull(s.getToArea()));
        s.setFromCountry(blankToNull(s.getFromCountry()));
        s.setToCountry(blankToNull(s.getToCountry()));
        s.setFromPincode(blankToNull(s.getFromPincode()));
        s.setToPincode(blankToNull(s.getToPincode()));
        // Indian pincodes are 6 digits; other countries keep whatever postal code was typed.
        if (s.getFromPincode() != null && isIndia(s.getFromCountry()) && !PINCODE.matcher(s.getFromPincode()).matches()) {
            return "From pincode must be 6 digits.";
        }
        if (s.getToPincode() != null && isIndia(s.getToCountry()) && !PINCODE.matcher(s.getToPincode()).matches()) {
            return "To pincode must be 6 digits.";
        }
        s.setFromStateCode(optionListService.stateCodeFromName(s.getFromState()));
        s.setToStateCode(optionListService.stateCodeFromName(s.getToState()));
        return null;
    }

    private static String labelOf(CustomerAddress a) {
        return a.getLabel() != null ? a.getLabel() : a.getAddress();
    }

    /** Empty country means India (the default in the apps). */
    static boolean isIndia(String country) {
        if (country == null || country.isBlank()) return true;
        String c = country.trim().toLowerCase();
        return c.equals("india") || c.equals("bharat") || c.equals("in");
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String upperOrNull(String s) {
        return s == null || s.isBlank() ? null : s.trim().toUpperCase(Locale.ROOT);
    }
}
