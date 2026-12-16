package com.cargosetu.hr;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.utils.CommonStatusCode;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Role reads and writes for the role editor: the role as before plus its permission scopes,
 * how many staff hold it and whether it can be edited; scope rows saved with the role.
 */
@Service
public class RoleViewService {

    private final RolePermissionScopeRepository scopeRepository;
    private final StaffRepository staffRepository;
    private final RoleGuardService guard;

    public RoleViewService(RolePermissionScopeRepository scopeRepository, StaffRepository staffRepository,
                           RoleGuardService guard) {
        this.scopeRepository = scopeRepository;
        this.staffRepository = staffRepository;
        this.guard = guard;
    }

    public Map<String, Object> view(Role role) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rolesId", role.getRolesId());
        m.put("roleId", role.getRolesId());
        m.put("code", role.getCode());
        m.put("roleName", role.getRoleName());
        m.put("discription", role.getDiscription());
        m.put("description", role.getDiscription());
        m.put("scope", role.getScope());
        m.put("companyId", role.getCompanyId());
        m.put("templateCode", role.getTemplateCode());
        m.put("isActive", role.getIsActive());
        List<Map<String, Object>> perms = new ArrayList<>();
        if (role.getPermissions() != null) {
            for (Permission p : role.getPermissions()) {
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("id", p.getId());
                pm.put("code", p.getCode());
                pm.put("name", p.getName());
                pm.put("description", p.getDescription());
                pm.put("module", p.getModule());
                pm.put("labelHi", p.getLabelHi());
                pm.put("superadminOnly", p.isSuperadminOnlyPermission());
                perms.add(pm);
            }
        }
        m.put("permissions", perms);
        Map<Long, String> scopes = new LinkedHashMap<>();
        boolean builtIn = RoleGuardService.isAdminRole(role) || RoleGuardService.isSuperAdminRole(role) || role.getCompanyId() == null;
        if (role.getRolesId() != null && !builtIn) {
            for (RolePermissionScope s : scopeRepository.findByRoleId(role.getRolesId())) {
                scopes.put(s.getPermissionId(), s.getScope());
            }
        }
        m.put("permissionScopes", scopes);
        m.put("builtIn", builtIn);
        m.put("editable", !builtIn);
        m.put("staffCount", role.getRolesId() == null ? 0 : staffRepository.countActiveHoldersOfRole(role.getRolesId()));
        return m;
    }

    /** Scopes asked for, per permission of the role (missing or unknown = COMPANY). */
    public static Map<Permission, AccessScope> wanted(Collection<Permission> perms, Map<Long, String> scopes) {
        Map<Permission, AccessScope> out = new LinkedHashMap<>();
        for (Permission p : perms) {
            out.put(p, AccessScope.parse(scopes == null ? null : scopes.get(p.getId())));
        }
        return out;
    }

    /** Refuses the change when it would give permissions the current user does not have. */
    public void checkGrant(Map<Permission, AccessScope> wanted) {
        guard.checkCanGrant(wanted);
    }

    /** Replaces the role's scope rows (COMPANY needs no row). */
    public void saveScopes(Long roleId, Map<Permission, AccessScope> wanted) {
        scopeRepository.deleteByRoleId(roleId);
        List<RolePermissionScope> rows = new ArrayList<>();
        wanted.forEach((p, s) -> {
            if (s != AccessScope.COMPANY) rows.add(new RolePermissionScope(roleId, p.getId(), s.name()));
        });
        scopeRepository.saveAll(rows);
    }

    public void checkCanDelete(Role role) {
        long holders = staffRepository.countActiveHoldersOfRole(role.getRolesId());
        if (holders > 0) {
            throw new CustomValidationException(CommonStatusCode.VALIDATION_ERROR,
                    "Move the " + holders + " staff with this role to another role first");
        }
    }

    /** ROLE NAME -> ROLE_NAME, for roles created without a code. */
    public static String codeFromName(String name) {
        String c = name == null ? "" : name.trim().toUpperCase().replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (c.isEmpty()) c = "ROLE";
        return c.length() > 40 ? c.substring(0, 40) : c;
    }
}
