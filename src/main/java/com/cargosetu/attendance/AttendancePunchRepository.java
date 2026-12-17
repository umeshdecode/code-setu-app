package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendancePunchRepository extends JpaRepository<AttendancePunch, Long> {
    Optional<AttendancePunch> findFirstByStaffIdAndClientId(Long staffId, String clientId);

    List<AttendancePunch> findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(Long staffId, LocalDate workDate);

    List<AttendancePunch> findByCompanyIdAndWorkDateAndSupersededFalseOrderByPunchTimeAsc(Integer companyId, LocalDate workDate);

    List<AttendancePunch> findByCompanyIdAndWorkDateInAndSupersededFalseOrderByPunchTimeAsc(Integer companyId, Collection<LocalDate> workDates);
}
