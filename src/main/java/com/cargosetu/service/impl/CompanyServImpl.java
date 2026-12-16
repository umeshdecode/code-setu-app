package com.cargosetu.service.impl;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.CompanyAssetDTO;
import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Clientservice;
import com.cargosetu.model.Company;
import com.cargosetu.model.CompanyAsset;
import com.cargosetu.model.CompanyBankDetails;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.CompanyBankDetailsRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.repo.ClientServiceRepo;
import com.cargosetu.repo.CompanyAssetRepository;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.CompanyService;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.SecurityUtils;
import com.cargosetu.utils.UUIDGenerator;
import com.cargosetu.utils.utillity.FileUtility;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.errors.ResourceNotFoundException;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.dto.S3UploadResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
public class CompanyServImpl implements CompanyService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.cargosetu.hr.StaffJobService staffJobService;
    @Autowired
    private  CompanyRepository companyRepository;
    @Autowired
    private CompanyAssetRepository companyAssetRepository;
    @Autowired
    private ClientServiceRepo clientServiceRepo;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private StaffRepository staffRepository;
    @Autowired
    private S3StorageService s3StorageService;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Autowired
    private CompanyBankDetailsRepository bankDetailsRepository;
    @Autowired
    private DocumentNumberService documentNumberService;
    @Autowired
    private OptionListService optionListService;
    @Autowired
    private com.cargosetu.service.CompanyBadgeService badgeService;
    @Autowired
    private com.cargosetu.service.MobileOwnershipService mobileOwnershipService;

    private static final java.util.regex.Pattern GSTIN =
            java.util.regex.Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
    private static final java.util.regex.Pattern PAN = java.util.regex.Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    private static final java.util.regex.Pattern IFSC = java.util.regex.Pattern.compile("^[A-Z]{4}0[A-Z0-9]{6}$");

    @Override
    public GenericDataDTO createCompany(CompanyDTO companyDto, Long staffId) {
        GenericDataDTO response = new GenericDataDTO();
        String prefix = "COPTIC";
        String suffix = "6293";
        try {
            log.info("Creating company with email {}", companyDto.getCompanyEmail());

            if (companyRepository.existsByCompanyEmail(companyDto.getCompanyEmail())) {
                response.setResponseMessege("Company email already exists");
                response.setResponseCode(409);
                return response;
            }
            if(companyDto.getCompanyName().length() >= 5){
                prefix = companyDto.getCompanyName().substring(0,4).toUpperCase();
            }
            StringBuilder rev = new StringBuilder(companyDto.getContactNo1().toString()).reverse();
            if(!rev.isEmpty()){
                suffix = rev.substring(0,4);
            }
            String contactKey = mobileOwnershipService.companyKey(companyDto.getContactNo1());
            String contactConflict = mobileOwnershipService.companyConflict(contactKey, null, staffId);
            if (contactConflict != null) {
                response.setResponseMessege(contactConflict);
                response.setResponseCode(409);
                return response;
            }
            Company company = new Company(companyDto);
            company.setContactE164(contactKey);
            company.setContactNeedsUpdate(false);
            company.setCompanyUUID(UUIDGenerator.generate(prefix,suffix));
            company.setCreatedById(staffId);
            company.setOwnerStaffId(staffId);
            String profileError = normalizeBusinessProfile(company);
            if (profileError == null) {
                profileError = validateBank(companyDto);
            }
            if (profileError == null) {
                profileError = badgeService.validate(companyDto.badgesToSave());
            }
            if (profileError != null) {
                response.setResponseMessege(profileError);
                response.setResponseCode(400);
                return response;
            }
            Company saved = companyRepository.save(company);
            saveBankDetails(saved.getCompanyId(), companyDto);
            badgeService.replace(saved.getCompanyId(), companyDto.badgesToSave());
            documentNumberService.ensureSeries(saved.getCompanyId(), saved.getBusinessType());
            Optional<Staff> staff = staffRepository.findById(staffId);
            if(staff.isPresent()){
                staff.get().setCompanyId(saved.getCompanyId());
                staffRepository.save(staff.get());
            }
            try {
                staffJobService.onCompanyCreated(saved.getCompanyId(), saved.getBusinessType(), staffId);
            } catch (Exception e) {
                // Roles and the owner's employee code are filled again at the next start.
                log.error("Could not set up owner and ready-made roles for company {}", saved.getCompanyId(), e);
            }
            response.setResponseMessege("Company created successfully");
            response.setResponseCode(200);
            response.setData(saved);
           createCompanyAssets(companyDto.getAssets() ,saved.getCompanyId());
           publishRegistrationNotification(saved);


        } catch (Exception e) {
            log.error("Error creating company", e);
            response.setResponseMessege("Failed to create company");
            response.setResponseCode(HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
        return response;
    }

    @Override
    public GenericDataDTO updateCompany(LoggedInUser user, Integer id, CompanyDTO company) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Updating company ID {}", id);

            Company existing = companyRepository.findById(id).orElse(null);
            if (existing == null) {
                response.setResponseMessege("Company not found");
                response.setResponseCode(404);
                return response;
            }
            SecurityUtils.verifyCompanyAccess(existing.getCompanyId());

            if (company.getCompanyName() != null) {
                existing.setCompanyName(company.getCompanyName());
            }

            if (company.getCompanyEmail() != null) {
                existing.setCompanyEmail(company.getCompanyEmail());
            }

            if (company.getWhatsappNumber() != null) {
                existing.setWhatsappNumber(company.getWhatsappNumber());
            }

            if (company.getContactNo1() != null) {
                String contactConflict = mobileOwnershipService.applyCompanyContact(
                        existing, company.getContactNo1(), null);
                if (contactConflict != null) {
                    response.setResponseMessege(contactConflict);
                    response.setResponseCode(409);
                    return response;
                }
            }

            if (company.getContactNo2() != null) {
                existing.setContactNo2(company.getContactNo2());
            }

            if (company.getAddress() != null) {
                existing.setAddress(company.getAddress());
            }

            if (company.getCity() != null) {
                existing.setCity(company.getCity());
            }

            if (company.getState() != null) {
                existing.setState(company.getState());
            }

            if (company.getCountry() != null) {
                existing.setCountry(company.getCountry());
            }
            if(company.getWebsite() != null){
                existing.setWebsite(company.getWebsite());
            }

            applyProfileUpdates(existing, company);
            String profileError = normalizeBusinessProfile(existing);
            if (profileError == null) {
                profileError = validateBank(company);
            }
            if (profileError == null) {
                profileError = badgeService.validate(company.badgesToSave());
            }
            if (profileError != null) {
                response.setResponseMessege(profileError);
                response.setResponseCode(400);
                return response;
            }

            existing.setUpdatedAt(LocalDateTime.now());

            Company updated = companyRepository.save(existing);
            saveBankDetails(id, company);
            badgeService.replace(id, company.badgesToSave());
            documentNumberService.ensureSeries(id, updated.getBusinessType());

            // Handle updating of company assets (logos, seals, stamps)
            if (company.getAssets() != null && !company.getAssets().isEmpty()) {
                createCompanyAssets(company.getAssets(), id);
            }

            response.setResponseMessege("Company updated successfully");
            response.setResponseCode(200);
            response.setData(updated);

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(403);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error updating company {}", id, e);
            response.setResponseMessege("Failed to update company");
            response.setResponseCode(500);
        }
        return response;
    }

    @Override
    public GenericDataDTO getCompanyById(LoggedInUser user, String id) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Fetching company {}", id);

            Company company = companyRepository.findByCompanyUUIDAndIsDeleted(id, false).orElse(null);
            if (company == null) {
                response.setResponseMessege("Company not found");
                response.setResponseCode(404);
                return response;
            }
            SecurityUtils.verifyCompanyAccess(company.getCompanyId());

            response.setResponseMessege("Company fetched successfully");
            response.setResponseCode(200);
            response.setData(mapToCompanyDTOWithAssets(company));

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(403);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error fetching company {}", id, e);
            response.setResponseMessege("Failed to fetch company");
            response.setResponseCode(500);
        }
        return response;
    }

    @Override
    public GenericDataDTO getAllCompanies(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Fetching all companies");

            if(user.getStaffId() == 1){
                List<Company> list = companyRepository.findAll();
                response.setResponseMessege("Companies fetched successfully");
                response.setResponseCode(200);
                response.setDataList(list);
            }else {
                if(user.getCompanyId() != null){
                    Company company = companyRepository.findById(user.getCompanyId()).orElse(null);
                    if (company == null) {
                        response.setResponseMessege("Company not found");
                        response.setResponseCode(404);
                        return response;
                    }

                    response.setResponseMessege("Company fetched successfully");
                    response.setResponseCode(200);
                    response.setDataList(List.of(company));
                }else{
                    response.setResponseMessege("Company not found");
                    response.setResponseCode(404);
                    return response;
                }
            }

            return response;

        } catch (Exception e) {
            log.error("Error fetching companies", e);
            response.setResponseMessege("Failed to fetch companies");
            response.setResponseCode(500);
        }
        return response;
    }

    @Override
    public GenericDataDTO deleteCompany(LoggedInUser user, Integer id) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Deleting company {}", id);

            Optional<Company> company = companyRepository.findById(id);
            if (company.isEmpty()) {
                response.setResponseMessege("Company not found");
                response.setResponseCode(404);
                return response;
            }
            SecurityUtils.verifyCompanyAccess(company.get().getCompanyId());

            company.get().setIsActive(false);
            company.get().setIsDeleted(true);
            companyRepository.save(company.get());
            response.setResponseMessege("Company deleted successfully");
            response.setResponseCode(200);

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(403);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error deleting company {}", id, e);
            response.setResponseMessege("Failed to delete company");
            response.setResponseCode(500);
        }
        return response;
    }


    private void publishRegistrationNotification(Company company) {
        if (company.getCompanyEmail() == null || company.getCompanyEmail().isBlank()) {
            return;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("companyName", company.getCompanyName() != null ? company.getCompanyName() : "");
        variables.put("contactName", company.getCompanyName() != null ? company.getCompanyName() : "there");

        eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.REGISTRATION,
                List.of(company.getCompanyEmail()),
                NotificationChannel.EMAIL,
                variables,
                com.cargosetu.i18n.Lang.current()
        ));
    }

    private void validateCompanyAssetFiles(MultipartFile[] files) {
        if (files == null || files.length == 0) {
            throw new RuntimeException("Files are required");
        }
        List<String> allowedExtensions = List.of(
                "pdf",
                "jpg",
                "jpeg",
                "png",
                "svg"
        );
        long maxFileSize = 1024 * 1024;
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                throw new RuntimeException("Invalid file");
            }
            if (file.getSize() > maxFileSize) {
                throw new RuntimeException(
                        "File size must not exceed 1 MB"
                );
            }
            String fileName = file.getOriginalFilename();
            if (fileName == null || fileName.isBlank()) {
                throw new RuntimeException("File name is invalid");
            }
            String extension = "";
            int lastIndex = fileName.lastIndexOf(".");
            if (lastIndex > 0) {
                extension = fileName.substring(lastIndex + 1).toLowerCase();
            }
            if (!allowedExtensions.contains(extension)) {
                throw new RuntimeException(
                        "Only pdf, jpg, jpeg, png and svg files are allowed"
                );
            }
        }
    }

    @Override
    @Transactional
    public void createCompanyAssets(List<CompanyAssetDTO> companyAssets, Integer companyId) {
        if (companyAssets == null || companyAssets.isEmpty()) {
            return;
        }

        for (CompanyAssetDTO dto : companyAssets) {
            if (dto == null) {
                continue;
            }
            MultipartFile[] files = dto.getFile();
            if (files == null || files.length == 0) {
                continue;
            }
            MultipartFile file = files[0];
            if (file == null || file.isEmpty() || file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()) {
                continue;
            }

            validateCompanyAssetFiles(files);

            try {
                // Upload asset to S3 (using "COMPANY_ASSETS" bucket config)
                S3UploadResult uploadResult = s3StorageService.uploadFile(file, "COMPANY_ASSETS");
                String s3Key = uploadResult.getS3Key();

                // Check if asset already exists for this company and asset type
                CompanyAsset existingAsset = companyAssetRepository.findByCompanyIdAndAssetType(companyId, dto.getAssetType());
                if (existingAsset != null) {
                    String oldFilePath = existingAsset.getFilePath();
                    if (oldFilePath != null && !oldFilePath.isBlank()) {
                        try {
                            s3StorageService.deleteFile(oldFilePath, "COMPANY_ASSETS");
                            log.info("Deleted old company asset from S3: {}", oldFilePath);
                        } catch (Exception ex) {
                            log.warn("Failed to delete old company asset from S3: {}", oldFilePath, ex);
                        }
                    }
                    existingAsset.setFilePath(s3Key);
                    companyAssetRepository.save(existingAsset);
                    log.info("Updated company asset {} for companyId={}", dto.getAssetType(), companyId);
                } else {
                    CompanyAsset newAsset = new CompanyAsset();
                    newAsset.setCompanyId(companyId);
                    newAsset.setAssetType(dto.getAssetType());
                    newAsset.setFilePath(s3Key);
                    companyAssetRepository.save(newAsset);
                    log.info("Created new company asset {} for companyId={}", dto.getAssetType(), companyId);
                }
            } catch (Exception e) {
                log.error("Failed to upload company asset {} to S3", dto.getAssetType(), e);
                throw new RuntimeException("Asset upload to S3 failed: " + e.getMessage(), e);
            }
        }
    }

    public CompanyAsset convertCompanyAssetDtoToEntity(CompanyAssetDTO dto) {
        CompanyAsset companyAsset = new CompanyAsset();
        companyAsset.setAssetType(dto.getAssetType());
        companyAsset.setFilePath(dto.getFilePath());
        companyAsset.setCompanyId(dto.getCompanyId());
        companyAsset.setId(dto.getId());
        return companyAsset;
    }

    @Override
    public byte[] getAssetBytes(Integer companyId, String assetType) {
        if (companyId == null || assetType == null) {
            return null;
        }
        CompanyAsset asset = companyAssetRepository.findByCompanyIdAndAssetType(companyId, assetType.toUpperCase());
        if (asset == null || asset.getFilePath() == null || asset.getFilePath().isBlank()) {
            return null;
        }
        String filePath = asset.getFilePath();
        try {
            Path localPath = Path.of(filePath);
            if (Files.exists(localPath)) {
                return Files.readAllBytes(localPath);
            }
            return s3StorageService.downloadFile(filePath, "COMPANY_ASSETS");
        } catch (Exception e) {
            log.error("Failed to read company asset {} for companyId={} path={}", assetType, companyId, filePath, e);
            return null;
        }
    }

    @Override
    public Integer resolveCompanyId(Integer tokenCompanyId, Long staffId) {
        if (tokenCompanyId != null) {
            return tokenCompanyId;
        }
        if (staffId == null) {
            return null;
        }
        return companyRepository.findCompanyByStaffId(staffId).map(Company::getCompanyId).orElse(null);
    }

    /**
     * Fetches the asset record, reads the file from local disk or downloads from S3,
     * and returns a ready-to-use base64 data URI.
     * Returns null if no asset found or file cannot be read.
     */
    @Override
    public String getAssetAsBase64(Integer companyId, String assetType) {
        Optional<CompanyAsset> opt = Optional.ofNullable(companyAssetRepository.findByCompanyIdAndAssetType(companyId, assetType));

        if (opt.isEmpty()) {
            log.warn("No asset found for companyId={} type={}", companyId, assetType);
            return null;
        }

        String filePath = opt.get().getFilePath();
        if (filePath == null || filePath.isBlank()) {
            log.warn("Asset record exists but filePath is empty for companyId={} type={}", companyId, assetType);
            return null;
        }

        try {
            byte[] bytes;
            // Check if it's a local file path
            Path localPath = Path.of(filePath);
            if (Files.exists(localPath)) {
                bytes = Files.readAllBytes(localPath);
            } else {
                // Otherwise retrieve from S3
                bytes = s3StorageService.downloadFile(filePath, "COMPANY_ASSETS");
            }

            return Base64.getEncoder().encodeToString(bytes);

        } catch (Exception e) {
            log.error("Failed to read asset from local disk or S3 path={}: {}", filePath, e.getMessage());
            return null;   // template handles null → shows placeholder box
        }
    }


    @Override
    public GenericDataDTO getCompany(Integer companyId) {
        GenericDataDTO response = new GenericDataDTO();
        try {

            Company company = companyRepository.findById(companyId).orElse(null);
            if (company == null) {
                response.setResponseMessege("Company not found");
                response.setResponseCode(404);
                return response;
            }

            response.setResponseMessege("Company fetched successfully");
            response.setResponseCode(200);
            response.setData(mapToCompanyDTOWithAssets(company));

        } catch (Exception e) {
            response.setResponseMessege("Failed to fetch company");
            response.setResponseCode(500);
        }
        return response;
    }

    @Override
    public GenericDataDTO getCompanyByStaffId(Long staffId) {

        log.info("Fetching company details for staffId: {}", staffId);

        GenericDataDTO response = new GenericDataDTO();

        try {
            Company company = companyRepository.findCompanyByStaffId(staffId).orElseThrow(() -> {
                        log.warn("Company not found for staffId: {}", staffId);

                        return new ResourceNotFoundException(
                                "Company",
                                "staffId",
                                new Exception()
                        );
                    });

            response.setData(mapToCompanyDTOWithAssets(company));
            response.setResponseCode(HttpStatus.OK.value());
            response.setResponseMessege("Company details fetched successfully.");

            log.info("Company details fetched successfully. CompanyId: {}, staffId: {}",
                    company.getCompanyId(),
                    staffId);

        } catch (ResourceNotFoundException ex) {

            response.setResponseCode(HttpStatus.NO_CONTENT.value());
            response.setResponseMessege(ex.getMessage());

            log.warn("No company found for staffId: {}", staffId);

        } catch (Exception ex) {

            response.setResponseCode(HttpStatus.INTERNAL_SERVER_ERROR.value());
            response.setResponseMessege("Failed to fetch company details.");

            log.error("Unexpected error while fetching company details for staffId: {}",
                    staffId,
                    ex);
        }

        return response;
    }

    private CompanyDTO mapToCompanyDTOWithAssets(Company company) {
        String name = company.getCompanyName() != null ? company.getCompanyName().trim() : "";
        int spaceIdx = name.indexOf(' ');
        String first = spaceIdx > 0 ? name.substring(0, spaceIdx) : name;
        String rest  = spaceIdx > 0 ? name.substring(spaceIdx)    : "";

        CompanyDTO dto = CompanyDTO.builder()
                .companyId(company.getCompanyId())
                .companyName(name)
                .companyNameFirst(first)
                .companyNameRest(rest)
                .companyEmail(company.getCompanyEmail())
                .whatsappNumber(company.getWhatsappNumber())
                .contactNo1(company.getContactNo1())
                .contactNo2(company.getContactNo2())
                .landlineNo(company.getLandlineNo())
                .tollFreeNumber(company.getTollFreeNumber())
                .panNumber(company.getPanNumber())
                .gstNumber(company.getGstNumber())
                .address(company.getAddress())
                .country(company.getCountry())
                .state(company.getState())
                .city(company.getCity())
                .branch(company.getBranch())
                .mainBranch(company.getMainBranch())
                .companyUUID(company.getCompanyUUID())
                .website(company.getWebsite())
                .isActive(company.getIsActive())
                .businessType(company.getBusinessType())
                .legalName(company.getLegalName())
                .tradeName(company.getTradeName())
                .gstRegType(company.getGstRegType())
                .stateCode(company.getStateCode())
                .pincode(company.getPincode())
                .gtaTaxMode(company.getGtaTaxMode())
                .udyamNo(company.getUdyamNo())
                .upiId(company.getUpiId())
                .brandColor(company.getBrandColor())
                .documentLanguage(company.getDocumentLanguage())
                .tagline(company.getTagline())
                .watermarkMode(company.getWatermarkMode())
                .badges(badgeService.view(company.getCompanyId()))
                .defaultTerms(company.getDefaultTerms())
                .signatoryName(company.getSignatoryName())
                .signatoryDesignation(company.getSignatoryDesignation())
                .enabledModules(optionListService.modulesFor(company.getBusinessType()))
                .build();
                dto.setActive(company.getIsActive());
        CompanyBankDetails bank = bankDetailsRepository.findByCompanyId(company.getCompanyId()).orElse(null);
        if (bank != null) {
            dto.setBankName(nz(bank.getBankName()));
            dto.setAccountHolder(nz(bank.getAccountHolder()));
            dto.setAccountNo(nz(bank.getAccountNo()));
            dto.setIfscCode(nz(bank.getIfscCode()));
            dto.setBankBranch(nz(bank.getBranchName()));
        }
        List<CompanyAsset> assets = companyAssetRepository.findByCompanyId(company.getCompanyId());
        List<String> missing = missingProfileItems(company, bank, assets);
        dto.setMissingProfileItems(missing);
        dto.setProfileComplete(missing.isEmpty());
        if (assets != null && !assets.isEmpty()) {
            List<CompanyAssetDTO> assetDTOs = new ArrayList<>();
            for (CompanyAsset asset : assets) {
                CompanyAssetDTO aDto = new CompanyAssetDTO();
                aDto.setId(asset.getId());
                aDto.setCompanyId(asset.getCompanyId());
                aDto.setAssetType(asset.getAssetType());
                aDto.setFilePath(asset.getFilePath());
                
                String filePath = asset.getFilePath();
                if (filePath != null && !filePath.isBlank()) {
                    try {
                        Path localPath = Path.of(filePath);
                        if (!Files.exists(localPath)) {
                            String url = s3StorageService.getViewableUrl(filePath, "COMPANY_ASSETS");
                            aDto.setFileUrl(url);
                        }
                    } catch (Exception e) {
                        log.warn("Could not generate URL for asset: {}", e.getMessage());
                    }
                }
                assetDTOs.add(aDto);
            }
            dto.setAssets(assetDTOs);
        }
        return dto;
    }

    // ── Business profile helpers ─────────────────────────────────────

    /**
     * Fills defaults and checks the GST/business fields. Returns an error message for
     * the user, or null when the profile is valid.
     */
    String normalizeBusinessProfile(Company c) {
        c.setBusinessType(upperOrNull(c.getBusinessType()));
        c.setGstRegType(upperOrNull(c.getGstRegType()));
        c.setGtaTaxMode(upperOrNull(c.getGtaTaxMode()));
        if (c.getBusinessType() == null) {
            c.setBusinessType(optionListService.defaultCode(OptionLists.BUSINESS_TYPE));
        }
        if (!optionListService.isValid(OptionLists.BUSINESS_TYPE, c.getBusinessType())) {
            return "Unknown business type: " + c.getBusinessType();
        }
        c.setGstNumber(upperOrNull(c.getGstNumber()));
        c.setPanNumber(upperOrNull(c.getPanNumber()));
        c.setPincode(blankToNull(c.getPincode()));
        c.setLegalName(blankToNull(c.getLegalName()));
        c.setTradeName(blankToNull(c.getTradeName()));

        if (c.getGstNumber() != null && !GSTIN.matcher(c.getGstNumber()).matches()) {
            return "GSTIN format is invalid (example: 24ABCDE1234F1Z5).";
        }
        if (c.getPanNumber() != null && !PAN.matcher(c.getPanNumber()).matches()) {
            return "PAN format is invalid (example: ABCDE1234F).";
        }
        if (c.getPincode() != null && !c.getPincode().matches("[1-9][0-9]{5}")) {
            return "Pincode must be 6 digits.";
        }
        if (c.getGstRegType() == null) {
            // With a GSTIN: the default registered type; without: the first type that needs no GSTIN.
            c.setGstRegType(c.getGstNumber() != null
                    ? optionListService.defaultCode(OptionLists.GST_REG_TYPE)
                    : optionListService.list(OptionLists.GST_REG_TYPE).stream()
                        .map(o -> o.getCode())
                        .filter(code -> !optionListService.requiresGstin(code))
                        .findFirst().orElse(null));
        }
        if (!optionListService.isValid(OptionLists.GST_REG_TYPE, c.getGstRegType())) {
            return "Unknown GST registration type: " + c.getGstRegType();
        }
        if (optionListService.requiresGstin(c.getGstRegType())) {
            if (c.getGstNumber() == null) {
                return "GSTIN is required for a GST-registered company. Choose 'Not registered' if you don't have one.";
            }
            String panInGstin = c.getGstNumber().substring(2, 12);
            if (c.getPanNumber() == null) {
                c.setPanNumber(panInGstin);
            } else if (!c.getPanNumber().equals(panInGstin)) {
                return "PAN doesn't match the PAN inside the GSTIN (" + panInGstin + ").";
            }
            String gstState = optionListService.stateCodeFromGstin(c.getGstNumber());
            if (gstState == null) {
                return "GSTIN starts with an unknown state code.";
            }
            String addressState = optionListService.stateCodeFromName(c.getState());
            if (addressState != null && !addressState.equals(gstState)) {
                return "GSTIN is registered in " + optionListService.stateName(gstState)
                        + " but the address state is " + c.getState() + ".";
            }
            c.setStateCode(gstState);
        } else {
            c.setGstNumber(null);
            c.setStateCode(optionListService.stateCodeFromName(c.getState()));
        }

        if (optionListService.isGtaBusiness(c.getBusinessType())) {
            if (c.getGtaTaxMode() == null) {
                c.setGtaTaxMode(optionListService.defaultCode(OptionLists.GTA_TAX_MODE));
            }
            if (!optionListService.isValid(OptionLists.GTA_TAX_MODE, c.getGtaTaxMode())) {
                return "Unknown GTA tax mode: " + c.getGtaTaxMode();
            }
        } else {
            c.setGtaTaxMode(null);
        }
        if (c.getLegalName() == null) {
            c.setLegalName(c.getCompanyName());
        }
        if (c.getBrandColor() != null) {
            c.setBrandColor(blankToNull(c.getBrandColor().toUpperCase()));
        }
        if (c.getWatermarkMode() != null) {
            c.setWatermarkMode(blankToNull(c.getWatermarkMode().toUpperCase()));
            if (c.getWatermarkMode() != null && !optionListService.isValid(OptionLists.WATERMARK_MODE, c.getWatermarkMode())) {
                return "Unknown watermark: " + c.getWatermarkMode();
            }
        }
        if (c.getTagline() != null) {
            c.setTagline(blankToNull(c.getTagline().trim()));
        }
        if (c.getDocumentLanguage() != null) {
            c.setDocumentLanguage(blankToNull(c.getDocumentLanguage().toUpperCase()));
            if (c.getDocumentLanguage() != null && !optionListService.isValid(OptionLists.DOCUMENT_LANGUAGE, c.getDocumentLanguage())) {
                return "Unknown document language: " + c.getDocumentLanguage();
            }
        }
        return null;
    }

    /** Copies the new profile fields from an update request. null = unchanged, "" = clear. */
    private void applyProfileUpdates(Company existing, CompanyDTO dto) {
        if (dto.getBusinessType() != null) existing.setBusinessType(dto.getBusinessType());
        if (dto.getGstRegType() != null) existing.setGstRegType(dto.getGstRegType());
        if (dto.getGtaTaxMode() != null) existing.setGtaTaxMode(dto.getGtaTaxMode());
        if (dto.getGstNumber() != null) existing.setGstNumber(dto.getGstNumber());
        if (dto.getPanNumber() != null) existing.setPanNumber(dto.getPanNumber());
        if (dto.getLandlineNo() != null) existing.setLandlineNo(blankToNull(dto.getLandlineNo()));
        if (dto.getTollFreeNumber() != null) existing.setTollFreeNumber(blankToNull(dto.getTollFreeNumber()));
        if (dto.getBranch() != null) existing.setBranch(blankToNull(dto.getBranch()));
        if (dto.getMainBranch() != null) existing.setMainBranch(blankToNull(dto.getMainBranch()));
        if (dto.getLegalName() != null) existing.setLegalName(blankToNull(dto.getLegalName()));
        if (dto.getTradeName() != null) existing.setTradeName(blankToNull(dto.getTradeName()));
        if (dto.getPincode() != null) existing.setPincode(blankToNull(dto.getPincode()));
        if (dto.getUdyamNo() != null) existing.setUdyamNo(blankToNull(dto.getUdyamNo()));
        if (dto.getUpiId() != null) existing.setUpiId(blankToNull(dto.getUpiId()));
        if (dto.getBrandColor() != null) existing.setBrandColor(blankToNull(dto.getBrandColor()));
        if (dto.getDocumentLanguage() != null) existing.setDocumentLanguage(blankToNull(dto.getDocumentLanguage()));
        if (dto.getTagline() != null) existing.setTagline(blankToNull(dto.getTagline()));
        if (dto.getWatermarkMode() != null) existing.setWatermarkMode(blankToNull(dto.getWatermarkMode()));
        if (dto.getDefaultTerms() != null) existing.setDefaultTerms(blankToNull(dto.getDefaultTerms()));
        if (dto.getSignatoryName() != null) existing.setSignatoryName(blankToNull(dto.getSignatoryName()));
        if (dto.getSignatoryDesignation() != null) {
            existing.setSignatoryDesignation(blankToNull(dto.getSignatoryDesignation()));
        }
    }

    private String validateBank(CompanyDTO dto) {
        String ifsc = upperOrNull(dto.getIfscCode());
        if (ifsc != null && !IFSC.matcher(ifsc).matches()) {
            return "IFSC code should look like SBIN0001234.";
        }
        String acc = blankToNull(dto.getAccountNo());
        if (acc != null && !acc.matches("[0-9A-Za-z]{6,34}")) {
            return "Bank account number should be 6 to 34 letters or digits.";
        }
        return null;
    }

    /** Saves bank details when the request carries any bank field. */
    private void saveBankDetails(Integer companyId, CompanyDTO dto) {
        boolean hasAny = blankToNull(dto.getBankName()) != null || blankToNull(dto.getAccountNo()) != null
                || blankToNull(dto.getIfscCode()) != null || blankToNull(dto.getAccountHolder()) != null
                || blankToNull(dto.getBankBranch()) != null;
        if (!hasAny) {
            return;
        }
        CompanyBankDetails bank = bankDetailsRepository.findByCompanyId(companyId).orElseGet(() -> {
            CompanyBankDetails b = new CompanyBankDetails();
            b.setCompanyId(companyId);
            return b;
        });
        bank.setBankName(blankToNull(dto.getBankName()));
        bank.setAccountHolder(blankToNull(dto.getAccountHolder()));
        bank.setAccountNo(blankToNull(dto.getAccountNo()));
        bank.setIfscCode(upperOrNull(dto.getIfscCode()));
        bank.setBranchName(blankToNull(dto.getBankBranch()));
        bankDetailsRepository.save(bank);
    }

    /** What still needs filling in before documents look complete. Shown as a banner in the app. */
    private List<String> missingProfileItems(Company c, CompanyBankDetails bank, List<CompanyAsset> assets) {
        List<String> missing = new ArrayList<>();
        Set<String> assetTypes = new HashSet<>();
        if (assets != null) {
            for (CompanyAsset a : assets) {
                if (a.getAssetType() != null) assetTypes.add(a.getAssetType().toUpperCase());
            }
        }
        if (c.getPincode() == null) missing.add("PINCODE");
        if (bank == null || bank.getAccountNo() == null || bank.getIfscCode() == null) missing.add("BANK_DETAILS");
        if (!assetTypes.contains("LOGO")) missing.add("LOGO");
        if (!assetTypes.contains("SEAL") && !assetTypes.contains("STAMP")) missing.add("SEAL");
        if (!assetTypes.contains("SIGNATURE")) missing.add("SIGNATURE");
        if (c.getSignatoryName() == null) missing.add("SIGNATORY_NAME");
        return missing;
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String upperOrNull(String v) {
        String t = blankToNull(v);
        return t == null ? null : t.toUpperCase();
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }

    /** Infer MIME type from file extension. */
    private String detectMimeType(String path) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".png"))  return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif"))  return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".svg"))  return "image/svg+xml";
        return "image/jpeg";   // safe default
    }
}
