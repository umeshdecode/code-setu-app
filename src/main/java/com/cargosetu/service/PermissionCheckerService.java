package com.cargosetu.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

@Service("permissionService")
public class PermissionCheckerService {

    /**
     * Checks whether the current authenticated user has access to perform an action on a module.
     *
     * @param module Module code (e.g., CUSTOMER, STAFF, ROLE, DEPARTMENT, TRIP, SHIFTING)
     * @param action Action code (e.g., READ, CREATE, MODIFY, UPDATE, DELETE, VIEW)
     * @return true if user is authorized, false otherwise.
     */
    public boolean hasAccess(String module, String action) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }

        Collection<? extends GrantedAuthority> authorities = authentication.getAuthorities();
        if (authorities == null || authorities.isEmpty()) {
            return false;
        }

        Set<String> authStrings = authorities.stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        // The platform super admin passes. Company admins pass through their permissions: the
        // COMPANY_ADMIN role is kept holding every permission (DefaultRolePermissionService), so a
        // second admin-like role can be limited exactly.
        if (authStrings.contains("ROLE_SUPERADMIN")) {
            return true;
        }

        String normalizedModule = module != null ? module.trim().toUpperCase() : "";
        String normalizedAction = action != null ? action.trim().toUpperCase() : "READ";
        if ("MODIFY".equals(normalizedAction)) {
            normalizedAction = "UPDATE";
        } else if ("VIEW".equals(normalizedAction)) {
            normalizedAction = "READ";
        }

        // PERM_CUSTOMER_READ, PERM_CUSTOMER_CREATE ... or an equivalent spelling
        // (X_UPDATE_DELETE for update/delete, VIEW for READ and back, X_ALL).
        for (String code : com.cargosetu.hr.PermissionCodes.satisfying(normalizedModule + "_" + normalizedAction)) {
            if (authStrings.contains("PERM_" + code)) {
                return true;
            }
        }

        return false;
    }
}
