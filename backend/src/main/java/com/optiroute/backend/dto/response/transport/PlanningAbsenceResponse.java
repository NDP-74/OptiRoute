package com.optiroute.backend.dto.response.transport;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.optiroute.backend.type.absence.DayPart;

public record PlanningAbsenceResponse(Long id, Long driverId, String driverName, String typeName,
    boolean paid, LocalDate startDate, DayPart startPart, LocalDate endDate, DayPart endPart,
    OffsetDateTime createdAt) {
}
