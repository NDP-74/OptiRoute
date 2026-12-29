package com.optiroute.backend.dto.fee;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.optiroute.backend.entity.fee.DriverFee;
import jakarta.validation.constraints.NotNull;

public final class DriverFeeDtos {
    private DriverFeeDtos() {}

    public record Type(Long id, String label) {}
    public record Input(@NotNull Long costParameterId, @NotNull LocalDate actionDate) {}
    public record Decision(@NotNull DriverFee.Status status) {}
    public record Fee(Long id, Long driverId, Long costParameterId, String label, LocalDate actionDate,
        DriverFee.Origin origin, DriverFee.Status status, OffsetDateTime createdAt, OffsetDateTime dueAt,
        OffsetDateTime respondedAt, boolean overdue) {}
    public record Overview(LocalDate today, List<Type> types, List<Fee> pending, List<Fee> month) {}
}
