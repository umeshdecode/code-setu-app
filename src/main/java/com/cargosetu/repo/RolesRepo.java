package com.cargosetu.repo;

import com.cargosetu.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RolesRepo extends JpaRepository<Role,Long> {
    List<Role> findAllByCodeOrderByRolesIdAsc(String code);

    /**
     * A system role by code (SUPERADMIN, COMPANY_ADMIN, DRIVER). Role codes are unique per company
     * only, so the role without a company wins over a company role that happens to share the code.
     */
    default Optional<Role> findByCode(String code) {
        List<Role> all = findAllByCodeOrderByRolesIdAsc(code);
        return all.stream().filter(r -> r.getCompanyId() == null).findFirst()
                .or(() -> all.stream().findFirst());
    }
    default Optional<Role> findByCodeAndIsDeletedIsFalse(String roleCode) {
        return findByCode(roleCode).filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()));
    }

    @Query("SELECT COUNT(r) > 0 FROM Role r WHERE r.code = :code AND r.isDeleted = false AND (r.companyId = :companyId OR r.companyId IS NULL)")
    boolean existsByCodeAndCompanyId(@org.springframework.data.repository.query.Param("code") String code, @org.springframework.data.repository.query.Param("companyId") Integer companyId);
    
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"permissions"})
    @Query("SELECT r FROM Role r WHERE r.isDeleted = false AND (r.companyId = :companyId OR r.companyId IS NULL)")
    List<Role> findAllByIsDeletedIsFalseAndCompanyId(@org.springframework.data.repository.query.Param("companyId") Integer companyId);

    @Query("SELECT r FROM Role r WHERE r.isDeleted = false ORDER BY r.rolesId DESC")
    List<Role> findAllByIsDeletedIsFalseOrderByRolesIdDesc();
    
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"permissions"})
    @Query("SELECT r FROM Role r WHERE r.isDeleted = false AND r.isShow = true AND (r.companyId = :companyId OR r.companyId IS NULL) ORDER BY r.roleName ASC, r.rolesId DESC")
    List<Role> findAllByIsDeletedIsFalseAndIsShowIsTrueAndCompanyId(@org.springframework.data.repository.query.Param("companyId") Integer companyId);


    /** Template codes of every role the company ever had from a template (deleted ones too). */
    @Query("SELECT r.templateCode FROM Role r WHERE r.companyId = :companyId AND r.templateCode IS NOT NULL")
    List<String> findTemplateCodesOfCompany(@org.springframework.data.repository.query.Param("companyId") Integer companyId);

    @Query("SELECT r.templateCode FROM Role r WHERE r.companyId = :companyId AND r.templateCode IS NOT NULL AND r.isDeleted = false")
    List<String> findLiveTemplateCodesOfCompany(@org.springframework.data.repository.query.Param("companyId") Integer companyId);
}
