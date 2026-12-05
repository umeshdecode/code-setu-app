package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.CompanyAssetDTO;
import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.stereotype.Service;

import java.util.List;
@Service
public interface CompanyService {
    GenericDataDTO createCompany(CompanyDTO company, Long staffId);

    GenericDataDTO updateCompany(LoggedInUser user, Integer id, CompanyDTO company);

    GenericDataDTO getCompanyById(LoggedInUser user, String uuid);

    GenericDataDTO getAllCompanies(LoggedInUser user);

    GenericDataDTO deleteCompany(LoggedInUser user, Integer id);

    void createCompanyAssets(List<CompanyAssetDTO> companyAssets,Integer companyId);

    String getAssetAsBase64(Integer companyId, String assetType);

    /** Raw bytes of a company asset (LOGO, SEAL, SIGNATURE, STAMP), or null when missing. */
    byte[] getAssetBytes(Integer companyId, String assetType);

    /** Company id of the logged-in user: from the token, else from the staff record. */
    Integer resolveCompanyId(Integer tokenCompanyId, Long staffId);

    GenericDataDTO getCompany(Integer companyId);

    GenericDataDTO getCompanyByStaffId(Long staffId);
}
