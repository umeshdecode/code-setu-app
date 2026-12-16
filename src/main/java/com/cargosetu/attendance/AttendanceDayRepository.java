package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AttendanceDayRepository extends JpaRepository<AttendanceDay, Long> {
    Optional<AttendanceDay> findByStaffIdAndWorkDate(Long staffId, LocalDate workDate);

    List<AttendanceDay> findByStaffIdAndWorkDateBetweenOrderByWorkDateAsc(Long staffId, LocalDate from, LocalDate to);

    List<AttendanceDay> findByCompanyIdAndWorkDate(Integer companyId, LocalDate workDate);

    /** Open punch-ins on or after a date, for the closing job and for punch-out. */
    List<AttendanceDay> findByOpenInTrueAndWorkDateGreaterThanEqual(LocalDate from);

    List<AttendanceDay> findByStaffIdAndOpenInTrueAndWorkDateGreaterThanEqualOrderByWorkDateDesc(Long staffId, LocalDate from);
}
