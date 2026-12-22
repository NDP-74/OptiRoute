package com.optiroute.backend.repository.transport;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.optiroute.backend.entity.transport.EmptyTripLink;

public interface EmptyTripLinkRepository extends JpaRepository<EmptyTripLink, Long> {
    Optional<EmptyTripLink> findFirstByStatusAndNextAttemptLessThanEqualOrderByIdAsc(String status, OffsetDateTime now);
    Page<EmptyTripLink> findByStatus(String status, Pageable pageable);
    boolean existsByResolvesOverlapTrueAndOverlapShiftSecondsNotAndNextRouteIdIn(long shift, List<Long> routeIds);

    @Query("""
        select l from EmptyTripLink l
        where (l.previousRouteId in :routeIds or l.nextRouteId in :routeIds or l.generatedServiceId in :serviceIds)
          and (l.warning is not null or l.lastError is not null)
        """)
    List<EmptyTripLink> findWarnings(@Param("routeIds") List<Long> routeIds, @Param("serviceIds") List<Long> serviceIds);
}
