package com.optiroute.backend.dto.absence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.DayPart;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AbsenceDtos {
    private AbsenceDtos() {}

    public record TypeInput(@NotBlank @Size(max = 100) String name, BalanceKind balanceKind) {}
    public record TypeActiveInput(@NotNull Boolean active) {}
    public record TypeBalanceInput(@NotNull BalanceKind balanceKind) {}
    public record TypeResponse(Long id, String name, boolean active, BalanceKind balanceKind) {}

    public record RequestResponse(Long id, Long driverId, String driverFirstName, String driverLastName,
        Long absenceTypeId, String absenceTypeName, LocalDate startDate, DayPart startPart, LocalDate endDate, DayPart endPart,
        AbsenceStatus status, OffsetDateTime createdAt, OffsetDateTime decidedAt, String decidedByLogin, String decisionReason,
        Long debitedAccountId, BigDecimal debitedDays) {}
    public record DecisionInput(@NotNull AbsenceDecision decision, @Size(max = 500) String reason,
        @Min(1) Long accountId, @Min(0) Long accountVersion) {}
    public record DecisionPreview(BigDecimal days, BalanceKind balanceKind, List<AccountResponse> accounts) {}

    public record AccountInput(@NotNull Long driverId, @NotNull BalanceKind kind,
        LocalDate periodStart, LocalDate periodEnd,
        @NotNull @Digits(integer = 7, fraction = 2) BigDecimal balance) {}
    public record BalanceInput(@NotNull @Digits(integer = 7, fraction = 2) BigDecimal balance,
        @NotNull @Min(0) Long version) {}
    public record AccountResponse(Long id, Long driverId, String driverFirstName, String driverLastName,
        BalanceKind kind, LocalDate periodStart, LocalDate periodEnd, BigDecimal balance, Long version) {}
}
