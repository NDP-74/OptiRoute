package com.optiroute.backend.dto.request.transport;

import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record PendingEventRequest(
    @NotNull @Negative Long clientId,
    @NotNull Long costParameterId,
    Long pointOfInterestId,
    Long tractorId,
    Long semiTrailerId,
    @PositiveOrZero Integer durationMinutes) {
}
