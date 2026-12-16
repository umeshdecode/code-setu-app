package com.cargosetu.hr;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Company;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.CommonStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.*;

/**
 * Answers "may the logged-in staff member do X to this record?" with permission scopes:
 * OWN (their records), TEAM (plus everyone reporting to them), BRANCH, COMPANY.
 * <p>
 * Company admins and the super admin hold every permission with COMPANY scope. A permission held
 * through several roles gets the widest of their scopes. The answer is worked out once per request.
 */
@Service
public class AccessScopeService {

    private static final String CACHE_KEY = AccessScopeService.class.getName() + ".me";

    private final StaffRepository staffRepository;
    private final CompanyRepository companyRepository;
    private final RolePermissionScopeRepository scopeRepository;
    private final TransactionTemplate readOnly;

    public AccessScopeService(StaffRepository staffRepository, CompanyRepository companyRepository,
                              RolePermissionScopeRepository scopeRepository,
                              PlatformTransactionManager transactionManager) {
        this.staffRepository = staffRepository;
        this.companyRepository = companyRepository;
        this.scopeRepository = scopeRepository;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    /** What the current user holds, worked out from the database. */
    public static final class Me {
        final Long staffId;
        final Integer companyId;
        final Long branchId;
        final boolean superAdmin;
        final boolean companyAdmin;
        final boolean owner;
        /** Permission code -> widest scope held. */
        final Map<String, AccessScope> scopes;
        Set<Long> team; // lazily filled

        Me(Long staffId, Integer companyId, Long branchId, boolean superAdmin, boolean companyAdmin,
           boolean owner, Map<String, AccessScope> scopes) {
            this.staffId = staffId;
            this.companyId = companyId;
            this.branchId = branchId;
            this.superAdmin = superAdmin;
            this.companyAdmin = companyAdmin;
            this.owner = owner;
            this.scopes = scopes;
        }

        public Long staffId() { return staffId; }
        public Integer companyId() { return companyId; }
        public boolean superAdmin() { return superAdmin; }
        public boolean companyAdmin() { return companyAdmin; }
        public boolean owner() { return owner; }
        public Map<String, AccessScope> scopes() { return Collections.unmodifiableMap(scopes); }
    }

    public Me me() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            Object cached = attrs.getAttribute(CACHE_KEY, RequestAttributes.SCOPE_REQUEST);
            if (cached instanceof Me m) return m;
        }
        // Self-calls skip the proxy, so open the transaction here (lazy roles and permissions).
        Me me = readOnly.execute(status -> load());
        if (attrs != null) attrs.setAttribute(CACHE_KEY, me, RequestAttributes.SCOPE_REQUEST);
        return me;
    }

    private Me load() {
        LoggedInUser user = ApplicationUtils.getCurrentUser();
        if (user == null || user.getStaffId() == null) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_UNAUTHORIZED);
        }
        Staff staff = staffRepository.findById(user.getStaffId()).orElse(null);
        if (staff == null) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_UNAUTHORIZED);
        }
        Set<Role> roles = staff.getRoles() == null ? Set.of() : staff.getRoles();
        boolean superAdmin = user.getStaffId() == 1L || roles.stream()
                .anyMatch(r -> CommonConstants.RolesConstants.SUPERADMIN.equals(r.getCode()));
        boolean companyAdmin = roles.stream()
                .anyMatch(r -> CommonConstants.RolesConstants.COMPANY_ADMIN.equals(r.getCode()) && !Boolean.TRUE.equals(r.getIsDeleted()));
        boolean owner = isOwner(staff);
        return new Me(staff.getStaffId(), staff.getCompanyId(), staff.getBranchId(), superAdmin, companyAdmin, owner,
                scopesOf(roles));
    }

    /** Widest scope per permission code over the given roles (deleted roles ignored). */
    public Map<String, AccessScope> scopesOf(Collection<Role> roles) {
        Map<String, AccessScope> out = new HashMap<>();
        List<Role> live = roles.stream().filter(r -> !Boolean.TRUE.equals(r.getIsDeleted())).toList();
        if (live.isEmpty()) return out;
        Map<String, String> rows = new HashMap<>();
        List<Long> ids = live.stream().map(Role::getRolesId).filter(Objects::nonNull).toList();
        if (!ids.isEmpty()) {
            for (RolePermissionScope s : scopeRepository.findByRoleIdIn(ids)) {
                rows.put(s.getRoleId() + ":" + s.getPermissionId(), s.getScope());
            }
        }
        for (Role r : live) {
            boolean builtIn = CommonConstants.RolesConstants.COMPANY_ADMIN.equals(r.getCode())
                    || CommonConstants.RolesConstants.SUPERADMIN.equals(r.getCode());
            if (r.getPermissions() == null) continue;
            for (Permission p : r.getPermissions()) {
                if (p == null || p.getCode() == null || Boolean.TRUE.equals(p.getIsDeleted())) continue;
                AccessScope s = builtIn ? AccessScope.COMPANY
                        : AccessScope.parse(rows.get(r.getRolesId() + ":" + p.getId()));
                out.merge(p.getCode().toUpperCase(), s, AccessScope::wider);
            }
        }
        return out;
    }

    private boolean isOwner(Staff staff) {
        if (staff.getCompanyId() == null) return false;
        Company company = companyRepository.findById(staff.getCompanyId()).orElse(null);
        if (company == null) return false;
        Long ownerId = company.getOwnerStaffId() != null ? company.getOwnerStaffId() : company.getCreatedById();
        return Objects.equals(ownerId, staff.getStaffId());
    }

    /** Scope with which the current user holds a permission, or null when they do not hold it. */
    public AccessScope scopeOf(String permissionCode) {
        Me me = me();
        if (me.superAdmin || me.companyAdmin) return AccessScope.COMPANY;
        AccessScope best = null;
        for (String code : PermissionCodes.satisfying(permissionCode)) {
            best = AccessScope.wider(best, me.scopes.get(code));
        }
        return best;
    }

    public boolean holds(String permissionCode) {
        return scopeOf(permissionCode) != null;
    }

    /**
     * May the current user use {@code permissionCode} on a record that belongs to (or was made by)
     * {@code ownerStaffId} in company {@code recordCompanyId}? Their own records always pass when they
     * hold the permission at all.
     */
    public boolean canAccess(String permissionCode, Long ownerStaffId, Integer recordCompanyId) {
        Me me = me();
        if (me.superAdmin) return true;
        if (recordCompanyId == null || !recordCompanyId.equals(me.companyId)) return false;
        AccessScope scope = scopeOf(permissionCode);
        if (scope == null) return false;
        return reaches(me, scope, ownerStaffId);
    }

    public void require(String permissionCode, Long ownerStaffId, Integer recordCompanyId) {
        if (!canAccess(permissionCode, ownerStaffId, recordCompanyId)) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    /**
     * Staff ids whose records the current user may see with this permission, or null for
     * "everyone in the company". Empty when they do not hold the permission.
     */
    public Set<Long> visibleOwnerIds(String permissionCode) {
        Me me = me();
        AccessScope scope = scopeOf(permissionCode);
        if (scope == null) return Set.of();
        return switch (scope) {
            case COMPANY -> null;
            case OWN -> Set.of(me.staffId);
            case TEAM -> teamOf(me);
            case BRANCH -> me.branchId == null ? null : branchMembers(me);
        };
    }

    private boolean reaches(Me me, AccessScope scope, Long ownerStaffId) {
        if (scope == AccessScope.COMPANY) return true;
        if (ownerStaffId != null && ownerStaffId.equals(me.staffId)) return true;
        if (ownerStaffId == null) return false;
        return switch (scope) {
            case OWN -> false;
            case TEAM -> teamOf(me).contains(ownerStaffId);
            case BRANCH -> me.branchId == null || branchMembers(me).contains(ownerStaffId);
            default -> true;
        };
    }

    /** The user and everyone below them in the reporting tree. */
    private Set<Long> teamOf(Me me) {
        if (me.team != null) return me.team;
        Map<Long, List<Long>> reports = new HashMap<>();
        for (Staff s : staffRepository.findAllByCompanyIdAndIsDeletedFalse(me.companyId)) {
            if (s.getReportingManagerId() != null) {
                reports.computeIfAbsent(s.getReportingManagerId(), k -> new ArrayList<>()).add(s.getStaffId());
            }
        }
        me.team = reportingTree(me.staffId, reports);
        return me.team;
    }

    /** {@code root} plus everyone under it; safe against loops in bad data. */
    static Set<Long> reportingTree(Long root, Map<Long, List<Long>> reports) {
        Set<Long> seen = new LinkedHashSet<>();
        Deque<Long> todo = new ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            Long id = todo.poll();
            if (!seen.add(id)) continue;
            todo.addAll(reports.getOrDefault(id, List.of()));
        }
        return seen;
    }

    private Set<Long> branchMembers(Me me) {
        Set<Long> out = new HashSet<>();
        out.add(me.staffId);
        for (Staff s : staffRepository.findAllByCompanyIdAndIsDeletedFalse(me.companyId)) {
            if (Objects.equals(s.getBranchId(), me.branchId)) out.add(s.getStaffId());
        }
        return out;
    }

    /** True when {@code candidate} reports to {@code manager}, directly or further down. */
    public boolean reportsTo(Integer companyId, Long candidate, Long manager) {
        Map<Long, List<Long>> reports = new HashMap<>();
        for (Staff s : staffRepository.findAllByCompanyIdAndIsDeletedFalse(companyId)) {
            if (s.getReportingManagerId() != null) {
                reports.computeIfAbsent(s.getReportingManagerId(), k -> new ArrayList<>()).add(s.getStaffId());
            }
        }
        return reportingTree(manager, reports).contains(candidate);
    }
}
