package com.cargosetu.hr;

import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Company;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.repo.RolesRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Ready-made roles (tblm_role_template). Every company gets a copy of the templates that fit its
 * business type when it is created (and existing companies at the next start); the copies are
 * ordinary company roles the admin can edit or delete. A template is never copied twice into a
 * company, even after the company deleted its copy.
 */
@Service
@Slf4j
@Order(20)
public class RoleTemplateService implements ApplicationRunner {

    private final RoleTemplateRepository templateRepository;
    private final RoleTemplatePermissionRepository templatePermissionRepository;
    private final PermissionRepo permissionRepo;
    private final RolesRepo rolesRepo;
    private final RolePermissionScopeRepository scopeRepository;
    private final CompanyRepository companyRepository;
    private final TransactionTemplate tx;

    public RoleTemplateService(RoleTemplateRepository templateRepository,
                               RoleTemplatePermissionRepository templatePermissionRepository,
                               PermissionRepo permissionRepo, RolesRepo rolesRepo,
                               RolePermissionScopeRepository scopeRepository,
                               CompanyRepository companyRepository,
                               PlatformTransactionManager transactionManager) {
        this.templateRepository = templateRepository;
        this.templatePermissionRepository = templatePermissionRepository;
        this.permissionRepo = permissionRepo;
        this.rolesRepo = rolesRepo;
        this.scopeRepository = scopeRepository;
        this.companyRepository = companyRepository;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            for (Company c : companyRepository.findAll()) {
                tx.executeWithoutResult(s -> seedCompany(c.getCompanyId(), c.getBusinessType()));
            }
        } catch (Exception e) {
            // Never block startup; the next start retries.
            log.error("Could not copy role templates into companies", e);
        }
    }

    /** Copies every fitting template the company has never had. Safe to call repeatedly. */
    @Transactional
    public int seedCompany(Integer companyId, String businessType) {
        if (companyId == null) return 0;
        Set<String> had = new HashSet<>(rolesRepo.findTemplateCodesOfCompany(companyId));
        List<Permission> active = permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue();
        int added = 0;
        for (RoleTemplate t : templateRepository.findByIsActiveTrueOrderBySortOrderAsc()) {
            if (had.contains(t.getCode()) || !t.appliesTo(businessType)) continue;
            createRole(companyId, t, active);
            added++;
        }
        if (added > 0) log.info("Company {} got {} ready-made roles", companyId, added);
        return added;
    }

    /** Copies one template into a company (again, if the admin asks) and returns the new role. */
    @Transactional
    public Role apply(Integer companyId, String templateCode) {
        RoleTemplate t = templateRepository.findById(templateCode).orElse(null);
        if (t == null || !Boolean.TRUE.equals(t.getIsActive())) return null;
        return createRole(companyId, t, permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue());
    }

    private Role createRole(Integer companyId, RoleTemplate t, List<Permission> active) {
        Map<Permission, AccessScope> perms = expand(t.getCode(), active);
        Role role = new Role();
        role.setCode(freeCode(companyId, t.getCode()));
        role.setRoleName(t.getName());
        role.setDiscription(t.getDescription());
        role.setScope("COMPANY");
        role.setCompanyId(companyId);
        role.setTemplateCode(t.getCode());
        role.setShow(true);
        role.setIsActive(true);
        role.setIsDeleted(false);
        role.setCreatedAt(LocalDateTime.now());
        role.setCreatedByName("SYSTEM-TEMPLATE");
        role.setPermissions(new HashSet<>(perms.keySet()));
        Role saved = rolesRepo.save(role);
        List<RolePermissionScope> rows = new ArrayList<>();
        perms.forEach((p, s) -> {
            if (s != AccessScope.COMPANY) rows.add(new RolePermissionScope(saved.getRolesId(), p.getId(), s.name()));
        });
        scopeRepository.saveAll(rows);
        return saved;
    }

    /** A code not yet used in the company: HR_MANAGER, then HR_MANAGER_2 ... */
    private String freeCode(Integer companyId, String base) {
        String code = base;
        for (int i = 2; rolesRepo.existsByCodeAndCompanyId(code, companyId); i++) {
            code = base + "_" + i;
        }
        return code;
    }

    /** The template's patterns turned into permissions (never super-admin-only ones), widest scope per permission. */
    public Map<Permission, AccessScope> expand(String templateCode, List<Permission> active) {
        Map<Permission, AccessScope> out = new LinkedHashMap<>();
        for (RoleTemplatePermission tp : templatePermissionRepository.findByTemplateCode(templateCode)) {
            AccessScope scope = AccessScope.parse(tp.getScope());
            for (Permission p : active) {
                if (p.isSuperadminOnlyPermission()) continue;
                if (PermissionCodes.matches(tp.getPermissionPattern(), p.getCode())) {
                    out.merge(p, scope, AccessScope::wider);
                }
            }
        }
        return out;
    }

    /** Templates for the role screen, in the request's language, with whether the company already has each. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(Integer companyId, String businessType) {
        Set<String> had = companyId == null ? Set.of() : new HashSet<>(rolesRepo.findLiveTemplateCodesOfCompany(companyId));
        List<Permission> active = permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue();
        boolean hindi = Lang.HI.equals(Lang.current());
        List<Map<String, Object>> out = new ArrayList<>();
        for (RoleTemplate t : templateRepository.findByIsActiveTrueOrderBySortOrderAsc()) {
            if (!t.appliesTo(businessType)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", t.getCode());
            m.put("name", hindi && t.getNameHi() != null ? t.getNameHi() : t.getName());
            m.put("description", hindi && t.getDescriptionHi() != null ? t.getDescriptionHi() : t.getDescription());
            m.put("permissionCount", expand(t.getCode(), active).size());
            m.put("inUse", had.contains(t.getCode()));
            out.add(m);
        }
        return out;
    }
}
