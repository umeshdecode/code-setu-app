package com.cargosetu.lr.repository;

import com.cargosetu.lr.entity.Challan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface ChallanRepository extends JpaRepository<Challan, Long>, JpaSpecificationExecutor<Challan> {
    Optional<Challan> findByUuidAndIsDeleteFalse(String uuid);
}
