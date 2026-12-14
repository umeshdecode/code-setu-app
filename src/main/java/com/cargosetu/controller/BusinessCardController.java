package com.cargosetu.controller;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.BusinessCardConfigDTO;
import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.model.BusinessCardConfig;
import com.cargosetu.model.Company;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.BusinessCardConfigRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;

/**
 * The look of a business card: an accent color and which fields show. Two owner kinds:
 * COMPANY (one shared card, viewable by every staff member of that company, editable only by
 * someone with COMPANY_UPDATE) and STAFF (a staff member's own personal card, fully self-service).
 *
 * Reading the company card is deliberately NOT gated by a module permission beyond being
 * authenticated — the existing dashboard card is already shown to every logged-in staff member
 * unconditionally, and gating it the way {@code /currentCompany} is gated (hasAuthority(COMPANY_READ))
 * would repeat the exact bug that made it 403 for DRIVER-role staff earlier.
 */
@RestController
@RequestMapping(com.cargosetu.utils.BaseURL.BASE_URL + com.cargosetu.utils.BaseURL.BUSINESS_CARD)
public class BusinessCardController {

    private static final String DEFAULT_ACCENT_COLOR = "#1E293B";
    private static final List<String> DEFAULT_COMPANY_FIELDS = Arrays.asList("EMAIL", "PHONE", "CITY", "WEBSITE");
    private static final List<String> DEFAULT_STAFF_FIELDS = Arrays.asList("EMAIL", "PHONE");

    @Autowired
    private BusinessCardConfigRepository configRepo;
    @Autowired
    private StaffRepository staffRepository;
    @Autowired
    private com.cargosetu.service.CompanyService companyService;

    @GetMapping("/company")
    public GenericDataDTO getCompanyCard() {
        GenericDataDTO response = new GenericDataDTO();
        Integer companyId = ApplicationUtils.getCurrentCompanyId();
        if (companyId == null) {
            response.setResponseCode(404);
            response.setResponseMessege("No company found for this account");
            return response;
        }

        BusinessCardConfig config = configRepo
                .findByOwnerTypeAndOwnerId(BusinessCardConfig.OWNER_TYPE_COMPANY, companyId.longValue())
                .orElse(null);

        BusinessCardConfigDTO dto = new BusinessCardConfigDTO();
        dto.setAccentColor(config != null ? config.getAccentColor() : DEFAULT_ACCENT_COLOR);
        dto.setVisibleFields(config != null ? parseFields(config.getVisibleFields()) : DEFAULT_COMPANY_FIELDS);
        dto.setTemplate(config != null ? config.getTemplate() : BusinessCardConfig.DEFAULT_TEMPLATE);

        GenericDataDTO companyResponse = companyService.getCompany(companyId);
        if (companyResponse.getData() instanceof CompanyDTO) {
            CompanyDTO company = (CompanyDTO) companyResponse.getData();
            dto.setName(company.getCompanyName());
            dto.setLogoUrl(company.getLogoBase64());
            dto.setEmail(company.getCompanyEmail());
            dto.setPhone(company.getContactNo1() != null ? String.valueOf(company.getContactNo1()) : null);
            dto.setCity(company.getCity());
            dto.setState(company.getState());
            dto.setWebsite(company.getWebsite());
        }

        response.setData(dto);
        return response;
    }

    @PutMapping("/company")
    @PreAuthorize("@permissionService.hasAccess('COMPANY', 'UPDATE')")
    public GenericDataDTO updateCompanyCard(@RequestBody BusinessCardConfigDTO request) {
        GenericDataDTO response = new GenericDataDTO();
        Integer companyId = ApplicationUtils.getCurrentCompanyId();
        if (companyId == null) {
            response.setResponseCode(HttpStatus.BAD_REQUEST.value());
            response.setResponseMessege("No company found for this account");
            return response;
        }
        saveConfig(BusinessCardConfig.OWNER_TYPE_COMPANY, companyId.longValue(), request);
        response.setResponseMessege("Card updated");
        return response;
    }

    @GetMapping("/me")
    public GenericDataDTO getMyCard() {
        GenericDataDTO response = new GenericDataDTO();
        LoggedInUser user = ApplicationUtils.getCurrentUser();
        if (user == null || user.getStaffId() == null) {
            response.setResponseCode(HttpStatus.UNAUTHORIZED.value());
            response.setResponseMessege("Please log in again.");
            return response;
        }

        Staff staff = staffRepository.findById(user.getStaffId()).orElse(null);
        if (staff == null) {
            response.setResponseCode(404);
            response.setResponseMessege("Staff not found");
            return response;
        }

        BusinessCardConfig config = configRepo
                .findByOwnerTypeAndOwnerId(BusinessCardConfig.OWNER_TYPE_STAFF, staff.getStaffId())
                .orElse(null);

        BusinessCardConfigDTO dto = new BusinessCardConfigDTO();
        dto.setAccentColor(config != null ? config.getAccentColor() : DEFAULT_ACCENT_COLOR);
        dto.setVisibleFields(config != null ? parseFields(config.getVisibleFields()) : DEFAULT_STAFF_FIELDS);
        dto.setTemplate(config != null ? config.getTemplate() : BusinessCardConfig.DEFAULT_TEMPLATE);

        String fullName = ((staff.getFirstName() != null ? staff.getFirstName() : "") + " "
                + (staff.getLastName() != null ? staff.getLastName() : "")).trim();
        dto.setName(fullName.isEmpty() ? staff.getUserName() : fullName);
        dto.setSubtitle(staff.getStaffType());
        dto.setLogoUrl(staff.getProfileImageUrl());
        dto.setEmail(staff.getEmail());
        dto.setPhone(staff.getMobileNumber());

        response.setData(dto);
        return response;
    }

    @PutMapping("/me")
    public GenericDataDTO updateMyCard(@RequestBody BusinessCardConfigDTO request) {
        GenericDataDTO response = new GenericDataDTO();
        LoggedInUser user = ApplicationUtils.getCurrentUser();
        if (user == null || user.getStaffId() == null) {
            response.setResponseCode(HttpStatus.UNAUTHORIZED.value());
            response.setResponseMessege("Please log in again.");
            return response;
        }
        saveConfig(BusinessCardConfig.OWNER_TYPE_STAFF, user.getStaffId(), request);
        response.setResponseMessege("Card updated");
        return response;
    }

    private void saveConfig(String ownerType, Long ownerId, BusinessCardConfigDTO request) {
        BusinessCardConfig config = configRepo.findByOwnerTypeAndOwnerId(ownerType, ownerId)
                .orElseGet(() -> BusinessCardConfig.builder()
                        .ownerType(ownerType)
                        .ownerId(ownerId)
                        .build());
        config.setAccentColor(request.getAccentColor() != null ? request.getAccentColor() : DEFAULT_ACCENT_COLOR);
        config.setVisibleFields(request.getVisibleFields() != null
                ? String.join(",", request.getVisibleFields())
                : "");
        config.setTemplate(request.getTemplate() != null ? request.getTemplate() : BusinessCardConfig.DEFAULT_TEMPLATE);
        configRepo.save(config);
    }

    private List<String> parseFields(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.asList(csv.split(","));
    }
}
