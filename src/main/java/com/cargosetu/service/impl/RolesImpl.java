package com.cargosetu.service.impl;

import com.cargosetu.dto.RolesDTO;
import com.cargosetu.model.Permission;
import com.cargosetu.model.Role;
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.repo.RolesRepo;
import com.cargosetu.service.DefaultRolePermissionService;
import com.cargosetu.service.RolesService;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.CommonConstants;
import com.cargosetu.utils.GenericDataDTO;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
public class RolesImpl implements RolesService {
    @Autowired
    private RolesRepo rolesRepo;
    @Autowired
    private PermissionRepo permissionRepo;
    @Autowired
    private DefaultRolePermissionService defaultRolePermissionService;
    @Autowired
    private com.cargosetu.hr.RoleViewService roleViews;

//    private static final Logger logger = LoggerFactory.getLogger(RolesImpl.class);


    @Override
    public GenericDataDTO getRolseList() {
        GenericDataDTO responseDTO = new GenericDataDTO();
        try {
            Integer companyId = ApplicationUtils.getCurrentCompanyId();
            List<Role> roles = rolesRepo.findAllByIsDeletedIsFalseAndIsShowIsTrueAndCompanyId(companyId);
            boolean superAdmin = defaultRolePermissionService.currentUserIsSuperAdmin();

            responseDTO.setResponseMessege("Success");
            responseDTO.setResponseCode(HttpStatus.OK.value());
            responseDTO.setDataList(roles.stream()
                    .filter(r -> superAdmin || !com.cargosetu.hr.RoleGuardService.isSuperAdminRole(r))
                    .map(roleViews::view)
                    .toList());
        } catch (Exception e) {
            responseDTO.setResponseMessege("Failed to fetch roles");
        }
        return responseDTO;
    }

    public GenericDataDTO getRoleById(Long id) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Fetching role with ID: {}", id);

            Optional<Role> role = rolesRepo.findById(id);
            // Verify company scope
            Integer companyId = ApplicationUtils.getCurrentCompanyId();

            if (role.isPresent() && !role.get().getIsDeleted()) {
                Role foundRole = role.get();
                if (foundRole.getCompanyId() != null && !foundRole.getCompanyId().equals(companyId)) {
                    response.setResponseMessege("Role not found");
                    response.setResponseCode(404);
                    return response;
                }
                response.setResponseMessege("Role found");
                response.setResponseCode(200);
                response.setData(roleViews.view(foundRole));
            } else {
                response.setResponseMessege("Role not found");
                response.setResponseCode(404);
                log.info("Role not found for ID: {}", id);
            }
        } catch (Exception e) {
            log.error("Error while fetching role with ID: {} ",id, e);
            response.setResponseMessege("Failed to fetch role");
            response.setResponseCode(500);
        }
        return response;
    }


    public GenericDataDTO updateRole(RolesDTO pojo) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Updating role with ID: {}", pojo.getRoleId());
            Integer companyId = ApplicationUtils.getCurrentCompanyId();

            Optional<Role> optionalRole = rolesRepo.findById(pojo.getRoleId());

            if (optionalRole.isPresent()) {
                Role role = optionalRole.get();
                
                if (defaultRolePermissionService.isBuiltInRole(role) && !defaultRolePermissionService.currentUserIsSuperAdmin()) {
                    response.setResponseMessege("System roles can only be changed by the super admin");
                    response.setResponseCode(403);
                    return response;
                }

                if (role.getCompanyId() != null && !role.getCompanyId().equals(companyId)) {
                    response.setResponseMessege("Cannot update a role belonging to another company");
                    response.setResponseCode(403);
                    return response;
                }

                if(pojo.getCode() != null && !pojo.getCode().isBlank() && !role.getCode().equals(pojo.getCode())) {
                    boolean roleExistsByCode = rolesRepo.existsByCodeAndCompanyId(pojo.getCode(), companyId);
                    if (roleExistsByCode) {
                        response.setResponseCode(HttpStatus.CONFLICT.value());
                        response.setResponseMessege("please use different Role code,this code is already present");
                        return response;
                    }
                }

                if (pojo.getRoleName() != null && !pojo.getRoleName().isBlank()) role.setRoleName(pojo.getRoleName().trim());
                if (pojo.getDescription() != null) role.setDiscription(pojo.getDescription());
                if (pojo.getCode() != null && !pojo.getCode().isBlank()) role.setCode(pojo.getCode());
                if (pojo.getScope() != null) role.setScope(pojo.getScope());
                role.setUpdatedAt(LocalDateTime.now());

                java.util.Map<Permission, com.cargosetu.hr.AccessScope> wanted = null;
                if (pojo.getPermissionIds() != null) {
                    List<Permission> permissions = permissionRepo.findAllById(pojo.getPermissionIds()).stream()
                            .filter(p -> !Boolean.TRUE.equals(p.getIsDeleted())).toList();
                    wanted = com.cargosetu.hr.RoleViewService.wanted(permissions, pojo.getPermissionScopes());
                } else if (pojo.getPermissionScopes() != null) {
                    wanted = com.cargosetu.hr.RoleViewService.wanted(role.getPermissions(), pojo.getPermissionScopes());
                }
                if (wanted != null) {
                    roleViews.checkGrant(wanted);
                    role.setPermissions(defaultRolePermissionService.allowedForCurrentUser(wanted.keySet()));
                }

                rolesRepo.save(role);
                if (wanted != null) {
                    roleViews.saveScopes(role.getRolesId(), wanted);
                }

                response.setResponseMessege("Role updated successfully");
                response.setResponseCode(200);
                response.setData(roleViews.view(role));

                log.info("Role updated successfully for ID: {}", pojo.getRoleId());
            } else {
                response.setResponseMessege("Role not found");
                response.setResponseCode(404);
                log.info("Update failed. Role not found for ID: {}", pojo.getRoleId());
            }
        } catch (com.cargosetu.handler.CustomValidationException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error while updating role with ID: {}", pojo.getRoleId(), e);
            response.setResponseMessege("Failed to update role");
            response.setResponseCode(500);
        }
        return response;
    }


    public GenericDataDTO deleteRole(Long id) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            log.info("Deleting role with ID: {}", id);
            Integer companyId = ApplicationUtils.getCurrentCompanyId();

            Optional<Role> optionalRole = rolesRepo.findById(id);

            if (optionalRole.isPresent()) {
                Role role = optionalRole.get();
                
                if (defaultRolePermissionService.isBuiltInRole(role) && !defaultRolePermissionService.currentUserIsSuperAdmin()) {
                    response.setResponseMessege("System roles can only be deleted by the super admin");
                    response.setResponseCode(403);
                    return response;
                }

                if (role.getCompanyId() != null && !role.getCompanyId().equals(companyId)) {
                    response.setResponseMessege("Cannot delete a role belonging to another company");
                    response.setResponseCode(403);
                    return response;
                }
                
                roleViews.checkCanDelete(role);
                role.setIsDeleted(true);
                role.setIsActive(false);
                role.setUpdatedAt(LocalDateTime.now());

                rolesRepo.save(role);

                response.setResponseMessege("Role deleted successfully");
                response.setResponseCode(200);

                log.info("Role soft-deleted successfully for ID: {}", id);
            } else {
                response.setResponseMessege("Role not found");
                response.setResponseCode(404);
                log.info("Delete failed. Role not found for ID: {}", id);
            }
        } catch (com.cargosetu.handler.CustomValidationException e) {
            throw e;
        } catch (Exception e) {
            log.info("Error while deleting role with ID: {}", id, e);
            response.setResponseMessege("Failed to delete role");
            response.setResponseCode(500);
        }
        return response;
    }


    public GenericDataDTO createRole(RolesDTO pojo) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Integer companyId = ApplicationUtils.getCurrentCompanyId();
            if (pojo.getRoleName() == null || pojo.getRoleName().isBlank()) {
                response.setResponseMessege("Role name is required");
                response.setResponseCode(HttpStatus.BAD_REQUEST.value());
                return response;
            }
            if (pojo.getCode() == null || pojo.getCode().isBlank()) {
                String base = com.cargosetu.hr.RoleViewService.codeFromName(pojo.getRoleName());
                String code = base;
                for (int i = 2; rolesRepo.existsByCodeAndCompanyId(code, companyId); i++) code = base + "_" + i;
                pojo.setCode(code);
            }
            boolean roleExistsByCode = rolesRepo.existsByCodeAndCompanyId(pojo.getCode(), companyId);
            if (roleExistsByCode) {
                response.setResponseMessege("Role already exists, cannot create duplicate!");
                response.setResponseCode(HttpStatus.CONFLICT.value());
                response.setData(null);
                return response;
            }

            log.info("Creating new role with name: {} ", pojo.getRoleName());

            Role role = new Role();
            role.setRoleName(pojo.getRoleName());
            role.setDiscription(pojo.getDescription());
            role.setCode(pojo.getCode());
            role.setScope(pojo.getScope() == null ? "COMPANY" : pojo.getScope());
            role.setCompanyId(companyId);
            role.setIsActive(true);
            role.setIsDeleted(false);

            java.util.Map<Permission, com.cargosetu.hr.AccessScope> wanted = new java.util.LinkedHashMap<>();
            if(pojo.getPermissionIds() != null){
                List<Permission> permissions = permissionRepo.findAllById(pojo.getPermissionIds()).stream()
                        .filter(p -> !Boolean.TRUE.equals(p.getIsDeleted())).toList();
                wanted = com.cargosetu.hr.RoleViewService.wanted(permissions, pojo.getPermissionScopes());
                roleViews.checkGrant(wanted);
                role.setPermissions(defaultRolePermissionService.allowedForCurrentUser(wanted.keySet()));
            }

            role = rolesRepo.save(role);
            roleViews.saveScopes(role.getRolesId(), wanted);

            response.setResponseMessege("Role Created Successfully");
            response.setResponseCode(201);
            response.setData(roleViews.view(role));

            log.info("Role created successfully with ID: {} ", role.getRolesId());
        } catch (com.cargosetu.handler.CustomValidationException e) {
            throw e;
        } catch (Exception e) {
            log.info("Error while creating role ", e);
            response.setResponseMessege("Failed to create role");
            response.setResponseCode(500);
        }
        return response;
    }
    /** COMPANY_ADMIN role with every permission except super-admin-only ones (kept in sync). */
    public Role createCompanyAdminDefaultRole(){
        return defaultRolePermissionService.getOrCreateCompanyAdminRole();
    }
}
