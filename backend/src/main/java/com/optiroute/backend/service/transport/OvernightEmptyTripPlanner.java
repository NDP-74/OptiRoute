package com.optiroute.backend.service.transport;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.driver.DriverType;
import com.optiroute.backend.utils.RouteGeometry;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
class OvernightEmptyTripPlanner {
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    private final DriverRepository drivers;
    private final PlanningSettingsService settings;
    private final RouteRequestFactory requests;
    private final RouteOptimizationService routing;
    private final TransportRoutePlanner planner;

    String signature(Long driverId) {
        Driver driver = drivers.findById(driverId).orElse(null);
        var values = settings.current();
        return "|overnight|" + values + "|" + (driver == null ? "missing"
            : driver.getDriverType() + "|" + driver.getLocationLabel() + "|"
                + driver.getLocationLatitude() + "|" + driver.getLocationLongitude());
    }

    List<TransportRouteSegment> plan(TransportRequest base, Route previous, OffsetDateTime available,
            OffsetDateTime minimum, OffsetDateTime maximum, GpsModeType mode) {
        if (available.isAfter(maximum))
            throw new Conflict("Le déchargement précédent se termine après la fenêtre de chargement suivante.");
        Driver driver = drivers.findById(previous.getDriverId())
            .orElseThrow(() -> new Conflict("Conducteur introuvable pour la liaison entre journées."));
        if (driver.getDriverType() == null) throw new Conflict("Type de conducteur absent pour la liaison entre journées.");
        var values = settings.current();
        boolean parking = driver.getDriverType() == DriverType.REGIONAL;
        if (driver.getDriverType() == DriverType.SHORT_DISTANCE) {
            if (driver.getLocationLatitude() == null || driver.getLocationLongitude() == null)
                throw new Conflict("Lieu de stationnement absent pour le grand régional.");
            double distance = RouteGeometry.distance(new Position(previous.getDestinationLat(), previous.getDestinationLng()),
                new Position(driver.getLocationLatitude().doubleValue(), driver.getLocationLongitude().doubleValue()));
            parking = distance <= values.shortDistanceParkingMaxDistanceKm() * 1000.0;
        }
        if (parking) {
            if (driver.getLocationLatitude() == null || driver.getLocationLongitude() == null)
                throw new Conflict("Lieu de stationnement absent pour le régional.");
            return viaParking(base, driver, available, minimum, maximum, mode, values.dayStartTime());
        }
        if (samePosition(base.originLat(), base.originLng(), base.destinationLat(), base.destinationLng())) return List.of();
        TransportRequest request = copy(base, base.originName(), base.originAddress(), base.originLat(), base.originLng(),
            base.destinationName(), base.destinationAddress(), base.destinationLat(), base.destinationLng(),
            available, RouteTimeMode.DEPARTURE, new ServiceTiming(0, 0, available, null, minimum, maximum));
        var routeRequest = requests.fromTransport(request);
        routeRequest.setDriverId(request.driverId());
        RouteDto first = calculate(request, mode);
        List<TransportRouteSegment> segments;
        try {
            segments = planner.planAsLongHaul(request, first, routeRequest);
        } catch (TransportRoutePlanner.PlanningConflict ex) {
            throw new Conflict(ex.getMessage());
        }
        if (segments.isEmpty()) throw new IllegalStateException("Aucune portion calculée pour la liaison entre journées.");
        validate(segments, available, minimum, maximum);
        return segments;
    }

    private List<TransportRouteSegment> viaParking(TransportRequest base, Driver driver, OffsetDateTime available,
            OffsetDateTime minimum, OffsetDateTime maximum, GpsModeType mode, java.time.LocalTime dayStart) {
        double lat = driver.getLocationLatitude().doubleValue(), lng = driver.getLocationLongitude().doubleValue();
        String label = driver.getLocationLabel();
        List<TransportRouteSegment> segments = new ArrayList<>();
        OffsetDateTime parkingArrival = available;
        if (!samePosition(base.originLat(), base.originLng(), lat, lng)) {
            TransportRequest evening = copy(base, base.originName(), base.originAddress(), base.originLat(), base.originLng(),
                label, label, lat, lng, available, RouteTimeMode.DEPARTURE, base.serviceTiming());
            RouteDto route = calculate(evening, mode);
            parkingArrival = available.plusSeconds(route.getDuration());
            segments.add(new TransportRouteSegment(evening, route, true));
        }
        if (!samePosition(lat, lng, base.destinationLat(), base.destinationLng())) {
            TransportRequest morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                base.destinationLat(), base.destinationLng(), minimum, RouteTimeMode.ARRIVAL, base.serviceTiming());
            RouteDto route = calculate(morning, mode);
            OffsetDateTime departure = minimum.minusSeconds(route.getDuration());
            OffsetDateTime start = minimum.atZoneSameInstant(ZONE).toLocalDate().atTime(dayStart).atZone(ZONE).toOffsetDateTime();
            if (departure.isBefore(start)) {
                morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                    base.destinationLat(), base.destinationLng(), start, RouteTimeMode.DEPARTURE, base.serviceTiming());
                route = calculate(morning, mode);
                OffsetDateTime arrival = start.plusSeconds(route.getDuration());
                if (arrival.isAfter(maximum)) {
                    morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                        base.destinationLat(), base.destinationLng(), maximum, RouteTimeMode.ARRIVAL, base.serviceTiming());
                    route = calculate(morning, mode);
                    departure = maximum.minusSeconds(route.getDuration());
                } else if (arrival.isBefore(minimum)) {
                    morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                        base.destinationLat(), base.destinationLng(), minimum, RouteTimeMode.ARRIVAL, base.serviceTiming());
                    route = calculate(morning, mode);
                    departure = minimum.minusSeconds(route.getDuration());
                } else {
                    departure = start;
                }
            }
            OffsetDateTime midnight = minimum.atZoneSameInstant(ZONE).toLocalDate().atStartOfDay(ZONE).toOffsetDateTime();
            OffsetDateTime earliest = parkingArrival.isAfter(midnight) ? parkingArrival : midnight;
            if (departure.isBefore(earliest)) {
                departure = earliest;
                morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                    base.destinationLat(), base.destinationLng(), departure, RouteTimeMode.DEPARTURE, base.serviceTiming());
                route = calculate(morning, mode);
                if (departure.plusSeconds(route.getDuration()).isBefore(minimum)) {
                    morning = copy(base, label, label, lat, lng, base.destinationName(), base.destinationAddress(),
                        base.destinationLat(), base.destinationLng(), minimum, RouteTimeMode.ARRIVAL, base.serviceTiming());
                    route = calculate(morning, mode);
                    departure = minimum.minusSeconds(route.getDuration());
                }
            }
            if (departure.isBefore(midnight) || departure.isBefore(parkingArrival)
                    || departure.plusSeconds(route.getDuration()).isBefore(minimum)
                    || departure.plusSeconds(route.getDuration()).isAfter(maximum))
                throw new Conflict("Liaison entre journées incompatible avec le stationnement et la fenêtre de chargement.");
            segments.add(new TransportRouteSegment(morning, route, true));
        } else if (parkingArrival.isAfter(maximum)) {
            throw new Conflict("Stationnement atteint après la fenêtre de chargement.");
        }
        return segments;
    }

    private RouteDto calculate(TransportRequest request, GpsModeType mode) {
        var routeRequest = requests.fromTransport(request);
        routeRequest.setDriverId(request.driverId());
        RouteDto route = routing.calculateRoute(routeRequest, mode).getRoutes().stream()
            .filter(candidate -> candidate.getType() == mode).findFirst()
            .orElseThrow(() -> new IllegalStateException("Aucun itinéraire disponible pour la liaison entre journées."));
        if (route.getDuration() < 0) throw new IllegalStateException("Durée négative pour la liaison entre journées.");
        return route;
    }

    private static void validate(List<TransportRouteSegment> segments, OffsetDateTime available,
            OffsetDateTime minimum, OffsetDateTime deadline) {
        OffsetDateTime last = available;
        for (TransportRouteSegment segment : segments) {
            OffsetDateTime departure = segment.request().timeMode() == RouteTimeMode.ARRIVAL
                ? segment.request().routeTime().minusSeconds(segment.route().getDuration()) : segment.request().routeTime();
            OffsetDateTime arrival = departure.plusSeconds(segment.route().getDuration());
            if (departure.isBefore(last) || arrival.isAfter(deadline))
                throw new Conflict("Liaison entre journées incompatible avec les horaires des trajets chargés.");
            last = arrival;
        }
        if (last.isBefore(minimum))
            throw new Conflict("Liaison entre journées arrivée avant la fenêtre de chargement.");
    }

    private static boolean samePosition(double lat1, double lng1, double lat2, double lng2) {
        return Double.compare(lat1, lat2) == 0 && Double.compare(lng1, lng2) == 0;
    }

    private static TransportRequest copy(TransportRequest base, String fromName, String fromAddress, double fromLat, double fromLng,
            String toName, String toAddress, double toLat, double toLng, OffsetDateTime time, RouteTimeMode mode, ServiceTiming timing) {
        return new TransportRequest(base.name(), base.driverId(), base.tractorId(), base.semiTrailerId(), null, true,
            null, "MANUAL", time, mode, fromName, fromAddress, fromLat, fromLng, toName, toAddress, toLat, toLng,
            base.revenue(), timing, null);
    }

    static final class Conflict extends RuntimeException {
        Conflict(String message) { super(message); }
    }
}
