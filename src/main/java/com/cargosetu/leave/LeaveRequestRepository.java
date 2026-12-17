package com.cargosetu.leave;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {
    List<LeaveRequest> findByStaffIdOrderByRequestIdDesc(Long staffId);

    List<LeaveRequest> findByCompanyIdOrderByRequestIdDesc(Integer companyId);

    List<LeaveRequest> findByStaffIdAndLeaveTypeIdAndStatusIn(Long staffId, Long leaveTypeId, Collection<String> statuses);

    List<LeaveRequest> findByStaffIdAndStatusIn(Long staffId, Collection<String> statuses);

    @Query("select r from LeaveRequest r where r.companyId = :companyId and r.status in :statuses"
            + " and r.fromDate <= :to and r.toDate >= :from order by r.fromDate asc, r.requestId asc")
    List<LeaveRequest> overlapping(@Param("companyId") Integer companyId, @Param("from") LocalDate from,
                                   @Param("to") LocalDate to, @Param("statuses") Collection<String> statuses);
}
