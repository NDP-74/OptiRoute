package com.optiroute.backend.repository.absence;

import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AbsenceRequestRepository extends JpaRepository<AbsenceRequest, Long> {
    boolean existsByAbsenceTypeId(Long absenceTypeId);

    @EntityGraph(attributePaths = {"driver", "absenceType"})
    List<AbsenceRequest> findAllByOrderByIdDesc();

    @EntityGraph(attributePaths = {"driver", "absenceType"})
    @Query("""
        select r from AbsenceRequest r
        where r.driver.id in :driverIds and r.status = :status
          and r.startDate < :endDate and r.endDate >= :startDate
        order by r.startDate, r.id
        """)
    List<AbsenceRequest> findForPlanning(@Param("driverIds") List<Long> driverIds,
        @Param("status") AbsenceStatus status, @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AbsenceRequest r where r.id = :id")
    Optional<AbsenceRequest> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = "absenceType")
    List<AbsenceRequest> findByDriverIdOrderByIdDesc(Long driverId);

    @Query("""
        select count(r) > 0 from AbsenceRequest r
        where r.driver.id = :driverId and r.status in :statuses
          and (r.endDate > :startDate or (r.endDate = :startDate
               and (r.endPart = :afternoon or :startPart = :morning)))
          and (r.startDate < :endDate or (r.startDate = :endDate
               and (r.startPart = :morning or :endPart = :afternoon)))
        """)
    boolean overlaps(@Param("driverId") Long driverId, @Param("statuses") List<AbsenceStatus> statuses,
        @Param("startDate") LocalDate startDate, @Param("startPart") DayPart startPart,
        @Param("endDate") LocalDate endDate, @Param("endPart") DayPart endPart,
        @Param("morning") DayPart morning, @Param("afternoon") DayPart afternoon);
}
