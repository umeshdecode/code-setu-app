package com.cargosetu.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.repo.RolesRepo;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.CommonConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Keeps the two built-in roles in step with tblm_permissions:
 * <ul>
 *   <li>SUPERADMIN holds every active permission.</li>
 *   <li>COMPANY_ADMIN (the account that signs up and creates a company) holds every active
 *       permission except the ones flagged {@code superadmin_only} (system configuration).</li>
 * </ul>
 * Runs at startup so existing company owners pick up permissions added after their role was
 * created, and again whenever a permission is created.
 */
@Service
@Slf4j
@Order(10)
public class DefaultRolePermissionService implements ApplicationRunner {

    private final RolesRepo rolesRepo;
    private final PermissionRepo permissionRepo;
    private final TransactionTemplate transactionTemplate;

    public DefaultRolePermissionService(RolesRepo rolesRepo, PermissionRepo permissionRepo,
                                        PlatformTransactionManager transactionManager) {
        this.rolesRepo = rolesRepo;
        this.permissionRepo = permissionRepo;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            // run() is a self-call, so open the transaction here (lazy role permissions).
            transactionTemplate.executeWithoutResult(status -> syncDefaultRoles());
        } catch (Exception e) {
            // Never block startup on this; the next start or permission change retries.
            log.error("Could not sync default role permissions", e);
        }
    }

    @Transactional
    public void syncDefaultRoles() {
        List<Permission> active = permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue();
        rolesRepo.findByCode(CommonConstants.RolesConstants.SUPERADMIN)
                .ifPresent(role -> applyPermissions(role, new HashSet<>(active)));
        Role companyAdmin = getOrCreateCompanyAdminRole();
        applyPermissions(companyAdmin, companyAdminPermissions(active));
    }

    /** The COMPANY_ADMIN role, created and filled if missing, with its permissions brought up to date. */
    @Transactional
    public Role getOrCreateCompanyAdminRole() {
        Role role = rolesRepo.findByCode(CommonConstants.RolesConstants.COMPANY_ADMIN).orElse(null);
        if (role == null) {
            role = new Role();
            role.setCode(CommonConstants.RolesConstants.COMPANY_ADMIN);
            role.setRoleName("Company Admin");
            role.setDiscription("Has full access to manage company operations");
            role.setScope("COMPANY");
            role.setCompanyId(null); // System default role
            role.setIsActive(true);
            role.setIsDeleted(false);
            role.setCreatedAt(LocalDateTime.now());
            role.setCreatedByName("SYSTEM");
            role.setPermissions(new HashSet<>());
            log.info("Creating default COMPANY_ADMIN role");
        }
        return applyPermissions(role, companyAdminPermissions(permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue()));
    }

    /**
     * Drops super-admin-only permissions from a role a non-super-admin is saving, so a company
     * cannot hand system configuration access to its own staff.
     */
    public Set<Permission> allowedForCurrentUser(Collection<Permission> requested) {
        if (requested == null) {
            return new HashSet<>();
        }
        if (currentUserIsSuperAdmin()) {
            return new HashSet<>(requested);
        }
        return requested.stream()
                .filter(p -> !p.isSuperadminOnlyPermission())
                .collect(Collectors.toCollection(HashSet::new));
    }

    public boolean currentUserIsSuperAdmin() {
        LoggedInUser user = ApplicationUtils.getCurrentUser();
        return user != null && user.getRoles() != null
                && user.getRoles().contains(CommonConstants.RolesConstants.SUPERADMIN);
    }

    /** SUPERADMIN and COMPANY_ADMIN are shared by every company and managed by this service. */
    public boolean isBuiltInRole(Role role) {
        return role != null && (CommonConstants.RolesConstants.SUPERADMIN.equals(role.getCode())
                || CommonConstants.RolesConstants.COMPANY_ADMIN.equals(role.getCode()));
    }

    static Set<Permission> companyAdminPermissions(Collection<Permission> active) {
        return active.stream()
                .filter(Objects::nonNull)
                .filter(p -> !p.isSuperadminOnlyPermission())
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Role applyPermissions(Role role, Set<Permission> wanted) {
        Set<Permission> current = role.getPermissions() == null ? new HashSet<>() : role.getPermissions();
        Set<Long> currentIds = current.stream().map(Permission::getId).collect(Collectors.toSet());
        Set<Long> wantedIds = wanted.stream().map(Permission::getId).collect(Collectors.toSet());
        if (role.getRolesId() != null && currentIds.equals(wantedIds)) {
            return role;
        }
        role.setPermissions(new HashSet<>(wanted));
        Role saved = rolesRepo.save(role);
        log.info("Role {} now has {} permissions (was {})", role.getCode(), wantedIds.size(), currentIds.size());
        return saved;
    }
}
