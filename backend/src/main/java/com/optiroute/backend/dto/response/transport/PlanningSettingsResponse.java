package com.optiroute.backend.dto.response.transport;

import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

public record PlanningSettingsResponse(
        @JsonFormat(pattern = "HH:mm") LocalTime dayStartTime,
        @JsonFormat(pattern = "HH:mm") LocalTime dayEndTime,
        Integer shortDistanceParkingMaxDistanceKm,
        Boolean dashdocWebhookPaused) {
}
