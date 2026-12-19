package com.cargosetu.marketplace.repository;

import com.cargosetu.marketplace.entity.PlatformFeeSlab;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PlatformFeeSlabRepository extends JpaRepository<PlatformFeeSlab, Long> {
    List<PlatformFeeSlab> findByActiveTrueOrderByMinFreightAsc();
}
