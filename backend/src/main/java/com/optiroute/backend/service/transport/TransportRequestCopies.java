package com.optiroute.backend.service.transport;

import java.time.OffsetDateTime;
import java.util.List;

import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.type.RouteTimeMode;

final class TransportRequestCopies {
    private TransportRequestCopies() {}

    static TransportRequest withService(TransportRequest source, Long customerId, boolean emptyTrip,
            ServiceTiming timing, List<Position> waypoints) {
        return copy(source, customerId, emptyTrip, source.externalId(), source.externalSource(),
            source.routeTime(), source.timeMode(), source.originName(), source.originAddress(), source.originLat(), source.originLng(),
            source.destinationName(), source.destinationAddress(), source.destinationLat(), source.destinationLng(), timing, waypoints);
    }

    static TransportRequest withRoute(TransportRequest source, String originName, String originAddress, double originLat,
            double originLng, String destinationName, String destinationAddress, double destinationLat, double destinationLng,
            OffsetDateTime routeTime, RouteTimeMode timeMode, List<Position> waypoints) {
        return copy(source, source.customerId(), source.emptyTrip(), source.externalId(), source.externalSource(),
            routeTime, timeMode, originName, originAddress, originLat, originLng,
            destinationName, destinationAddress, destinationLat, destinationLng, source.serviceTiming(), waypoints);
    }

    static TransportRequest emptyTripRoute(TransportRequest source, String originName, String originAddress, double originLat,
            double originLng, String destinationName, String destinationAddress, double destinationLat, double destinationLng,
            OffsetDateTime routeTime, RouteTimeMode timeMode, ServiceTiming timing) {
        return copy(source, null, true, null, "MANUAL", routeTime, timeMode,
            originName, originAddress, originLat, originLng, destinationName, destinationAddress, destinationLat, destinationLng,
            timing, null);
    }

    private static TransportRequest copy(TransportRequest source, Long customerId, boolean emptyTrip, String externalId,
            String externalSource, OffsetDateTime routeTime, RouteTimeMode timeMode, String originName, String originAddress,
            double originLat, double originLng, String destinationName, String destinationAddress, double destinationLat,
            double destinationLng, ServiceTiming timing, List<Position> waypoints) {
        return new TransportRequest(source.name(), source.driverId(), source.tractorId(), source.semiTrailerId(), customerId,
            emptyTrip, externalId, externalSource, routeTime, timeMode, originName, originAddress, originLat, originLng,
            destinationName, destinationAddress, destinationLat, destinationLng, source.revenue(), timing, waypoints);
    }
}
