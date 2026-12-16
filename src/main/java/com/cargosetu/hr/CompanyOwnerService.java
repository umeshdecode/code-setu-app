package com.cargosetu.hr;

import com.cargosetu.model.Company;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.CompanyRepository;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** Who owns a company: tblmcompany.owner_staff_id, else the staff who created it. */
@Service
public class CompanyOwnerService {

    private final CompanyRepository companyRepository;

    public CompanyOwnerService(CompanyRepository companyRepository) {
        this.companyRepository = companyRepository;
    }

    public Long ownerId(Integer companyId) {
        if (companyId == null) return null;
        Company c = companyRepository.findById(companyId).orElse(null);
        if (c == null) return null;
        return c.getOwnerStaffId() != null ? c.getOwnerStaffId() : c.getCreatedById();
    }

    public boolean isOwner(Staff staff) {
        return staff != null && staff.getStaffId() != null
                && Objects.equals(ownerId(staff.getCompanyId()), staff.getStaffId());
    }

    public void setOwner(Integer companyId, Long staffId) {
        companyRepository.findById(companyId).ifPresent(c -> {
            c.setOwnerStaffId(staffId);
            companyRepository.save(c);
        });
    }
}
