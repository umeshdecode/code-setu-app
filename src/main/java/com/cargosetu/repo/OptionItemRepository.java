package com.cargosetu.repo;

import com.cargosetu.model.OptionItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OptionItemRepository extends JpaRepository<OptionItem, Long> {

    List<OptionItem> findByListCodeAndIsActiveTrueOrderBySortOrderAscLabelAsc(String listCode);

    List<OptionItem> findByListCodeOrderBySortOrderAscLabelAsc(String listCode);

    Optional<OptionItem> findByListCodeAndCode(String listCode, String code);

    boolean existsByListCodeAndCode(String listCode, String code);
}
