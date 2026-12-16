package com.cargosetu.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShiftRepository extends JpaRepository<Shift, Long> {
    List<Shift> findByCompanyIdAndIsActiveTrueOrderByShiftIdAsc(Integer companyId);

    boolean existsByCompanyId(Integer companyId);
}
