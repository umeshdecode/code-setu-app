package com.cargosetu.leave;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface LeaveDayRepository extends JpaRepository<LeaveDay, Long> {
    List<LeaveDay> findByRequestIdOrderByLeaveDateAsc(Long requestId);

    @Query("select d, r from LeaveDay d, LeaveRequest r where r.requestId = d.requestId and d.staffId = :staffId"
            + " and d.leaveDate between :from and :to and r.status in :statuses")
    List<Object[]> forStaff(@Param("staffId") Long staffId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                            @Param("statuses") Collection<String> statuses);

    @Query("select d, r from LeaveDay d, LeaveRequest r where r.requestId = d.requestId and d.companyId = :companyId"
            + " and d.leaveDate between :from and :to and r.status in :statuses")
    List<Object[]> forCompany(@Param("companyId") Integer companyId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                              @Param("statuses") Collection<String> statuses);
}
