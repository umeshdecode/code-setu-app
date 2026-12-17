package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface AttendanceRequestRepository extends JpaRepository<AttendanceRequest, Long> {
    List<AttendanceRequest> findByStaffIdOrderByRequestIdDesc(Long staffId);

    List<AttendanceRequest> findByCompanyIdOrderByRequestIdDesc(Integer companyId);

    List<AttendanceRequest> findByStaffIdAndWorkDateOrderByRequestIdDesc(Long staffId, LocalDate workDate);

    boolean existsByStaffIdAndWorkDateAndStatus(Long staffId, LocalDate workDate, String status);
}
