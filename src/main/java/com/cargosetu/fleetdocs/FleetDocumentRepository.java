package com.cargosetu.fleetdocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FleetDocumentRepository extends JpaRepository<FleetDocument, Long> {
    Optional<FleetDocument> findByUuidAndDeletedFalse(String uuid);

    List<FleetDocument> findByCompanyIdAndDeletedFalseOrderByValidTillAsc(Integer companyId);

    List<FleetDocument> findByCompanyIdAndVehicleIdAndDeletedFalseOrderByValidTillAsc(Integer companyId, Long vehicleId);
}
