package com.cargosetu.hr;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.model.Staff;
import com.cargosetu.utils.CommonConstants;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rules that keep roles safe when several people can manage staff:
 * <ul>
 *   <li>Nobody can give a permission (or a wider scope) they do not hold themselves.</li>
 *   <li>Only a company admin can make someone a company admin.</li>
 *   <li>The owner can never be demoted, removed or deactivated; only the owner can do that to
 *       another admin.</li>
 *   <li>Nobody removes or deactivates themself.</li>
 * </ul>
 */
@Service
public class RoleGuardService {

    private final AccessScopeService access;
    private final CompanyOwnerService owners;

    public RoleGuardService(AccessScopeService access, CompanyOwnerService owners) {
        this.access = access;
        this.owners = owners;
    }

    public static boolean isAdminRole(Role r) {
        return r != null && CommonConstants.RolesConstants.COMPANY_ADMIN.equals(r.getCode());
    }

    public static boolean isSuperAdminRole(Role r) {
        return r != null && CommonConstants.RolesConstants.SUPERADMIN.equals(r.getCode());
    }

    public static boolean isAdmin(Staff s) {
        return s != null && s.getRoles() != null && s.getRoles().stream().anyMatch(RoleGuardService::isAdminRole);
    }

    private static CustomValidationException refuse(String message) {
        return new CustomValidationException(HttpStatus.FORBIDDEN.value(), message);
    }

    /** Checks that the current user may hand out these permissions with these scopes. */
    public void checkCanGrant(Map<Permission, AccessScope> wanted) {
        AccessScopeService.Me me = access.me();
        for (Map.Entry<Permission, AccessScope> e : wanted.entrySet()) {
            Permission p = e.getKey();
            if (p.isSuperadminOnlyPermission() && !me.superAdmin()) {
                throw refuse("Only the platform admin can give this permission: " + p.getName());
            }
            AccessScope mine = access.scopeOf(p.getCode());
            if (mine == null || !mine.covers(e.getValue())) {
                throw refuse("You cannot give a permission you do not have: " + p.getName());
            }
        }
    }

    /**
     * Checks a change of {@code target}'s roles from {@code before} to {@code after}.
     * {@code roleScopes} gives each role's permission scopes (see AccessScopeService#scopesOf).
     */
    public void checkRoleChange(Staff target, Collection<Role> before, Collection<Role> after,
                                java.util.function.Function<Role, Map<String, AccessScope>> roleScopes,
                                java.util.function.Function<String, Permission> permissionByCode) {
        AccessScopeService.Me me = access.me();
        Set<Long> beforeIds = before.stream().map(Role::getRolesId).collect(Collectors.toSet());
        Set<Long> afterIds = after.stream().map(Role::getRolesId).collect(Collectors.toSet());
        boolean wasAdmin = before.stream().anyMatch(RoleGuardService::isAdminRole);
        boolean staysAdmin = after.stream().anyMatch(RoleGuardService::isAdminRole);

        for (Role r : after) {
            if (r.getCompanyId() != null && !Objects.equals(r.getCompanyId(), target.getCompanyId())) {
                throw refuse("Cannot assign roles belonging to another company");
            }
            if (isSuperAdminRole(r) && !me.superAdmin()) {
                throw refuse("Only the platform admin can give this role");
            }
        }
        for (Role r : after) {
            if (beforeIds.contains(r.getRolesId())) continue; // unchanged roles are not re-checked
            if (isAdminRole(r)) {
                if (!me.companyAdmin() && !me.superAdmin()) {
                    throw refuse("Only a company admin can make someone a company admin");
                }
                continue;
            }
            Map<Permission, AccessScope> wanted = new java.util.HashMap<>();
            roleScopes.apply(r).forEach((code, scope) -> {
                Permission p = permissionByCode.apply(code);
                if (p != null) wanted.put(p, scope);
            });
            checkCanGrant(wanted);
        }
        if (wasAdmin && !staysAdmin) {
            if (owners.isOwner(target)) {
                throw refuse("The owner always stays a company admin");
            }
            if (!me.owner() && !me.superAdmin() && !Objects.equals(me.staffId(), target.getStaffId())) {
                throw refuse("Only the owner can remove another company admin");
            }
        }
        if (!beforeIds.equals(afterIds) && Objects.equals(me.staffId(), target.getStaffId())
                && !me.companyAdmin() && !me.superAdmin()) {
            throw refuse("You cannot change your own roles");
        }
    }

    /** Delete, exit or deactivate: never the owner or yourself; another admin only by the owner. */
    public void checkCanRemove(Staff target) {
        AccessScopeService.Me me = access.me();
        if (Objects.equals(me.staffId(), target.getStaffId())) {
            throw refuse("You cannot remove or deactivate yourself");
        }
        if (owners.isOwner(target)) {
            throw refuse("The owner cannot be removed or deactivated");
        }
        if (isAdmin(target) && !me.owner() && !me.superAdmin()) {
            throw refuse("Only the owner can remove another company admin");
        }
    }

    /** Admin details are changed only by admins. */
    public void checkCanEdit(Staff target) {
        AccessScopeService.Me me = access.me();
        if (Objects.equals(me.staffId(), target.getStaffId())) return;
        if (isAdmin(target) && !me.companyAdmin() && !me.superAdmin()) {
            throw refuse("Only a company admin can change another admin's details");
        }
    }
}
