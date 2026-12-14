package com.cargosetu.movedocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SurveyLinkRepository extends JpaRepository<SurveyLink, Long> {
    Optional<SurveyLink> findByToken(String token);

    List<SurveyLink> findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(Integer companyId, Long shiftingId);
}
