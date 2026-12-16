package com.cargosetu.repo;

import com.cargosetu.model.Staff;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface StaffRepository extends JpaRepository<Staff, Long> {

    Optional<Staff> findByUserName(String superAdmin);

    Optional<Staff> findByEmail(String email);
    Optional<Staff> findByGoogleSub(String googleSub);
    Optional<Staff> findByEmailOrUserName(String email,String username);
    Optional<Staff> findByMobileNumberAndIsDeleted(String mobileNumber, boolean isDeleted);
    /** Users holding a normalized mobile (deleted and flagged users hold none). */
    java.util.List<Staff> findByMobileE164(String mobileE164);

    Optional<Staff> findByStaffIdAndIsDeleted(Long staffId, boolean isDeleted);
    Page<Staff> findAllByCompanyIdOrderByStaffIdDesc(Integer companyId, Pageable pageable);

    /** Recipients for company-wide notifications, e.g. a trip driver/vehicle assignment. */
    java.util.List<Staff> findAllByCompanyIdAndIsDeletedFalse(Integer companyId);

    /** Staff (not deleted) who hold a role. */
    @org.springframework.data.jpa.repository.Query("SELECT COUNT(s) FROM Staff s JOIN s.roles r WHERE r.rolesId = :roleId AND s.isDeleted = false")
    long countActiveHoldersOfRole(@org.springframework.data.repository.query.Param("roleId") Long roleId);

    java.util.List<Staff> findAllByEmployeeCodeIsNullAndCompanyIdIsNotNullAndIsDeletedFalse();
}
