package com.cargosetu.service;

import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class DefaultRolePermissionServiceTest {

    private static Permission perm(long id, String code, boolean superadminOnly) {
        Permission p = new Permission();
        p.setId(id);
        p.setCode(code);
        p.setSuperadminOnly(superadminOnly);
        return p;
    }

    @Test
    void companyAdminGetsEverythingExceptSuperAdminOnly() {
        List<Permission> all = List.of(
                perm(1, "CUSTOMER_VIEW", false),
                perm(2, "QUOTATION_READ", false),
                perm(3, "SYSTEMCONFIG_READ", true),
                perm(4, "SYSTEMCONFIG_UPDATE", true));
        Set<String> codes = DefaultRolePermissionService.companyAdminPermissions(all).stream()
                .map(Permission::getCode).collect(Collectors.toSet());
        assertEquals(Set.of("CUSTOMER_VIEW", "QUOTATION_READ"), codes);
    }

    @Test
    void builtInRolesAreRecognised() {
        DefaultRolePermissionService service = new DefaultRolePermissionService(null, null, null) ;
        Role companyAdmin = new Role();
        companyAdmin.setCode("COMPANY_ADMIN");
        Role custom = new Role();
        custom.setCode("DRIVER");
        assertTrue(service.isBuiltInRole(companyAdmin));
        assertFalse(service.isBuiltInRole(custom));
    }
}
