package com.cargosetu.hr;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StaffDocumentRepository extends JpaRepository<StaffDocument, Long> {
    List<StaffDocument> findByStaffIdAndIsDeletedFalseOrderByDocumentIdDesc(Long staffId);

    Optional<StaffDocument> findByDocumentIdAndIsDeletedFalse(Long documentId);
}
