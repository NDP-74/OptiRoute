package com.optiroute.backend.service.transport;

import java.time.LocalTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.transport.UpdatePlanningSettingsRequest;
import com.optiroute.backend.dto.response.transport.PlanningSettingsResponse;
import com.optiroute.backend.entity.transport.PlanningSettings;
import com.optiroute.backend.repository.transport.PlanningSettingsRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PlanningSettingsService {
    private final PlanningSettingsRepository repository;

    @Transactional(readOnly = true)
    public PlanningSettingsValues current() {
        PlanningSettings settings = load();
        return new PlanningSettingsValues(settings.getDayStartTime(), settings.getDayEndTime(),
            settings.getShortDistanceParkingMaxDistanceKm());
    }

    @Transactional(readOnly = true)
    public PlanningSettingsResponse get() {
        return response(load());
    }

    @Transactional
    public PlanningSettingsResponse update(UpdatePlanningSettingsRequest request) {
        PlanningSettings settings = load();
        settings.setDayStartTime(request.dayStartTime());
        settings.setDayEndTime(request.dayEndTime());
        settings.setShortDistanceParkingMaxDistanceKm(request.shortDistanceParkingMaxDistanceKm());
        return response(repository.save(settings));
    }

    private PlanningSettings load() {
        return repository.findById(PlanningSettings.SINGLETON_ID)
            .orElseThrow(() -> new IllegalStateException("Les paramètres de planification ne sont pas initialisés."));
    }

    private static PlanningSettingsResponse response(PlanningSettings settings) {
        return new PlanningSettingsResponse(settings.getDayStartTime(), settings.getDayEndTime(),
            settings.getShortDistanceParkingMaxDistanceKm());
    }

    public record PlanningSettingsValues(LocalTime dayStartTime, LocalTime dayEndTime,
            int shortDistanceParkingMaxDistanceKm) {
    }
}
