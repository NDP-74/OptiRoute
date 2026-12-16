package com.optiroute.backend.dto.request.transport;

import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record UpdatePlanningSettingsRequest(
        @NotNull @JsonFormat(pattern = "HH:mm") LocalTime dayStartTime,
        @NotNull @JsonFormat(pattern = "HH:mm") LocalTime dayEndTime,
        @NotNull @Min(0) Integer shortDistanceParkingMaxDistanceKm,
        @NotNull Boolean dashdocWebhookPaused) {

    @AssertTrue(message = "L'heure de début doit précéder l'heure de fin.")
    public boolean isDayWindowValid() {
        return dayStartTime == null || dayEndTime == null || dayStartTime.isBefore(dayEndTime);
    }
}
