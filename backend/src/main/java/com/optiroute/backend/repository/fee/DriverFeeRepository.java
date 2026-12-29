package com.optiroute.backend.repository.fee;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.optiroute.backend.entity.fee.DriverFee;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DriverFeeRepository extends JpaRepository<DriverFee, Long> {
    long countByCostParameterId(Long id);
    long countByDriverId(Long id);

    @EntityGraph(attributePaths = {"driver", "costParameter"})
    List<DriverFee> findByDriverIdAndActionDateGreaterThanEqualAndActionDateLessThanOrderByActionDateAscIdAsc(
        Long driverId, LocalDate start, LocalDate end);

    @EntityGraph(attributePaths = {"driver", "costParameter"})
    List<DriverFee> findByDriverIdAndStatusOrderByActionDateAscIdAsc(Long driverId, DriverFee.Status status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from DriverFee f where f.id = :id and f.driver.id = :driverId")
    Optional<DriverFee> findOwnedForUpdate(@Param("id") Long id, @Param("driverId") Long driverId);
}
