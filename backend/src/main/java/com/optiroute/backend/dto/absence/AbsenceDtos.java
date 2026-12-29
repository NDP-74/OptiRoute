package com.optiroute.backend.dto.absence;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.DayPart;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AbsenceDtos {
    private AbsenceDtos() {}

    public record TypeInput(@NotBlank @Size(max = 100) String name, @NotNull Boolean paid) {}
    public record TypeActiveInput(@NotNull Boolean active) {}
    public record TypeResponse(Long id, String name, boolean active, boolean paid) {}

    public record RequestResponse(Long id, Long driverId, String driverFirstName, String driverLastName,
        Long absenceTypeId, String absenceTypeName, LocalDate startDate, DayPart startPart, LocalDate endDate, DayPart endPart,
        AbsenceStatus status, OffsetDateTime createdAt, OffsetDateTime decidedAt, String decidedByLogin, String decisionReason) {}
    public record DecisionInput(@NotNull AbsenceDecision decision, @Size(max = 500) String reason) {}
}
