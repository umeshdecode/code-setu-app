package com.cargosetu.service;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Company;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.CommonStatusCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Optional;

/**
 * One mobile number belongs to one user and one company.
 * <ul>
 *   <li>A user's mobile is unique across all users (deleted users excluded).</li>
 *   <li>A company's primary mobile (contact_no_1) is unique across companies.</li>
 *   <li>A user's mobile may equal their own company's mobile, never another company's.</li>
 * </ul>
 * Numbers are compared as {@code +<dial code><national number>} ({@link #key}), stored in
 * tblm_staff.mobile_e164 and tblmcompany.contact_e164, which carry unique indexes.
 */
@Service
@RequiredArgsConstructor
public class MobileOwnershipService {

    public static final String USED_BY_USER = "This mobile number is already registered with another user.";
    public static final String USED_BY_COMPANY = "This mobile number is already registered with another company.";

    private final PhoneNumberService phoneNumberService;
    private final StaffRepository staffRepository;
    private final CompanyRepository companyRepository;

    /** Comparable form of a number, or null when blank. Lenient: never fails. */
    public String key(String code, String number) {
        PhoneNumberService.Phone p = phoneNumberService.split(code, number);
        return p == null ? null : p.full();
    }

    /** Comparable form of a company's numeric contact (stored without dial code). */
    public String companyKey(Long contactNo) {
        return contactNo == null || contactNo <= 0 ? null : key(null, String.valueOf(contactNo));
    }

    /** Why a number can't be used by this user, or null when it can. */
    public String staffConflict(String key, Long staffId, Integer companyId) {
        if (key == null) return null;
        for (Staff other : staffRepository.findByMobileE164(key)) {
            if (!Objects.equals(other.getStaffId(), staffId)) return USED_BY_USER;
        }
        for (Company c : companyRepository.findByContactE164(key)) {
            if (!Objects.equals(c.getCompanyId(), companyId)) return USED_BY_COMPANY;
        }
        return null;
    }

    /**
     * Why a number can't be a company's primary mobile, or null when it can.
     *
     * @param companyId    the company, null while it is being created
     * @param ownerStaffId the user creating the company (may still have no company), or null
     */
    public String companyConflict(String key, Integer companyId, Long ownerStaffId) {
        if (key == null) return null;
        for (Company c : companyRepository.findByContactE164(key)) {
            if (!Objects.equals(c.getCompanyId(), companyId)) return USED_BY_COMPANY;
        }
        for (Staff s : staffRepository.findByMobileE164(key)) {
            boolean sameCompany = companyId != null && companyId.equals(s.getCompanyId());
            boolean owner = ownerStaffId != null && ownerStaffId.equals(s.getStaffId());
            if (!sameCompany && !owner) return "This mobile number is registered with a user of another company.";
        }
        return null;
    }

    /**
     * Validates and stores a user's mobile. A new or changed number must be valid and free;
     * an unchanged one is kept as it is (so old records still save), only its key is refreshed.
     *
     * @throws CustomValidationException with a message for the user
     */
    public void applyStaffMobile(Staff staff, String code, String number) {
        String oldKey = key(staff.getMobileCode(), staff.getMobileNumber());
        String newKey = key(code, number);
        boolean changed = staff.getStaffId() == null || !Objects.equals(oldKey, newKey)
                || Boolean.TRUE.equals(staff.getMobileNeedsUpdate());

        if (!changed) {
            staff.setMobileE164(newKey);
            return;
        }
        PhoneNumberService.Result r = phoneNumberService.normalize(code, number);
        if (r.error() != null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, r.error());
        }
        if (r.phone() == null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Mobile number is required.");
        }
        String conflict = staffConflict(r.phone().full(), staff.getStaffId(), staff.getCompanyId());
        if (conflict != null) {
            throw new CustomValidationException(CommonStatusCode.CONFLICT, conflict);
        }
        staff.setMobileCode(r.phone().countryCode());
        staff.setMobileNumber(r.phone().number());
        if (!Objects.equals(oldKey, r.phone().full())) staff.setMobileVerified(false);
        staff.setMobileNeedsUpdate(false);
        staff.setMobileE164(r.phone().full());
    }

    /**
     * Checks and stores a company's primary mobile key; returns an error for the user or null.
     * An unchanged number is kept as it is.
     */
    public String applyCompanyContact(Company company, Long newContact, Long ownerStaffId) {
        String newKey = companyKey(newContact);
        boolean changed = company.getCompanyId() == null
                || !Objects.equals(companyKey(company.getContactNo1()), newKey)
                || Boolean.TRUE.equals(company.getContactNeedsUpdate());
        if (changed) {
            String conflict = companyConflict(newKey, company.getCompanyId(), ownerStaffId);
            if (conflict != null) return conflict;
            company.setContactNeedsUpdate(false);
        }
        company.setContactNo1(newContact);
        company.setContactE164(Boolean.TRUE.equals(company.getContactNeedsUpdate()) ? null : newKey);
        return null;
    }

    /** Answer for the signup screen's availability check. */
    public Optional<String> availability(String code, String number) {
        PhoneNumberService.Result r = phoneNumberService.normalize(code, number);
        if (r.error() != null) return Optional.of(r.error());
        if (r.phone() == null) return Optional.of("Mobile number is required.");
        return Optional.ofNullable(staffConflict(r.phone().full(), null, null));
    }
}
