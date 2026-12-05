package com.cargosetu.repo;
import com.cargosetu.model.Vehicle;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {
    Optional<Vehicle> findByRegistrationNumber(String registrationNumber);

    java.util.List<Vehicle> findByCompanyIdOrderByIdDesc(Integer companyId);

    List<Vehicle> findAllByStaffId(Long staffId);

    Optional<Vehicle> findByIdAndStaffId(Long id, Long staffId);
}
