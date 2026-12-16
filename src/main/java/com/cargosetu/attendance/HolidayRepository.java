package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HolidayRepository extends JpaRepository<Holiday, Long> {
    List<Holiday> findByCompanyIdAndIsDeletedFalseAndHolidayDateBetweenOrderByHolidayDateAsc(Integer companyId, LocalDate from, LocalDate to);

    boolean existsByCompanyIdAndHolidayDateAndIsDeletedFalse(Integer companyId, LocalDate date);
}
