package com.cargosetu.repo;

import com.cargosetu.model.BusinessCardConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface BusinessCardConfigRepository extends JpaRepository<BusinessCardConfig, Long> {
    Optional<BusinessCardConfig> findByOwnerTypeAndOwnerId(String ownerType, Long ownerId);
}
