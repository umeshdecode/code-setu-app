package com.cargosetu.leave;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LeaveLedgerRepository extends JpaRepository<LeaveLedgerEntry, Long> {
    List<LeaveLedgerEntry> findByStaffIdAndLeaveTypeIdOrderByEntryDateAscEntryIdAsc(Long staffId, Long leaveTypeId);

    List<LeaveLedgerEntry> findByStaffIdOrderByEntryDateAscEntryIdAsc(Long staffId);

    boolean existsByStaffIdAndLeaveTypeIdAndRefKey(Long staffId, Long leaveTypeId, String refKey);
}
