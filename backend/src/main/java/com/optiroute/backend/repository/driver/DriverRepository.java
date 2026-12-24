package com.optiroute.backend.repository.driver;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

import com.optiroute.backend.entity.driver.Driver;
import java.util.List;
import java.util.Optional;

public interface DriverRepository extends JpaRepository<Driver, Long> {
    Optional<Driver> findByUserId(Long userId);

    @Override
    @EntityGraph(attributePaths = {"user"})
    Optional<Driver> findById(Long id);

    @Override
    @EntityGraph(attributePaths = {"tractor", "semiTrailer", "user"})
    List<Driver> findAll();
}