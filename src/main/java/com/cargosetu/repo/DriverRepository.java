package com.cargosetu.repo;

import com.cargosetu.model.Driver;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DriverRepository extends JpaRepository<Driver, Long> {

    Optional<Driver> findByLicenseNumber(String licenseNumber);

    java.util.List<Driver> findByCompanyIdOrderByIdDesc(Integer companyId);

    List<Driver> findAllByStaffId(Long staffId);

    Optional<Driver> findByIdAndStaffId(Long id, Long staffId);

    /** Resolves a logged-in DRIVER-role account (via its JWT staffId) back to its Driver row. */
    Optional<Driver> findByLoginStaffId(Long loginStaffId);

    List<Driver> findAllByLoginStaffIdIsNullAndPhoneNumberIsNotNullAndCompanyIdIsNotNull();
}
