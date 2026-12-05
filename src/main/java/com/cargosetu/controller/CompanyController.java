package com.cargosetu.controller;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.model.enums.BusinessType;
import com.cargosetu.model.enums.CompanyModule;
import com.cargosetu.model.enums.DocumentType;
import com.cargosetu.service.DocumentNumberService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.CompanyAssetDTO;
import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.dto.DocumentUploadDTO;
import com.cargosetu.service.CompanyService;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping(BaseURL.BASE_URL+BaseURL.COMPANY)
@Slf4j
public class CompanyController {
    @Autowired
    private CompanyService companyService;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private DocumentNumberService documentNumberService;

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_CREATE)")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO createCompany(@AuthenticationPrincipal LoggedInUser user,@ModelAttribute CompanyDTO company) {
        log.info("API: Create Company");
        return companyService.createCompany(company,user.getStaffId());
    }
    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_UPDATE_DELETE)")
    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GenericDataDTO updateCompany(
            @AuthenticationPrincipal LoggedInUser user,
            @Valid @ModelAttribute CompanyDTO company) {

        log.info("API: Update Company {}", company.getCompanyId());
        return companyService.updateCompany(user, company.getCompanyId(), company);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_READ)")
    @GetMapping("/{uuid}")
    public GenericDataDTO getCompany(@AuthenticationPrincipal LoggedInUser user, @PathVariable String uuid) {
        log.info("API: Get Company {}", uuid);
        return companyService.getCompanyById(user, uuid);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_READ)")
    @GetMapping
    public GenericDataDTO getAllCompanies(@AuthenticationPrincipal LoggedInUser user) {
        log.info("API: Get All Companies");
        return companyService.getAllCompanies(user);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_UPDATE_DELETE)")
    @DeleteMapping("/{id}")
    public GenericDataDTO deleteCompany(@AuthenticationPrincipal LoggedInUser user, @PathVariable Integer id) {
        log.info("API: Delete Company {}", id);
        return companyService.deleteCompany(user, id);

    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_READ)")
    @GetMapping("/currentCompany")
    public GenericDataDTO getCurrentCompany(@AuthenticationPrincipal LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        if(Objects.nonNull(user) && user.getCompanyId() != null){
            return companyService.getCompany(user.getCompanyId());
        }
        if(Objects.nonNull(user) && user.getStaffId() !=null){{
            return companyService.getCompanyByStaffId(user.getStaffId());
        }

        }
        response.setResponseCode(404);
        response.setResponseMessege("Company not found");
        return response;
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_CREATE)")
    @PostMapping(value = "/assets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createCompanyAssets(@RequestPart("file") MultipartFile[] files, @RequestPart("data") String payload) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            List<CompanyAssetDTO> companyAssets =
                    objectMapper.readValue(
                            payload,
                            new TypeReference<List<CompanyAssetDTO>>() {}
                    );
            if (Objects.isNull(companyAssets) || companyAssets.isEmpty()) {
                response.setResponseMessege(CommonStatusCode.MSG_BAD_REQUEST);
                response.setResponseCode(CommonStatusCode.FAIL);
                return ResponseEntity.badRequest().body(response);
            }
//            companyService.createCompanyAssets(companyAssets, files);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Company assets created successfully");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.setResponseCode(CommonStatusCode.FAIL);
            response.setResponseMessege(e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /** Document number series (QTN/, LR/, INV/ ...) of the current financial year. */
    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_READ)")
    @GetMapping("/document-series")
    public ResponseEntity<GenericDataDTO> getDocumentSeries(@AuthenticationPrincipal LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        if (user == null || user.getCompanyId() == null) {
            response.setResponseCode(404);
            response.setResponseMessege("Company not found");
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (CompanyDocumentSeries s : documentNumberService.listCurrent(user.getCompanyId())) {
            rows.add(seriesView(s));
        }
        response.setResponseCode(CommonStatusCode.SUCCESS);
        response.setResponseMessege("Document series fetched");
        response.setDataList(rows);
        return ResponseEntity.ok(response);
    }

    @PreAuthorize("hasAuthority(T(com.cargosetu.utils.PermissionConstants).COMPANY_UPDATE_DELETE)")
    @PutMapping("/document-series/{docType}")
    public ResponseEntity<GenericDataDTO> updateDocumentSeries(@AuthenticationPrincipal LoggedInUser user,
                                                               @PathVariable DocumentType docType,
                                                               @RequestBody Map<String, Object> body) {
        GenericDataDTO response = new GenericDataDTO();
        if (user == null || user.getCompanyId() == null) {
            response.setResponseCode(404);
            response.setResponseMessege("Company not found");
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
        }
        try {
            String prefix = body.get("prefix") != null ? body.get("prefix").toString() : null;
            Long nextNo = body.get("nextNo") != null ? Long.valueOf(body.get("nextNo").toString()) : null;
            CompanyDocumentSeries saved = documentNumberService.updateSeries(user.getCompanyId(), docType, prefix, nextNo);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Document series updated");
            response.setData(seriesView(saved));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            response.setResponseCode(400);
            response.setResponseMessege(e.getMessage());
            return ResponseEntity.badRequest().body(response);
        }
    }

    private static Map<String, Object> seriesView(CompanyDocumentSeries s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("docType", s.getDocType());
        m.put("prefix", s.getPrefix());
        m.put("financialYear", s.getFinancialYear());
        m.put("nextNo", s.getNextNo());
        m.put("nextNumberPreview",
                DocumentNumberService.format(s.getPrefix(), s.getFinancialYear(), s.getNextNo(), s.getPadLength()));
        return m;
    }

    /** Options for the onboarding wizard: business types with the modules each one enables. */
    @GetMapping("/business-types")
    public ResponseEntity<GenericDataDTO> getBusinessTypes() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BusinessType t : BusinessType.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("value", t);
            m.put("modules", CompanyModule.forBusinessType(t));
            rows.add(m);
        }
        GenericDataDTO response = new GenericDataDTO();
        response.setResponseCode(CommonStatusCode.SUCCESS);
        response.setResponseMessege("Business types");
        response.setDataList(rows);
        return ResponseEntity.ok(response);
    }
}
