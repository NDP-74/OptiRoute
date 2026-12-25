package com.optiroute.backend.dto.response.transport;

import java.math.BigDecimal;
import java.util.List;
import java.time.LocalDate;
import java.util.Map;

public record PlanningUnassignedVehiclesResponse(List<String> registrations, BigDecimal depreciationCost, List<PlanningUnassignedVehicleResponse> vehicles,
    Map<LocalDate, BigDecimal> depreciationByDay) {
}
