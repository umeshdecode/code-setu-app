package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.dto.RolesDTO;
import com.cargosetu.dto.StaffDTO;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.mapper.PermissionMapper;
import com.cargosetu.mapper.StaffMapper;
import com.cargosetu.model.Department;
import com.cargosetu.model.Role;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.DepartmentRepo;
import com.cargosetu.repo.RolesRepo;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.impl.RolesImpl;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.SecurityUtils;
import com.cargosetu.utils.UUIDGenerator;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.context.ApplicationEventPublisher;
import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import java.util.Map;
import java.util.List;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class StaffService {

    /** Bucket config key (tbl_s3_bucket_config) used for staff profile photos. */
    public static final String PROFILE_IMAGE_CONFIG_KEY = "PROFILE_IMAGES";

    /** Image types accepted for a profile photo. */
    private static final Set<String> ALLOWED_IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");

    /** Hard cap on the uploaded photo size (5 MB). */
    private static final long MAX_PROFILE_IMAGE_BYTES = 5L * 1024 * 1024;

    private final StaffRepository staffRepository;
    private final RolesRepo rolesRepo;
    private final DepartmentRepo departmentRepo;
    private final RolesImpl rolesService;
    private final StaffMapper staffMapper;
    private final PermissionMapper permissionMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final S3StorageService s3StorageService;
    private final MobileOwnershipService mobileOwnershipService;

    public StaffService(StaffRepository staffRepository, RolesRepo rolesRepo, DepartmentRepo departmentRepo, RolesImpl rolesService, StaffMapper staffMapper, PermissionMapper permissionMapper, ApplicationEventPublisher eventPublisher, S3StorageService s3StorageService, MobileOwnershipService mobileOwnershipService) {
        this.mobileOwnershipService = mobileOwnershipService;
        this.staffRepository = staffRepository;
        this.rolesRepo = rolesRepo;
        this.departmentRepo = departmentRepo;
        this.rolesService = rolesService;
        this.staffMapper = staffMapper;
        this.permissionMapper = permissionMapper;
        this.eventPublisher = eventPublisher;
        this.s3StorageService = s3StorageService;
    }

    private String getModuleName(){
        return "Staff[StaffService]";
    }

    private String getCurrentUserName(LoggedInUser user){
        if(user == null){
            return "-";
        }
        String firstName = user.getFirstName() != null ? user.getFirstName() : "";
        String lastName = user.getLastName() != null ? user.getLastName() : "";
        return (firstName + " " + lastName).isBlank() ? "-" : firstName + " " + lastName;
    }

    @Transactional
    public StaffDTO saveStaff(StaffDTO staffDTO,boolean isAdmin){
        validateCreateStaffRequest(staffDTO);

        String generatedUUID = UUIDGenerator.generate();
        Staff staff = staffMapper.toEntity(staffDTO);
        staff.setUuid(generatedUUID);
        String userNamePrefix = (staffDTO.getEmail() != null && staffDTO.getEmail().contains("@"))
                ? staffDTO.getEmail().substring(0, staffDTO.getEmail().indexOf("@"))
                : staffDTO.getEmail();
        staff.setUserName(userNamePrefix + staff.getUuid().substring(4));
        // set user staff default role
        if(isAdmin){
            // company owner: every permission except super-admin-only ones (kept in sync)
            Role role = rolesService.createCompanyAdminDefaultRole();
            staff.setRoles(Set.of(role));
            // StaffDTO defaults isActive to false; a self sign-up must be active, or the
            // token refresh rejects the account and the app logs the owner out.
            staff.setIsActive(true);
            if(staffDTO.getPassword() == null || staffDTO.getPassword().isBlank()){
                throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR,"Password is required");
            }
        }else {
            List<Role> roleAndPermissions = staffDTO.getRoleIds() != null
                    ? rolesRepo.findAllById(staffDTO.getRoleIds())
                    : Collections.emptyList();
            
            LoggedInUser currentUser = ApplicationUtils.getCurrentUser();
            Integer staffCompanyId = staffDTO.getCompanyId() != null ? staffDTO.getCompanyId() : (currentUser != null ? currentUser.getCompanyId() : null);
            for (Role r : roleAndPermissions) {
                if (r.getCompanyId() != null && !r.getCompanyId().equals(staffCompanyId)) {
                    throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Cannot assign roles belonging to another company");
                }
            }

            staff.setRoles(new HashSet<>(roleAndPermissions));
            if(staffDTO.getPassword() == null || staffDTO.getPassword().isBlank()){
                staffDTO.setPassword(ApplicationUtils.generateRandomPassword(10));
            }
        }

        String plainPassword = staffDTO.getPassword();
        String encode = new BCryptPasswordEncoder().encode(plainPassword);
        staff.setPassword(encode);

        staff.setDepartment(null);
        if(staffDTO.getDepartment() != null && staffDTO.getDepartment().getDepartmentId() != null){
            departmentRepo.findById(staffDTO.getDepartment().getDepartmentId()).ifPresent(staff::setDepartment);
        }

        LoggedInUser currentUser = ApplicationUtils.getCurrentUser();
        if(currentUser != null){
            staff.setCreatedBy(currentUser.getStaffId());
            staff.setCreatedByName(getCurrentUserName(currentUser));
            staff.setCompanyId(staffDTO.getCompanyId() != null
                    ? staffDTO.getCompanyId()
                    : currentUser.getCompanyId());
        }
        staff.setMobileNeedsUpdate(false);
        staff.setMobileVerified(false);
        mobileOwnershipService.applyStaffMobile(staff, staffDTO.getMobileCode(), staffDTO.getMobileNumber());
        Staff savedStaff = staffRepository.save(staff);
        staffDTO = withProfileImage(staffMapper.toDto(savedStaff));

        // Publish generic email and SMS events
        Map<String, Object> variables = Map.of(
            "staffId", savedStaff.getStaffId(),
            "email", savedStaff.getEmail() != null ? savedStaff.getEmail() : "",
            "name", (savedStaff.getFirstName() != null ? savedStaff.getFirstName() : "") + " " + (savedStaff.getLastName() != null ? savedStaff.getLastName() : ""),
            "username", savedStaff.getUserName() != null ? savedStaff.getUserName() : "",
            "password", plainPassword != null ? plainPassword : ""
        );
        // New staff get the welcome in their own language, else in the language of whoever added them.
        String staffLanguage = savedStaff.getPreferredLanguage() != null
                ? savedStaff.getPreferredLanguage() : com.cargosetu.i18n.Lang.current();
        if (savedStaff.getEmail() != null && !savedStaff.getEmail().isBlank()) {
            eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.STAFF_CREATED,
                List.of(savedStaff.getEmail()),
                NotificationChannel.EMAIL,
                variables,
                staffLanguage
            ));
        }
        if (savedStaff.getMobileNumber() != null && !savedStaff.getMobileNumber().isBlank()) {
            eventPublisher.publishEvent(new GenericNotificationEvent(
                NotificationEventType.STAFF_CREATED,
                List.of(savedStaff.getMobileNumber()),
                NotificationChannel.SMS,
                variables,
                staffLanguage
            ));
        }

        return staffDTO;
    }



    /**
     * New company owner from a verified Google account. Same defaults as /auth/user/register
     * (owner role, active, uuid/username) but no mobile yet: the app asks for one and verifies
     * it by OTP. The password is random; the owner can log in with Google or OTP, or reset it.
     */
    @Transactional
    public Staff createOwnerFromGoogle(String email, String firstName, String lastName, String googleSub) {
        Staff staff = new Staff();
        staff.setUuid(UUIDGenerator.generate());
        String prefix = email.contains("@") ? email.substring(0, email.indexOf("@")) : email;
        staff.setUserName(prefix + staff.getUuid().substring(4));
        staff.setEmail(email);
        staff.setFirstName(firstName != null && !firstName.isBlank() ? firstName : prefix);
        staff.setLastName(lastName != null ? lastName : "");
        staff.setGoogleSub(googleSub);
        staff.setRoles(new HashSet<>(Set.of(rolesService.createCompanyAdminDefaultRole())));
        staff.setIsActive(true);
        staff.setMobileNeedsUpdate(false);
        staff.setMobileVerified(false);
        staff.setPassword(new BCryptPasswordEncoder().encode(ApplicationUtils.generateRandomPassword(16)));
        return staffRepository.save(staff);
    }

    public StaffDTO getStaffById(Long staffId) {
        Optional<Staff> staff = staffRepository.findById(staffId);
        if(staff.isPresent()){
            SecurityUtils.verifyStaffAccess(staffId, staff.get().getCompanyId());
            return withProfileImage(staffMapper.toDto(staff.get()));
        }
        return null;
    }

    public StaffDTO getMyProfile(Long staffId) {
        Optional<Staff> staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false);
        if(staff.isPresent()){
            return withProfileImage(staffMapper.toDto(staff.get()));
        }
        return null;
    }

    // ── Profile image ─────────────────────────────────────────────────────────

    /**
     * Moves the persisted S3 object key into {@code profileImageKey} and replaces
     * {@code profileImageUrl} with a viewable (public or presigned) URL so clients can
     * render the photo directly. Safe to call with a null/blank key.
     */
    private StaffDTO withProfileImage(StaffDTO dto) {
        if (dto == null) {
            return null;
        }
        String storedKey = dto.getProfileImageUrl();
        dto.setProfileImageKey(storedKey);
        if (storedKey == null || storedKey.isBlank()) {
            dto.setProfileImageUrl(null);
            return dto;
        }
        // Already an absolute URL (legacy rows) — hand it back untouched.
        if (storedKey.startsWith("http://") || storedKey.startsWith("https://")) {
            return dto;
        }
        try {
            dto.setProfileImageUrl(s3StorageService.getViewableUrl(storedKey, PROFILE_IMAGE_CONFIG_KEY));
        } catch (Exception e) {
            log.warn("Could not build viewable URL for profile image key {}: {}", storedKey, e.getMessage());
            dto.setProfileImageUrl(null);
        }
        return dto;
    }

    /**
     * Uploads (or replaces) a staff member's profile photo in S3 and persists the new
     * object key. The previous object, if any, is deleted on a best-effort basis.
     *
     * @return the updated staff profile with a viewable image URL, or {@code null} if no such staff
     */
    @Transactional
    public StaffDTO saveProfileImage(Long staffId, MultipartFile file) {
        if (staffId == null || staffId <= 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid staff id");
        }
        validateProfileImage(file);

        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false).orElse(null);
        if (staff == null) {
            return null;
        }
        SecurityUtils.verifyCompanyAccess(staff.getCompanyId());

        String oldKey = staff.getProfileImageUrl();
        try {
            S3UploadResult uploaded = s3StorageService.uploadFile(
                    file, PROFILE_IMAGE_CONFIG_KEY, "staff/" + staffId + "/");
            staff.setProfileImageUrl(uploaded.getS3Key());
        } catch (Exception e) {
            log.error("Profile image upload failed for staffId={}", staffId, e);
            throw new CustomValidationException(CommonStatusCode.INTERNAL_SERVER_ERROR,
                    "Profile image upload failed: " + e.getMessage());
        }

        stampAudit(staff);
        Staff saved = staffRepository.save(staff);
        deleteFromS3Quietly(oldKey);
        log.info("Profile image updated for staffId={} key={}", staffId, saved.getProfileImageUrl());

        return withProfileImage(staffMapper.toDto(saved));
    }

    /**
     * Removes a staff member's profile photo from S3 and clears the stored key.
     *
     * @return the updated staff profile, or {@code null} if no such staff
     */
    @Transactional
    public StaffDTO removeProfileImage(Long staffId) {
        if (staffId == null || staffId <= 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid staff id");
        }
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false).orElse(null);
        if (staff == null) {
            return null;
        }
        SecurityUtils.verifyCompanyAccess(staff.getCompanyId());
        String oldKey = staff.getProfileImageUrl();
        staff.setProfileImageUrl(null);
        stampAudit(staff);
        Staff saved = staffRepository.save(staff);
        deleteFromS3Quietly(oldKey);
        log.info("Profile image removed for staffId={}", staffId);
        return withProfileImage(staffMapper.toDto(saved));
    }

    /**
     * Photo bytes for a staff member, read through the same S3 client that uploads them.
     * {@code viewerCompanyId} (null for the user themself) must match the staff's company.
     */
    public byte[] getProfileImageBytes(Long staffId, Integer viewerCompanyId, boolean self) {
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false).orElse(null);
        if (staff == null) {
            return null;
        }
        if (!self && (viewerCompanyId == null || !viewerCompanyId.equals(staff.getCompanyId()))) {
            return null;
        }
        String key = staff.getProfileImageUrl();
        if (key == null || key.isBlank() || key.startsWith("http://") || key.startsWith("https://")) {
            return null;
        }
        try {
            return s3StorageService.downloadFile(key, PROFILE_IMAGE_CONFIG_KEY);
        } catch (Exception e) {
            log.error("Could not read profile image for staffId={} key={}", staffId, key, e);
            return null;
        }
    }

    private void validateProfileImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Profile image file is required");
        }
        if (file.getSize() > MAX_PROFILE_IMAGE_BYTES) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR,
                    "Profile image must be 5 MB or smaller");
        }
        String fileName = file.getOriginalFilename();
        if (fileName == null || fileName.isBlank()) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Profile image file name is invalid");
        }
        int dotIndex = fileName.lastIndexOf('.');
        String extension = dotIndex > 0 ? fileName.substring(dotIndex + 1).toLowerCase() : "";
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(extension)) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR,
                    "Only jpg, jpeg, png and webp images are allowed");
        }
    }

    /** Best-effort S3 cleanup — a failed delete must not roll back the profile update. */
    private void deleteFromS3Quietly(String s3Key) {
        if (s3Key == null || s3Key.isBlank()
                || s3Key.startsWith("http://") || s3Key.startsWith("https://")) {
            return;
        }
        try {
            s3StorageService.deleteFile(s3Key, PROFILE_IMAGE_CONFIG_KEY);
            log.info("Deleted old profile image from S3: {}", s3Key);
        } catch (Exception e) {
            log.warn("Failed to delete old profile image {}: {}", s3Key, e.getMessage());
        }
    }

    private void stampAudit(Staff staff) {
        LoggedInUser currentUser = ApplicationUtils.getCurrentUser();
        staff.setUpdatedAt(ApplicationUtils.getCurrentDateTime());
        staff.setUpdatedByName(getCurrentUserName(currentUser));
        if (currentUser != null) {
            staff.setUpdatedById(currentUser.getStaffId());
        }
    }

    /**
     * Self-service profile update. Only fields a staff member is allowed to change about
     * themselves are applied — roles, permissions, company, salary, staff type, active flag
     * and password are deliberately untouched here.
     *
     * @return the updated profile, or {@code null} if no such staff
     */
    @Transactional
    public StaffDTO updateMyProfile(Long staffId, StaffDTO staffDTO) {
        if (staffId == null || staffId <= 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid staff id");
        }
        if (staffDTO == null) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid request");
        }
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false).orElse(null);
        if (staff == null) {
            return null;
        }

        if (staffDTO.getFirstName() != null && staffDTO.getFirstName().isBlank()) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "First name cannot be blank");
        }
        if (staffDTO.getLastName() != null && staffDTO.getLastName().isBlank()) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Last name cannot be blank");
        }
        if (staffDTO.getEmail() != null && !staffDTO.getEmail().isBlank()
                && !staffDTO.getEmail().equalsIgnoreCase(staff.getEmail())) {
            Staff duplicate = staffRepository.findByEmail(staffDTO.getEmail()).orElse(null);
            if (duplicate != null && !duplicate.getStaffId().equals(staffId)) {
                throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Email already in use");
            }
            staff.setEmail(staffDTO.getEmail());
        }

        applyIfPresent(staffDTO.getFirstName(), staff::setFirstName);
        applyIfPresent(staffDTO.getLastName(), staff::setLastName);
        boolean codeSent = staffDTO.getMobileCode() != null && !staffDTO.getMobileCode().isBlank();
        boolean numberSent = staffDTO.getMobileNumber() != null && !staffDTO.getMobileNumber().isBlank();
        if (codeSent || numberSent) {
            mobileOwnershipService.applyStaffMobile(staff,
                    codeSent ? staffDTO.getMobileCode().trim() : staff.getMobileCode(),
                    numberSent ? staffDTO.getMobileNumber().trim() : staff.getMobileNumber());
        }
        applyIfPresent(staffDTO.getAlternateMobile(), staff::setAlternateMobile);
        applyIfPresent(staffDTO.getAddress(), staff::setAddress);
        applyIfPresent(staffDTO.getCity(), staff::setCity);
        applyIfPresent(staffDTO.getState(), staff::setState);
        applyIfPresent(staffDTO.getPincode(), staff::setPincode);
        applyIfPresent(staffDTO.getLicenseNumber(), staff::setLicenseNumber);
        if (staffDTO.getLicenseExpiryDate() != null) {
            staff.setLicenseExpiryDate(staffDTO.getLicenseExpiryDate());
        }
        if (staffDTO.getProfileImageKey() != null) {
            staff.setProfileImageUrl(staffDTO.getProfileImageKey().isBlank() ? null : staffDTO.getProfileImageKey().trim());
        } else if (staffDTO.getProfileImageUrl() != null) {
            staff.setProfileImageUrl(staffDTO.getProfileImageUrl().isBlank() ? null : staffDTO.getProfileImageUrl().trim());
        }

        stampAudit(staff);
        Staff saved = staffRepository.save(staff);
        log.info("Self profile updated for staffId={}", staffId);
        return withProfileImage(staffMapper.toDto(saved));
    }

    /** Applies a value only when the client actually sent one (non-null, non-blank). */
    private void applyIfPresent(String value, java.util.function.Consumer<String> setter) {
        if (value != null && !value.isBlank()) {
            setter.accept(value.trim());
        }
    }

    private StaffDTO convertStaffToDTO(Staff staff) {
        StaffDTO staffDTO = new StaffDTO();
        staffDTO.setIsActive(staff.getIsActive());
        staffDTO.setStaffId(staffDTO.getStaffId());
        staffDTO.setMobileCode(staff.getMobileCode());
        staffDTO.setEmail(staff.getEmail());
        staffDTO.setUuid(staff.getUuid());
        staffDTO.setFirstName(staff.getFirstName());
        staffDTO.setLastName(staff.getLastName());
        staffDTO.setUserName(staff.getUserName());
        Set<Role> roles = staff.getRoles();
        Set<RolesDTO> rolesDTOs = new HashSet<>();
        for(Role role : roles){
            RolesDTO rolesDTO = new RolesDTO();
            rolesDTO.setRoleName(role.getRoleName());
            rolesDTO.setCode(role.getCode());
            rolesDTO.setPermissions(role.getPermissions().stream().map(permissionMapper::toDto).collect(Collectors.toSet()));
            rolesDTO.setScope(role.getScope());
            rolesDTOs.add(rolesDTO);
        }
        staffDTO.setRoles(rolesDTOs);
        return staffDTO;
    }

    public boolean validateCreateStaffRequest(StaffDTO staffDTO) {

        if(staffDTO.getFirstName() == null || staffDTO.getFirstName().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"First Name cannot be blank");
        }
        if(staffDTO.getLastName() == null || staffDTO.getLastName().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"First Name cannot be blank");
        }
        if(staffDTO.getMobileCode() == null || staffDTO.getMobileCode().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"please choose correct mobile country code");
        }
        if(staffDTO.getEmail() == null || staffDTO.getEmail().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"email is required!!");
        }

        if(staffDTO.getMobileNumber() == null || staffDTO.getMobileNumber().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"please enter valid mobile number");
        }
//        if(staffDTO.getPassword() == null || staffDTO.getPassword().isBlank()){
//            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"Password is required");
//        }
//        if(staffDTO.getUserName() == null || staffDTO.getUserName().isBlank()){
//            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"please enter your preferred Username");
//        }
        return true;
    }

    @Transactional
    public Boolean deleteStaff(Long staffId) {
        if(staffId == null || staffId <= 0){
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR,"Invalid request!!");
        }
        Optional<Staff> dbStaff = staffRepository.findById(staffId);
        if(dbStaff.isPresent()){
            Staff staff = dbStaff.get();
            SecurityUtils.verifyCompanyAccess(staff.getCompanyId());
            staff.setIsDeleted(true);
            staff.setUpdatedAt(ApplicationUtils.getCurrentDateTime());
            staff.setUpdatedByName(getCurrentUserName(ApplicationUtils.getCurrentUser()));
            staff.setUpdatedById(ApplicationUtils.getCurrentUser().getStaffId());
            staffRepository.save(staff);
            log.info("Staff has been mark as deleted with staffId : {}", staffId);
            return true;
        }
        return false;
    }

    public Boolean isDuplicateUser(StaffDTO staffDTO) {
        Staff user = staffRepository.findByEmailOrUserName(staffDTO.getEmail(), staffDTO.getUserName()).orElse(null);
        return Objects.nonNull(user);
    }

    @Transactional
    public StaffDTO updateStaff(Long staffId, StaffDTO staffDTO) {
        if (staffId == null || staffId <= 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid staff id");
        }
        Optional<Staff> dbStaffOpt = staffRepository.findById(staffId);
        if (dbStaffOpt.isEmpty()) {
            return null;
        }
        Staff dbStaff = dbStaffOpt.get();
        SecurityUtils.verifyCompanyAccess(dbStaff.getCompanyId());

        Staff duplicate = staffRepository
                .findByEmailOrUserName(staffDTO.getEmail(), staffDTO.getUserName())
                .orElse(null);
        if (duplicate != null && !duplicate.getStaffId().equals(staffId)) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Username/email already exists");
        }

        String existingPassword = dbStaff.getPassword();
        String existingUserName = dbStaff.getUserName();

        dbStaff.setFirstName(staffDTO.getFirstName());
        dbStaff.setLastName(staffDTO.getLastName());
        dbStaff.setEmail(staffDTO.getEmail());
        dbStaff.setStaffType(staffDTO.getStaffType());
        // The profile photo is owned by the dedicated upload/remove endpoints. A read hands
        // clients a presigned URL in profileImageUrl, so only an explicit profileImageKey
        // may change it here — otherwise the stored S3 key is preserved.
        if (staffDTO.getProfileImageKey() != null) {
            dbStaff.setProfileImageUrl(staffDTO.getProfileImageKey().isBlank()
                    ? null
                    : staffDTO.getProfileImageKey());
        } else if (staffDTO.getProfileImageUrl() != null) {
            dbStaff.setProfileImageUrl(staffDTO.getProfileImageUrl().isBlank()
                    ? null
                    : staffDTO.getProfileImageUrl().trim());
        }
        dbStaff.setAlternateMobile(staffDTO.getAlternateMobile());
        dbStaff.setAddress(staffDTO.getAddress());
        dbStaff.setCity(staffDTO.getCity());
        dbStaff.setState(staffDTO.getState());
        dbStaff.setPincode(staffDTO.getPincode());
        dbStaff.setLicenseNumber(staffDTO.getLicenseNumber());
        dbStaff.setLicenseExpiryDate(staffDTO.getLicenseExpiryDate());
        dbStaff.setIsActive(staffDTO.getIsActive());
        // Moving a staff member to another company is a superadmin-only action, not a
        // routine profile update — otherwise any company admin could silently reassign
        // their own (or anyone else's) staff to a different company via this field.
        if (ApplicationUtils.getCurrentUser().getStaffId().equals(1L)) {
            dbStaff.setCompanyId(staffDTO.getCompanyId());
        }
        dbStaff.setSalary(staffDTO.getSalary());
        mobileOwnershipService.applyStaffMobile(dbStaff, staffDTO.getMobileCode(), staffDTO.getMobileNumber());

        if (staffDTO.getDepartment() != null && staffDTO.getDepartment().getDepartmentId() != null) {
            Optional<Department> department = departmentRepo.findById(staffDTO.getDepartment().getDepartmentId());
            department.ifPresent(dbStaff::setDepartment);
        }

        if (staffDTO.getPassword() == null || staffDTO.getPassword().isBlank()) {
            dbStaff.setPassword(existingPassword);
        } else {
            dbStaff.setPassword(new BCryptPasswordEncoder().encode(staffDTO.getPassword()));
        }
        if (staffDTO.getUserName() == null || staffDTO.getUserName().isBlank()) {
            dbStaff.setUserName(existingUserName);
        } else {
            dbStaff.setUserName(staffDTO.getUserName());
        }
        if (staffDTO.getRoleIds() != null && !staffDTO.getRoleIds().isEmpty()) {
            List<Role> roleAndPermissions = rolesRepo.findAllById(staffDTO.getRoleIds());

            LoggedInUser currentUser = ApplicationUtils.getCurrentUser();
            Integer staffCompanyId = staffDTO.getCompanyId() != null ? staffDTO.getCompanyId() : (currentUser != null ? currentUser.getCompanyId() : null);
            for (Role r : roleAndPermissions) {
                if (r.getCompanyId() != null && !r.getCompanyId().equals(staffCompanyId)) {
                    throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Cannot assign roles belonging to another company");
                }
            }

            dbStaff.setRoles(new HashSet<>(roleAndPermissions));
        }

        dbStaff.setUpdatedAt(ApplicationUtils.getCurrentDateTime());
        dbStaff.setUpdatedByName(getCurrentUserName(ApplicationUtils.getCurrentUser()));
        dbStaff.setUpdatedById(ApplicationUtils.getCurrentUser().getStaffId());
        Staff savedStaff = staffRepository.save(dbStaff);

        StaffDTO savedDTO = withProfileImage(staffMapper.toDto(savedStaff));
        savedDTO.setRoleIds(staffDTO.getRoleIds());
        return savedDTO;
    }

    @Transactional
    public Page<StaffDTO> getAllStaff(LoggedInUser user,Pageable pageable) throws Exception {

        if(user.getStaffId() == 1){
            return staffRepository.findAll(pageable).map(staff -> withProfileImage(staffMapper.toDto(staff)));
        }
        if(Objects.isNull(user.getCompanyId())){
            throw new Exception("Company not found,create Company first!");
        }
        return staffRepository.findAllByCompanyIdOrderByStaffIdDesc(user.getCompanyId(), pageable)
                .map(staff -> withProfileImage(staffMapper.toDto(staff)));
    }


}
