package com.cargosetu.hr;

import com.cargosetu.dto.StaffDTO;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Branch;
import com.cargosetu.model.Driver;
import com.cargosetu.model.Role;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.BranchRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.DriverVehicleAssignmentRepository;
import com.cargosetu.repo.RolesRepo;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Job profile rules for staff (S1): option-list codes, reporting manager, branch, employee code,
 * who may see or change private details and salary, exit / rejoin, ownership and the driver
 * profile that goes with the Driver designation.
 */
@Service
@Slf4j
public class StaffJobService {

    public static final String DESIGNATION = "DESIGNATION";
    public static final String EMPLOYMENT_TYPE = "EMPLOYMENT_TYPE";
    public static final String PAY_TYPE = "PAY_TYPE";
    public static final String EMPLOYMENT_STATUS = "EMPLOYMENT_STATUS";
    public static final String EXIT_REASON = "EXIT_REASON";
    public static final String GENDER = "GENDER";
    public static final String BLOOD_GROUP = "BLOOD_GROUP";
    public static final String EMPLOYEE_DOC_TYPE = "EMPLOYEE";

    public static final String ACTIVE = "ACTIVE";
    public static final String ON_NOTICE = "ON_NOTICE";
    public static final String EXITED = "EXITED";

    public static final String PERM_PII = "STAFF_PII_VIEW";
    public static final String PERM_SALARY = "SALARY_VIEW";

    private final OptionListService options;
    private final StaffRepository staffRepository;
    private final BranchRepository branchRepository;
    private final DocumentNumberService documentNumbers;
    private final AccessScopeService access;
    private final CompanyOwnerService owners;
    private final DriverRepository driverRepository;
    private final DriverVehicleAssignmentRepository assignmentRepository;
    private final RolesRepo rolesRepo;
    private final RoleTemplateService roleTemplates;
    private final com.cargosetu.attendance.ShiftRepository shiftRepository;
    private final com.cargosetu.attendance.AttendanceSetupService attendanceSetup;
    private final com.cargosetu.leave.LeaveSetupService leaveSetup;

    public StaffJobService(OptionListService options, StaffRepository staffRepository, BranchRepository branchRepository,
                           DocumentNumberService documentNumbers, AccessScopeService access, CompanyOwnerService owners,
                           DriverRepository driverRepository, DriverVehicleAssignmentRepository assignmentRepository,
                           RolesRepo rolesRepo, RoleTemplateService roleTemplates,
                           com.cargosetu.attendance.ShiftRepository shiftRepository,
                           com.cargosetu.attendance.AttendanceSetupService attendanceSetup,
                           com.cargosetu.leave.LeaveSetupService leaveSetup) {
        this.leaveSetup = leaveSetup;
        this.roleTemplates = roleTemplates;
        this.shiftRepository = shiftRepository;
        this.attendanceSetup = attendanceSetup;
        this.options = options;
        this.staffRepository = staffRepository;
        this.branchRepository = branchRepository;
        this.documentNumbers = documentNumbers;
        this.access = access;
        this.owners = owners;
        this.driverRepository = driverRepository;
        this.assignmentRepository = assignmentRepository;
        this.rolesRepo = rolesRepo;
    }

    private static CustomValidationException invalid(String message) {
        return new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, message);
    }

    /** Blank clears the value, null leaves it, anything else is trimmed and set. */
    private static void text(String value, Consumer<String> setter) {
        if (value == null) return;
        setter.accept(value.isBlank() ? null : value.trim());
    }

    private void code(String list, String value, Consumer<String> setter, String message) {
        if (value == null) return;
        if (value.isBlank()) {
            setter.accept(null);
            return;
        }
        String code = value.trim().toUpperCase();
        if (!options.isValid(list, code)) throw invalid(message);
        setter.accept(code);
    }

    /**
     * Copies job, personal and (when allowed) private and salary fields from the request.
     * {@code self} = the person is editing their own record through My profile.
     */
    public void apply(Staff target, StaffDTO dto, boolean creating, boolean self) {
        code(DESIGNATION, dto.getDesignationCode(), target::setDesignationCode, "Choose a designation from the list");
        code(EMPLOYMENT_TYPE, dto.getEmploymentType(), target::setEmploymentType, "Choose an employment type from the list");
        code(PAY_TYPE, dto.getPayType(), target::setPayType, "Choose a pay type from the list");
        code(GENDER, dto.getGender(), target::setGender, "Choose a gender from the list");
        code(BLOOD_GROUP, dto.getBloodGroup(), target::setBloodGroup, "Choose a blood group from the list");
        if (dto.getDateOfBirth() != null) {
            if (dto.getDateOfBirth().isAfter(LocalDate.now().minusYears(14))) {
                throw invalid("Date of birth looks wrong");
            }
            target.setDateOfBirth(dto.getDateOfBirth());
        }
        text(dto.getEmergencyContactName(), target::setEmergencyContactName);
        text(dto.getEmergencyContactPhone(), target::setEmergencyContactPhone);
        text(dto.getPermanentAddress(), target::setPermanentAddress);

        if (!self) {
            if (dto.getJoiningDate() != null) target.setJoiningDate(dto.getJoiningDate());
            if (dto.getConfirmationDate() != null) target.setConfirmationDate(dto.getConfirmationDate());
            applyManager(target, dto.getReportingManagerId());
            applyBranch(target, dto.getBranchId());
            applyShift(target, dto.getShiftId());
        }
        if (creating) {
            if (target.getEmploymentType() == null) target.setEmploymentType(options.defaultCode(EMPLOYMENT_TYPE));
            if (target.getPayType() == null) target.setPayType(options.defaultCode(PAY_TYPE));
            if (target.getJoiningDate() == null) target.setJoiningDate(LocalDate.now());
            target.setEmploymentStatus(ACTIVE);
        }

        boolean mayPrivate = self || creating && access.holds(PERM_PII)
                || target.getStaffId() != null && access.canAccess(PERM_PII, target.getStaffId(), target.getCompanyId());
        if (mayPrivate) {
            text(dto.getBankAccountHolder(), target::setBankAccountHolder);
            text(dto.getBankAccountNumber(), v -> target.setBankAccountNumber(v == null ? null : v.replaceAll("\\s", "")));
            text(dto.getBankIfsc(), v -> {
                if (v != null && !v.toUpperCase().matches("[A-Z]{4}0[A-Z0-9]{6}")) throw invalid("IFSC code looks wrong");
                target.setBankIfsc(v == null ? null : v.toUpperCase());
            });
            text(dto.getBankName(), target::setBankName);
            text(dto.getUpiId(), target::setUpiId);
            text(dto.getPanNumber(), v -> {
                if (v != null && !v.toUpperCase().matches("[A-Z]{5}[0-9]{4}[A-Z]")) throw invalid("PAN looks wrong");
                target.setPanNumber(v == null ? null : v.toUpperCase());
            });
            text(dto.getAadhaarLast4(), v -> {
                if (v != null && !v.matches("[0-9]{4}")) throw invalid("Enter only the last 4 digits of Aadhaar");
                target.setAadhaarLast4(v);
            });
            text(dto.getUanNumber(), target::setUanNumber);
            text(dto.getEsicNumber(), target::setEsicNumber);
        }
        boolean maySalary = !self && (creating && access.holds(PERM_SALARY)
                || target.getStaffId() != null && access.canAccess(PERM_SALARY, target.getStaffId(), target.getCompanyId()));
        if (maySalary && dto.getSalary() != null) {
            if (dto.getSalary() < 0) throw invalid("Salary cannot be negative");
            target.setSalary(dto.getSalary());
        }
    }

    private void applyManager(Staff target, Long managerId) {
        if (managerId == null) return;
        if (managerId <= 0) {
            target.setReportingManagerId(null);
            return;
        }
        if (Objects.equals(managerId, target.getStaffId())) throw invalid("A staff member cannot report to themself");
        Staff manager = staffRepository.findByStaffIdAndIsDeleted(managerId, false).orElse(null);
        if (manager == null || !Objects.equals(manager.getCompanyId(), target.getCompanyId())) {
            throw invalid("Reporting manager not found in your company");
        }
        if (target.getStaffId() != null && access.reportsTo(target.getCompanyId(), managerId, target.getStaffId())) {
            throw invalid("This manager already reports to this staff member");
        }
        target.setReportingManagerId(managerId);
    }

    private void applyBranch(Staff target, Long branchId) {
        if (branchId == null) return;
        if (branchId <= 0) {
            target.setBranchId(null);
            return;
        }
        Branch b = branchRepository.findById(branchId).orElse(null);
        if (b == null || b.getCompanyId() == null || b.getCompanyId().intValue() != Objects.requireNonNullElse(target.getCompanyId(), -1)) {
            throw invalid("Branch not found in your company");
        }
        target.setBranchId(branchId);
    }

    private void applyShift(Staff target, Long shiftId) {
        if (shiftId == null) return;
        if (shiftId <= 0) {
            target.setShiftId(null);
            return;
        }
        com.cargosetu.attendance.Shift shift = shiftRepository.findById(shiftId).orElse(null);
        if (shift == null || !Boolean.TRUE.equals(shift.getIsActive())
                || !Objects.equals(shift.getCompanyId(), target.getCompanyId())) {
            throw invalid("Shift not found in your company");
        }
        target.setShiftId(shiftId);
    }

    /** Gives the staff an employee code (ACV-E0001) when they have a company and none yet. Needs a transaction. */
    @Transactional
    public void ensureEmployeeCode(Staff staff) {
        if (staff.getCompanyId() == null || staff.getEmployeeCode() != null) return;
        staff.setEmployeeCode(documentNumbers.nextNumber(staff.getCompanyId(), EMPLOYEE_DOC_TYPE));
    }

    /** Read-only flags, manager name, and private details / salary hidden from viewers who may not see them. */
    public StaffDTO view(StaffDTO dto, Staff staff) {
        if (dto == null || staff == null) return dto;
        Long viewer = access.me().staffId();
        boolean self = Objects.equals(viewer, staff.getStaffId());
        dto.setOwner(owners.isOwner(staff));
        dto.setCompanyAdmin(RoleGuardService.isAdmin(staff));
        if (dto.getEmploymentStatus() == null) dto.setEmploymentStatus(ACTIVE);
        if (staff.getReportingManagerId() != null) {
            staffRepository.findById(staff.getReportingManagerId()).ifPresent(m ->
                    dto.setReportingManagerName(((m.getFirstName() == null ? "" : m.getFirstName()) + " "
                            + (m.getLastName() == null ? "" : m.getLastName())).trim()));
        }
        boolean privateOk = self || access.canAccess(PERM_PII, staff.getStaffId(), staff.getCompanyId());
        dto.setPrivateHidden(!privateOk);
        if (!privateOk) {
            dto.setBankAccountHolder(null);
            dto.setBankAccountNumber(null);
            dto.setBankIfsc(null);
            dto.setBankName(null);
            dto.setUpiId(null);
            dto.setPanNumber(null);
            dto.setAadhaarLast4(null);
            dto.setUanNumber(null);
            dto.setEsicNumber(null);
            dto.setDateOfBirth(null);
            dto.setPermanentAddress(null);
        }
        boolean salaryOk = self || access.canAccess(PERM_SALARY, staff.getStaffId(), staff.getCompanyId());
        dto.setSalaryHidden(!salaryOk);
        if (!salaryOk) dto.setSalary(null);
        dto.setPassword(null);
        dto.setPreviousPassword(null);
        return dto;
    }

    /** Marks the person as left: login off at once, driver profile inactive, vehicle assignments ended. */
    @Transactional
    public Staff exit(Staff staff, LocalDate exitDate, String exitReason, String note) {
        code(EXIT_REASON, exitReason == null ? "" : exitReason, staff::setExitReason, "Choose an exit reason from the list");
        staff.setExitDate(exitDate != null ? exitDate : LocalDate.now());
        staff.setExitNote(note == null || note.isBlank() ? null : note.trim());
        staff.setEmploymentStatus(EXITED);
        staff.setIsActive(false);
        stamp(staff);
        driverRepository.findByLoginStaffId(staff.getStaffId()).ifPresent(d -> {
            d.setStatus("INACTIVE");
            d.setUpdatedAt(LocalDateTime.now());
            driverRepository.save(d);
            assignmentRepository.findByDriverIdAndActiveTrue(d.getId()).forEach(a -> {
                a.setActive(false);
                a.setStatus("UNASSIGNED");
                a.setUnassignedAt(LocalDateTime.now());
                a.setRemarks("Driver left the company");
                assignmentRepository.save(a);
            });
        });
        return staffRepository.save(staff);
    }

    @Transactional
    public Staff rejoin(Staff staff) {
        staff.setEmploymentStatus(ACTIVE);
        staff.setExitDate(null);
        staff.setExitReason(null);
        staff.setExitNote(null);
        staff.setIsActive(true);
        stamp(staff);
        driverRepository.findByLoginStaffId(staff.getStaffId()).ifPresent(d -> {
            d.setStatus("ACTIVE");
            d.setUpdatedAt(LocalDateTime.now());
            driverRepository.save(d);
        });
        return staffRepository.save(staff);
    }

    /**
     * A staff member with the Driver designation gets a driver profile (for trips, vehicles and
     * the driver app) linked through driver.login_staff_id, and the DRIVER role.
     */
    @Transactional
    public void ensureDriverProfile(Staff staff) {
        if (staff.getDesignationCode() == null || staff.getCompanyId() == null) return;
        boolean driverDesignation = options.find(DESIGNATION, staff.getDesignationCode())
                .map(o -> OptionListService.parseMeta(o).path("driver").asBoolean(false))
                .orElse(false);
        if (!driverDesignation) return;
        if (driverRepository.findByLoginStaffId(staff.getStaffId()).isEmpty()) {
            Driver d = new Driver();
            d.setCompanyId(staff.getCompanyId());
            d.setStaffId(staff.getCreatedBy() != null ? staff.getCreatedBy() : staff.getStaffId());
            d.setLoginStaffId(staff.getStaffId());
            d.setName(((staff.getFirstName() == null ? "" : staff.getFirstName()) + " "
                    + (staff.getLastName() == null ? "" : staff.getLastName())).trim());
            d.setPhoneNumber(staff.getMobileNumber());
            d.setPhoneCountryCode(staff.getMobileCode());
            d.setEmail(staff.getEmail());
            d.setLicenseNumber(blankToNull(staff.getLicenseNumber()));
            d.setLicenseExpiryDate(staff.getLicenseExpiryDate());
            d.setAddress(staff.getAddress());
            d.setStatus("ACTIVE");
            d.setJoiningDate(staff.getJoiningDate());
            d.setCreatedAt(LocalDateTime.now());
            d.setUpdatedAt(LocalDateTime.now());
            driverRepository.save(d);
        }
        rolesRepo.findByCode("DRIVER").ifPresent(driverRole -> {
            if (staff.getRoles() == null) staff.setRoles(new HashSet<>());
            if (staff.getRoles().stream().noneMatch(r -> Objects.equals(r.getRolesId(), driverRole.getRolesId()))) {
                staff.getRoles().add(driverRole);
                staffRepository.save(staff);
            }
        });
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** Makes another active company admin the owner. Only the current owner may do this. */
    @Transactional
    public void transferOwnership(Staff newOwner) {
        AccessScopeService.Me me = access.me();
        if (!me.owner() && !me.superAdmin()) {
            throw new CustomValidationException(HttpStatus.FORBIDDEN.value(), "Only the owner can hand over ownership");
        }
        if (!Objects.equals(newOwner.getCompanyId(), me.companyId()) && !me.superAdmin()) {
            throw new CustomValidationException(HttpStatus.FORBIDDEN.value(), CommonStatusCode.MSG_FORBIDDEN);
        }
        if (!RoleGuardService.isAdmin(newOwner) || Boolean.FALSE.equals(newOwner.getIsActive())
                || EXITED.equals(newOwner.getEmploymentStatus())) {
            throw invalid("The new owner must be an active company admin");
        }
        owners.setOwner(newOwner.getCompanyId(), newOwner.getStaffId());
        log.info("Company {} ownership handed to staff {}", newOwner.getCompanyId(), newOwner.getStaffId());
    }

    private void stamp(Staff staff) {
        AccessScopeService.Me me = access.me();
        staff.setUpdatedAt(LocalDateTime.now());
        staff.setUpdatedById(me.staffId());
    }

    /**
     * A new company: its creator becomes the owner (designation Owner, first employee code) and the
     * company gets the ready-made roles for its business type.
     */
    @Transactional
    public void onCompanyCreated(Integer companyId, String businessType, Long ownerStaffId) {
        owners.setOwner(companyId, ownerStaffId);
        staffRepository.findById(ownerStaffId).ifPresent(owner -> {
            if (owner.getDesignationCode() == null) owner.setDesignationCode("OWNER");
            if (owner.getEmploymentStatus() == null) owner.setEmploymentStatus(ACTIVE);
            if (owner.getJoiningDate() == null) owner.setJoiningDate(LocalDate.now());
            ensureEmployeeCode(owner);
            staffRepository.save(owner);
        });
        roleTemplates.seedCompany(companyId, businessType);
        attendanceSetup.seedCompany(companyId);
        leaveSetup.seedCompany(companyId);
    }

    /** True when the role list contains the system DRIVER role. */
    public static boolean hasDriverRole(java.util.Collection<Role> roles) {
        return roles != null && roles.stream().anyMatch(r -> "DRIVER".equals(r.getCode()) && r.getCompanyId() == null);
    }
}
