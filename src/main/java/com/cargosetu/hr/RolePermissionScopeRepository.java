package com.cargosetu.hr;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface RolePermissionScopeRepository extends JpaRepository<RolePermissionScope, RolePermissionScope.Key> {

    List<RolePermissionScope> findByRoleIdIn(Collection<Long> roleIds);

    List<RolePermissionScope> findByRoleId(Long roleId);

    @Modifying
    @Query("DELETE FROM RolePermissionScope s WHERE s.roleId = :roleId")
    void deleteByRoleId(@Param("roleId") Long roleId);
}
