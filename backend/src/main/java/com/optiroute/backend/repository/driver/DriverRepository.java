package com.optiroute.backend.repository.driver;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import com.optiroute.backend.entity.driver.Driver;
import java.util.List;
import java.util.Optional;

public interface DriverRepository extends JpaRepository<Driver, Long> {
    Optional<Driver> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Driver d where d.id = :id")
    Optional<Driver> findByIdForUpdate(@Param("id") Long id);

    @Override
    @EntityGraph(attributePaths = {"user"})
    Optional<Driver> findById(Long id);

    @Override
    @EntityGraph(attributePaths = {"tractor", "semiTrailer", "user"})
    List<Driver> findAll();
}