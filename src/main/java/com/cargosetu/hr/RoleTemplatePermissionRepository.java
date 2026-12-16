package com.cargosetu.hr;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RoleTemplatePermissionRepository extends JpaRepository<RoleTemplatePermission, RoleTemplatePermission.Key> {
    List<RoleTemplatePermission> findByTemplateCode(String templateCode);
}
