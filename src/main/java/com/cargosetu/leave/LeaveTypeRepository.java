package com.cargosetu.leave;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LeaveTypeRepository extends JpaRepository<LeaveType, Long> {
    List<LeaveType> findByCompanyIdOrderBySortOrderAscLeaveTypeIdAsc(Integer companyId);

    Optional<LeaveType> findByCompanyIdAndCode(Integer companyId, String code);

    boolean existsByCompanyIdAndCode(Integer companyId, String code);
}
