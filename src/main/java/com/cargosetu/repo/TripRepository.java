package com.cargosetu.repo;

import com.cargosetu.model.Trip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TripRepository extends JpaRepository<Trip, Long> {

    /** Other live trips holding this driver (finished, cancelled and deleted trips do not count). */
    @org.springframework.data.jpa.repository.Query("SELECT t FROM Trip t WHERE t.driver.id = :driverId "
            + "AND (t.active IS NULL OR t.active = true) AND (t.status IS NULL OR t.status NOT IN :finished) "
            + "AND (:excludeTripId IS NULL OR t.tripId <> :excludeTripId)")
    java.util.List<Trip> findLiveTripsForDriver(@org.springframework.data.repository.query.Param("driverId") Long driverId,
                                                @org.springframework.data.repository.query.Param("finished") java.util.Collection<com.cargosetu.model.TripStatus> finished,
                                                @org.springframework.data.repository.query.Param("excludeTripId") Long excludeTripId);

    /** Other live trips holding this vehicle. */
    @org.springframework.data.jpa.repository.Query("SELECT t FROM Trip t WHERE t.vehicle.id = :vehicleId "
            + "AND (t.active IS NULL OR t.active = true) AND (t.status IS NULL OR t.status NOT IN :finished) "
            + "AND (:excludeTripId IS NULL OR t.tripId <> :excludeTripId)")
    java.util.List<Trip> findLiveTripsForVehicle(@org.springframework.data.repository.query.Param("vehicleId") Long vehicleId,
                                                 @org.springframework.data.repository.query.Param("finished") java.util.Collection<com.cargosetu.model.TripStatus> finished,
                                                 @org.springframework.data.repository.query.Param("excludeTripId") Long excludeTripId);
}
