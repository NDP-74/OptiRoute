package com.optiroute.backend.repository.transport;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.optiroute.backend.entity.transport.Route;

public interface RouteRepository extends JpaRepository<Route, Long> {
    @Override
    @EntityGraph(attributePaths = "service")
    List<Route> findAll();

    @EntityGraph(attributePaths = "service")
    Optional<Route> findFirstByServiceId(Long serviceId);

    @EntityGraph(attributePaths = "service")
    List<Route> findByServiceIdOrderByIdAsc(Long serviceId);

    @EntityGraph(attributePaths = "service")
    List<Route> findByServiceIdIn(List<Long> serviceIds);

    @EntityGraph(attributePaths = "service")
    List<Route> findByDepartureStartGreaterThanEqualAndDepartureStartLessThan(OffsetDateTime start, OffsetDateTime end);

    @EntityGraph(attributePaths = "service")
    List<Route> findByDriverIdAndDepartureStartGreaterThanEqualAndDepartureStartLessThan(Long driverId, OffsetDateTime start, OffsetDateTime end);

    @EntityGraph(attributePaths = "service")
    List<Route> findByDriverIdInAndDepartureStartGreaterThanEqualAndDepartureStartLessThan(
        List<Long> driverIds,
        OffsetDateTime start,
        OffsetDateTime end
    );

    @EntityGraph(attributePaths = "service")
    @Query("""
        select r from Route r
        where r.driverId = :driverId
          and r.departureStart < :end
          and (r.arrivalStart >= :start or (r.arrivalStart is null and r.departureStart >= :start))
        order by r.departureStart, r.id
        """)
    List<Route> findDriverRoutesOverlapping(@Param("driverId") Long driverId,
        @Param("start") OffsetDateTime start, @Param("end") OffsetDateTime end);

    @EntityGraph(attributePaths = "service")
    Optional<Route> findByIdAndDriverId(Long id, Long driverId);

    @Query(value = """
        select exists (
            select 1 from route r
            where r.empty_trip = true
              and (:excludeGenerated = false or r.service_id <> :generatedServiceId)
              and (r.driver_id = :driverId or r.tractor_id = :tractorId)
              and r.start_date <= :latestDeparture
              and r.end_date >= :earliestArrival
        )
        """, nativeQuery = true)
    boolean existsConflictingEmptyTrip(@Param("excludeGenerated") boolean excludeGenerated,
        @Param("generatedServiceId") Long generatedServiceId,
        @Param("driverId") Long driverId, @Param("tractorId") Long tractorId,
        @Param("latestDeparture") OffsetDateTime latestDeparture, @Param("earliestArrival") OffsetDateTime earliestArrival);

    void deleteByServiceId(Long serviceId);

    @Modifying
    @Query(value = "update empty_trip_refresh set requested = true, next_attempt = current_timestamp where id = 1", nativeQuery = true)
    int requestEmptyTripRefresh();
}
