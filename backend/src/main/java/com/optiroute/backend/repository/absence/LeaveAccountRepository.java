package com.optiroute.backend.repository.absence;

import com.optiroute.backend.entity.absence.LeaveAccount;
import com.optiroute.backend.type.absence.BalanceKind;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LeaveAccountRepository extends JpaRepository<LeaveAccount, Long> {
    @EntityGraph(attributePaths = "driver")
    List<LeaveAccount> findAllByOrderByDriverLastNameAscDriverFirstNameAscPeriodStartDesc();

    List<LeaveAccount> findByDriverIdOrderByPeriodStartDesc(Long driverId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LeaveAccount a where a.id = :id and a.driver.id = :driverId and a.kind = :kind")
    Optional<LeaveAccount> findForDebit(@Param("id") Long id, @Param("driverId") Long driverId,
        @Param("kind") BalanceKind kind);

    boolean existsByDriverIdAndKind(Long driverId, BalanceKind kind);

    @Query("""
        select count(a) > 0 from LeaveAccount a
        where a.driver.id = :driverId and a.kind = :kind
          and a.periodStart <= :end and a.periodEnd >= :start
        """)
    boolean overlaps(@Param("driverId") Long driverId, @Param("kind") BalanceKind kind,
        @Param("start") LocalDate start, @Param("end") LocalDate end);
}
