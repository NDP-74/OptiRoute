package com.optiroute.backend.dto.request.transport;

import com.optiroute.backend.dto.response.route.RouteDto;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TransportFromRouteRequest(@NotNull @Valid TransportRequest transport, @NotNull RouteDto selectedRoute,
        List<@NotNull @Valid PendingEventRequest> events, boolean replan,
        List<@NotNull @Positive Long> deletedEventIds) {
    public TransportFromRouteRequest(TransportRequest transport, RouteDto selectedRoute) {
        this(transport, selectedRoute, null, false, null);
    }
}