package com.optiroute.backend.dto.request.vehicle;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record TrailerTypeRequest(String label, @NotNull @Min(0) Integer loadingDuration,
        @NotNull @Min(0) Integer unloadingDuration) {
}