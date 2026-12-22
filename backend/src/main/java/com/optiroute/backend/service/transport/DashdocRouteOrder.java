package com.optiroute.backend.service.transport;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;

final class DashdocRouteOrder {
    static List<Route> sorted(Service service, List<Route> routes,
            DashdocSnapshotService snapshots, EmptyTripService emptyTrips) {
        Map<String, SegmentTiming> snapshot = "DASHDOC".equalsIgnoreCase(service.getExternalSource())
            && routes.stream().anyMatch(route -> route.getSegmentUid() != null)
                ? snapshots.latest(service.getExternalId()) : Map.of();
        return routes.stream().sorted(emptyTrips.hasOverlapCorrection(routes)
            ? correctedOrder() : order(snapshot)).toList();
    }

    static Comparator<Route> correctedOrder() {
        return Comparator.comparing(Route::getDepartureStart, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Route::getId);
    }

    static Comparator<Route> order(Map<String, SegmentTiming> snapshot) {
        return Comparator.comparingInt((Route route) -> {
            SegmentTiming segment = route.getSegmentUid() == null ? null : snapshot.get(route.getSegmentUid());
            return segment == null ? Integer.MAX_VALUE : segment.order();
        }).thenComparing(Route::getId);
    }

    private DashdocRouteOrder() {}

}
