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
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.hr.RoleGuardService;
import com.cargosetu.hr.StaffJobService;
import java.time.LocalDate;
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
    private final StaffJobService staffJob;
    private final AccessScopeService access;
    private final RoleGuardService guard;
    private final PermissionRepo permissionRepo;

    /** Filters for the staff list; every field optional. */
    public record StaffFilter(String search, String status, String designation, Long roleId, Long branchId, Long managerId) {
        public static StaffFilter none() {
            return new StaffFilter(null, null, null, null, null, null);
        }
    }

    public StaffService(StaffRepository staffRepository, RolesRepo rolesRepo, DepartmentRepo departmentRepo, RolesImpl rolesService, StaffMapper staffMapper, PermissionMapper permissionMapper, ApplicationEventPublisher eventPublisher, S3StorageService s3StorageService, MobileOwnershipService mobileOwnershipService,
                        StaffJobService staffJob, AccessScopeService access, RoleGuardService guard, PermissionRepo permissionRepo) {
        this.mobileOwnershipService = mobileOwnershipService;
        this.staffJob = staffJob;
        this.access = access;
        this.guard = guard;
        this.permissionRepo = permissionRepo;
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
        // Job, private and salary fields go through StaffJobService (codes checked, permissions applied).
        clearJobFields(staff);
        staff.setUuid(generatedUUID);
        if (staffDTO.getEmail() != null && staffDTO.getEmail().isBlank()) {
            staffDTO.setEmail(null);
            staff.setEmail(null);
        }
        String userNamePrefix = (staffDTO.getEmail() != null && staffDTO.getEmail().contains("@"))
                ? staffDTO.getEmail().substring(0, staffDTO.getEmail().indexOf("@"))
                : (staffDTO.getMobileNumber() != null ? staffDTO.getMobileNumber().replaceAll("\\D", "") : "staff");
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
            if(staffDTO.getEmail() == null){
                throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"email is required!!");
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

            Staff shell = new Staff();
            shell.setCompanyId(staffCompanyId);
            guard.checkRoleChange(shell, List.of(), roleAndPermissions, this::scopesOfRole, this::permissionByCode);

            staff.setRoles(new HashSet<>(roleAndPermissions));
            // Every staff member can log in (mobile OTP, or this password).
            staff.setIsActive(true);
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
        if (!isAdmin) {
            staffJob.apply(staff, staffDTO, true, false);
            staffJob.ensureEmployeeCode(staff);
        }
        Staff savedStaff = staffRepository.save(staff);
        if (!isAdmin) {
            staffJob.ensureDriverProfile(savedStaff);
        }
        staffDTO = out(savedStaff);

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
        Optional<Staff> staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false);
        if(staff.isPresent()){
            access.require(PERM_READ, staffId, staff.get().getCompanyId());
            return out(staff.get());
        }
        return null;
    }

    public StaffDTO getMyProfile(Long staffId) {
        Optional<Staff> staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false);
        if(staff.isPresent()){
            return out(staff.get());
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
        if (!staffId.equals(access.me().staffId())) {
            access.require(PERM_UPDATE, staff.getStaffId(), staff.getCompanyId());
        }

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

        return out(saved);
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
        if (!staffId.equals(access.me().staffId())) {
            access.require(PERM_UPDATE, staff.getStaffId(), staff.getCompanyId());
        }
        String oldKey = staff.getProfileImageUrl();
        staff.setProfileImageUrl(null);
        stampAudit(staff);
        Staff saved = staffRepository.save(staff);
        deleteFromS3Quietly(oldKey);
        log.info("Profile image removed for staffId={}", staffId);
        return out(saved);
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

        staffJob.apply(staff, staffDTO, false, true);
        stampAudit(staff);
        Staff saved = staffRepository.save(staff);
        log.info("Self profile updated for staffId={}", staffId);
        return out(saved);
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
        if(staffDTO.getLastName() == null){
            staffDTO.setLastName("");
        }
        if(staffDTO.getMobileCode() == null || staffDTO.getMobileCode().isBlank()){
            throw new CustomValidationException(HttpStatus.EXPECTATION_FAILED.value(),"please choose correct mobile country code");
        }
        // Email is optional for staff (they log in with mobile OTP); self sign-up checks it in saveStaff.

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
            access.require(PERM_DELETE, staff.getStaffId(), staff.getCompanyId());
            guard.checkCanRemove(staff);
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
        // Without an email there is nothing to clash on (user names are generated).
        if (staffDTO.getEmail() == null || staffDTO.getEmail().isBlank()) {
            return false;
        }
        return staffRepository.findByEmail(staffDTO.getEmail().trim()).isPresent();
    }

    static final String PERM_READ = "STAFF_READ";
    static final String PERM_UPDATE = "STAFF_UPDATE";
    static final String PERM_DELETE = "STAFF_DELETE";
    static final String PERM_EXIT = "STAFF_EXIT";

    /** Staff as the API returns it: photo URL, flags, and private details hidden from viewers who may not see them. */
    private StaffDTO out(Staff staff) {
        StaffDTO dto = withProfileImage(staffMapper.toDto(staff));
        if (ApplicationUtils.getCurrentUser() == null) {
            // Self sign-up: nobody is logged in yet.
            return dto;
        }
        return staffJob.view(dto, staff);
    }

    /** Fields the mapper copied from the request that must go through StaffJobService instead. */
    private static void clearJobFields(Staff s) {
        s.setEmployeeCode(null);
        s.setDesignationCode(null);
        s.setEmploymentType(null);
        s.setPayType(null);
        s.setJoiningDate(null);
        s.setConfirmationDate(null);
        s.setExitDate(null);
        s.setExitReason(null);
        s.setExitNote(null);
        s.setEmploymentStatus(null);
        s.setReportingManagerId(null);
        s.setBranchId(null);
        s.setShiftId(null);
        s.setDateOfBirth(null);
        s.setGender(null);
        s.setBloodGroup(null);
        s.setEmergencyContactName(null);
        s.setEmergencyContactPhone(null);
        s.setPermanentAddress(null);
        s.setBankAccountHolder(null);
        s.setBankAccountNumber(null);
        s.setBankIfsc(null);
        s.setBankName(null);
        s.setUpiId(null);
        s.setPanNumber(null);
        s.setAadhaarLast4(null);
        s.setUanNumber(null);
        s.setEsicNumber(null);
        s.setSalary(null);
    }

    private Map<String, com.cargosetu.hr.AccessScope> scopesOfRole(Role role) {
        return access.scopesOf(List.of(role));
    }

    private com.cargosetu.model.Permission permissionByCode(String code) {
        return permissionRepo.findByCodeAndIsDeletedIsFalse(code).orElse(null);
    }

    private static boolean has(String v) {
        return v != null && !v.isBlank();
    }

    /**
     * Admin / HR edit of a staff record. Fields left out (null) keep their value; an empty string
     * clears an optional text. Role, salary and private-detail changes follow RoleGuardService and
     * the STAFF_PII_VIEW / SALARY_VIEW permissions.
     */
    @Transactional
    public StaffDTO updateStaff(Long staffId, StaffDTO staffDTO) {
        if (staffId == null || staffId <= 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Invalid staff id");
        }
        Optional<Staff> dbStaffOpt = staffRepository.findByStaffIdAndIsDeleted(staffId, false);
        if (dbStaffOpt.isEmpty()) {
            return null;
        }
        Staff dbStaff = dbStaffOpt.get();
        access.require(PERM_UPDATE, dbStaff.getStaffId(), dbStaff.getCompanyId());
        guard.checkCanEdit(dbStaff);

        if (has(staffDTO.getEmail()) && !staffDTO.getEmail().trim().equalsIgnoreCase(dbStaff.getEmail())) {
            Staff duplicate = staffRepository.findByEmail(staffDTO.getEmail().trim()).orElse(null);
            if (duplicate != null && !duplicate.getStaffId().equals(staffId)) {
                throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "Username/email already exists");
            }
        }

        if (staffDTO.getFirstName() != null) {
            if (staffDTO.getFirstName().isBlank()) {
                throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "First name cannot be blank");
            }
            dbStaff.setFirstName(staffDTO.getFirstName().trim());
        }
        if (staffDTO.getLastName() != null) dbStaff.setLastName(staffDTO.getLastName().trim());
        if (staffDTO.getEmail() != null) dbStaff.setEmail(has(staffDTO.getEmail()) ? staffDTO.getEmail().trim() : null);
        if (staffDTO.getStaffType() != null) dbStaff.setStaffType(staffDTO.getStaffType());
        // The profile photo is owned by the dedicated upload/remove endpoints. A read hands
        // clients a presigned URL in profileImageUrl, so only an explicit profileImageKey
        // may change it here — otherwise the stored S3 key is preserved.
        if (staffDTO.getProfileImageKey() != null) {
            dbStaff.setProfileImageUrl(staffDTO.getProfileImageKey().isBlank()
                    ? null
                    : staffDTO.getProfileImageKey());
        }
        if (staffDTO.getAlternateMobile() != null) dbStaff.setAlternateMobile(staffDTO.getAlternateMobile());
        if (staffDTO.getAddress() != null) dbStaff.setAddress(staffDTO.getAddress());
        if (staffDTO.getCity() != null) dbStaff.setCity(staffDTO.getCity());
        if (staffDTO.getState() != null) dbStaff.setState(staffDTO.getState());
        if (staffDTO.getPincode() != null) dbStaff.setPincode(staffDTO.getPincode());
        if (staffDTO.getLicenseNumber() != null) dbStaff.setLicenseNumber(has(staffDTO.getLicenseNumber()) ? staffDTO.getLicenseNumber().trim() : null);
        if (staffDTO.getLicenseExpiryDate() != null) dbStaff.setLicenseExpiryDate(staffDTO.getLicenseExpiryDate());
        if (staffDTO.getIsActive() != null && !staffDTO.getIsActive().equals(dbStaff.getIsActive())) {
            if (!staffDTO.getIsActive()) {
                guard.checkCanRemove(dbStaff);
            }
            dbStaff.setIsActive(staffDTO.getIsActive());
        }
        // Moving a staff member to another company is a superadmin-only action, not a
        // routine profile update — otherwise any company admin could silently reassign
        // their own (or anyone else's) staff to a different company via this field.
        if (ApplicationUtils.getCurrentUser().getStaffId().equals(1L) && staffDTO.getCompanyId() != null) {
            dbStaff.setCompanyId(staffDTO.getCompanyId());
        }
        if (has(staffDTO.getMobileNumber())) {
            mobileOwnershipService.applyStaffMobile(dbStaff,
                    has(staffDTO.getMobileCode()) ? staffDTO.getMobileCode() : dbStaff.getMobileCode(),
                    staffDTO.getMobileNumber());
        }

        if (staffDTO.getDepartment() != null && staffDTO.getDepartment().getDepartmentId() != null) {
            Optional<Department> department = departmentRepo.findById(staffDTO.getDepartment().getDepartmentId());
            department.ifPresent(d -> {
                if (d.getCompanyId() == null || d.getCompanyId().equals(dbStaff.getCompanyId())) {
                    dbStaff.setDepartment(d);
                }
            });
        }

        if (has(staffDTO.getPassword())) {
            dbStaff.setPassword(new BCryptPasswordEncoder().encode(staffDTO.getPassword()));
        }
        if (has(staffDTO.getUserName())) {
            dbStaff.setUserName(staffDTO.getUserName());
        }
        if (staffDTO.getRoleIds() != null && !staffDTO.getRoleIds().isEmpty()) {
            List<Role> after = rolesRepo.findAllById(staffDTO.getRoleIds()).stream()
                    .filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
                    .toList();
            guard.checkRoleChange(dbStaff, new ArrayList<>(dbStaff.getRoles()), after,
                    this::scopesOfRole, this::permissionByCode);
            dbStaff.setRoles(new HashSet<>(after));
        }

        staffJob.apply(dbStaff, staffDTO, false, false);
        staffJob.ensureEmployeeCode(dbStaff);

        dbStaff.setUpdatedAt(ApplicationUtils.getCurrentDateTime());
        dbStaff.setUpdatedByName(getCurrentUserName(ApplicationUtils.getCurrentUser()));
        dbStaff.setUpdatedById(ApplicationUtils.getCurrentUser().getStaffId());
        Staff savedStaff = staffRepository.save(dbStaff);
        staffJob.ensureDriverProfile(savedStaff);

        StaffDTO savedDTO = out(savedStaff);
        savedDTO.setRoleIds(savedStaff.getRoles().stream().map(Role::getRolesId).collect(Collectors.toSet()));
        return savedDTO;
    }

    /** Staff the caller may see under STAFF_READ (own / team / branch / company), filtered, newest first. */
    @Transactional
    public Page<StaffDTO> getAllStaff(LoggedInUser user, Pageable pageable, StaffFilter filter) throws Exception {

        if(user.getStaffId() == 1){
            return staffRepository.findAll(pageable).map(this::out);
        }
        if(Objects.isNull(user.getCompanyId())){
            throw new Exception("Company not found,create Company first!");
        }
        StaffFilter f = filter == null ? StaffFilter.none() : filter;
        Set<Long> visible = access.visibleOwnerIds(PERM_READ);
        String q = has(f.search()) ? f.search().trim().toLowerCase() : null;
        List<Staff> matches = staffRepository.findAllByCompanyIdAndIsDeletedFalse(user.getCompanyId()).stream()
                .filter(s -> visible == null || visible.contains(s.getStaffId()))
                .filter(s -> !has(f.status()) || f.status().equalsIgnoreCase(
                        s.getEmploymentStatus() == null ? StaffJobService.ACTIVE : s.getEmploymentStatus()))
                .filter(s -> !has(f.designation()) || f.designation().equalsIgnoreCase(s.getDesignationCode()))
                .filter(s -> f.branchId() == null || f.branchId().equals(s.getBranchId()))
                .filter(s -> f.managerId() == null || f.managerId().equals(s.getReportingManagerId()))
                .filter(s -> f.roleId() == null || s.getRoles().stream().anyMatch(r -> f.roleId().equals(r.getRolesId())))
                .filter(s -> q == null || matchesSearch(s, q))
                .sorted(Comparator.comparing(Staff::getStaffId).reversed())
                .toList();
        int from = (int) Math.min((long) pageable.getPageNumber() * pageable.getPageSize(), matches.size());
        int to = Math.min(from + pageable.getPageSize(), matches.size());
        List<StaffDTO> page = matches.subList(from, to).stream().map(this::out).toList();
        return new org.springframework.data.domain.PageImpl<>(page, pageable, matches.size());
    }

    public Page<StaffDTO> getAllStaff(LoggedInUser user, Pageable pageable) throws Exception {
        return getAllStaff(user, pageable, StaffFilter.none());
    }

    private static boolean matchesSearch(Staff s, String q) {
        String all = String.join(" ",
                Objects.toString(s.getFirstName(), ""), Objects.toString(s.getLastName(), ""),
                Objects.toString(s.getMobileNumber(), ""), Objects.toString(s.getEmail(), ""),
                Objects.toString(s.getEmployeeCode(), "")).toLowerCase();
        return all.contains(q);
    }

    // ── Exit, rejoin, ownership ─────────────────────────────────────────────

    @Transactional
    public StaffDTO exitStaff(Long staffId, LocalDate exitDate, String exitReason, String note) {
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Staff not found"));
        access.require(PERM_EXIT, staff.getStaffId(), staff.getCompanyId());
        guard.checkCanRemove(staff);
        if (StaffJobService.EXITED.equals(staff.getEmploymentStatus())) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, "This staff member has already left");
        }
        return out(staffJob.exit(staff, exitDate, exitReason, note));
    }

    @Transactional
    public StaffDTO rejoinStaff(Long staffId) {
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Staff not found"));
        access.require(PERM_EXIT, staff.getStaffId(), staff.getCompanyId());
        guard.checkCanEdit(staff);
        return out(staffJob.rejoin(staff));
    }

    @Transactional
    public StaffDTO makeOwner(Long staffId) {
        Staff staff = staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> new CustomValidationException(CommonStatusCode.NOT_FOUND, "Staff not found"));
        staffJob.transferOwnership(staff);
        return out(staff);
    }
}
