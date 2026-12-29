package com.optiroute.backend.repository.absence;

import com.optiroute.backend.entity.absence.AbsenceType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface AbsenceTypeRepository extends JpaRepository<AbsenceType, Long> {
    List<AbsenceType> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AbsenceType t where t.id = :id")
    Optional<AbsenceType> findByIdForUpdate(@Param("id") Long id);
}
