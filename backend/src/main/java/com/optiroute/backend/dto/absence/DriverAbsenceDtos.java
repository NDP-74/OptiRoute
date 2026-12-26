package com.optiroute.backend.dto.absence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.DayPart;
import jakarta.validation.constraints.NotNull;

public final class DriverAbsenceDtos {
    private DriverAbsenceDtos() {}

    public record Input(@NotNull Long typeId, @NotNull LocalDate startDate, @NotNull DayPart startPart,
        @NotNull LocalDate endDate, @NotNull DayPart endPart) {}
    public record Type(String id, String name) {}
    public record Account(String id, BalanceKind kind, LocalDate periodStart, LocalDate periodEnd, BigDecimal balance) {}
    public record Request(String id, String typeName, LocalDate startDate, DayPart startPart,
        LocalDate endDate, DayPart endPart, AbsenceStatus status, OffsetDateTime createdAt, String decisionReason) {}
    public record Overview(LocalDate today, List<Type> types, List<Account> accounts, List<Request> requests) {}
}
