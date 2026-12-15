package com.optiroute.backend.repository.transport;

import org.springframework.data.jpa.repository.JpaRepository;

import com.optiroute.backend.entity.transport.PlanningSettings;

public interface PlanningSettingsRepository extends JpaRepository<PlanningSettings, Integer> {
}
