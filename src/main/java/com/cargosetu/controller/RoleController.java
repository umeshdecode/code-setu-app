package com.cargosetu.controller;

import com.cargosetu.dto.RolesDTO;
import com.cargosetu.service.impl.RolesImpl;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RequestMapping(BaseURL.BASE_URL+BaseURL.ROLES)
@RestController
public class RoleController {
    @Autowired
    private RolesImpl roleService ;

    @GetMapping
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'READ')")
    public GenericDataDTO getRoles(){
       return roleService.getRolseList();
    }
    @GetMapping("/{id}")
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'READ')")
    public GenericDataDTO getRoleById(@PathVariable Long id) {
        return roleService.getRoleById(id);
    }

    @PreAuthorize("@permissionService.hasAccess('ROLE', 'CREATE')")
    @PostMapping
    public GenericDataDTO createRole(@RequestBody RolesDTO role) {
        return roleService.createRole(role);
    }
    // UPDATE ROLE
    @PutMapping
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'UPDATE')")
    public GenericDataDTO updateRole(@RequestBody RolesDTO role) {
        return roleService.updateRole( role);
    }

    // DELETE ROLE
    @DeleteMapping("/{id}")
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'DELETE')")
    public GenericDataDTO deleteRole(@PathVariable Long id) {
        return roleService.deleteRole(id);
    }


    @Autowired
    private com.cargosetu.hr.RoleTemplateService roleTemplates;
    @Autowired
    private com.cargosetu.hr.PermissionCatalogService permissionCatalog;
    @Autowired
    private com.cargosetu.repo.CompanyRepository companyRepository;

    /** Ready-made roles that fit the company's business type, and whether it already has each. */
    @GetMapping("/templates")
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'READ')")
    public GenericDataDTO templates() {
        Integer companyId = com.cargosetu.utils.ApplicationUtils.getCurrentCompanyId();
        String businessType = companyId == null ? null
                : companyRepository.findById(companyId).map(com.cargosetu.model.Company::getBusinessType).orElse(null);
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(200);
        dto.setResponseMessege("Success");
        dto.setDataList(roleTemplates.list(companyId, businessType));
        return dto;
    }

    /** Adds a copy of a ready-made role to the company (again, if it was deleted). */
    @PostMapping("/templates/{code}/apply")
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'CREATE')")
    public GenericDataDTO applyTemplate(@PathVariable String code) {
        Integer companyId = com.cargosetu.utils.ApplicationUtils.getCurrentCompanyId();
        GenericDataDTO dto = new GenericDataDTO();
        com.cargosetu.model.Role role = companyId == null ? null : roleTemplates.apply(companyId, code);
        if (role == null) {
            dto.setResponseCode(404);
            dto.setResponseMessege("Role template not found");
            return dto;
        }
        return roleService.getRoleById(role.getRolesId());
    }

    /** Permission checklist for the role editor, grouped, with scope choices and what the caller may give. */
    @GetMapping("/permission-catalog")
    @PreAuthorize("@permissionService.hasAccess('ROLE', 'READ')")
    public GenericDataDTO permissionCatalog() {
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(200);
        dto.setResponseMessege("Success");
        dto.setData(permissionCatalog.catalog());
        return dto;
    }
}
