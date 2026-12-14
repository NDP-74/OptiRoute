package com.optiroute.backend.service.transport;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.model.RouteTimeline;
import com.optiroute.backend.service.driver.DriverService;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.driver.DriverType;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
class TransportRoutePlanner {

    private static final ZoneId PLANNING_ZONE = ZoneId.of("Europe/Paris");
    // Conduite maximale pour rejoindre le stationnement d'un grand régional (le retour peut dépasser 20 h)
    static final long MAX_PARKING_DRIVING_SECONDS = 10 * 3600;
    // Écart toléré entre deux calculs HERE d'un même trajet (durées recalculées vers une autre destination ou heure)
    static final Duration HERE_TOLERANCE = Duration.ofMinutes(5);
    static final long PRE_DELIVERY_STOP_METERS = 20_000;
    static final long FALLBACK_PRE_DELIVERY_STOP_METERS = 10_000;

    private final DriverService driverService;
    private final RouteRequestFactory routeRequestFactory;
    private final RouteOptimizationService routeOptimizationService;

    List<TransportRouteSegment> plan(TransportRequest transport, RouteDto selectedRoute) {
        return plan(transport, selectedRoute, null);
    }

    List<TransportRouteSegment> plan(TransportRequest transport, RouteDto selectedRoute, RouteRequest initialRequest) {
        if ("DASHDOC".equalsIgnoreCase(transport.externalSource())
                && transport.timeMode() == RouteTimeMode.ARRIVAL && transport.routeTime() != null) {
            OffsetDateTime start = transport.routeTime().minusSeconds(selectedRoute.getDuration());
            if (date(start).equals(date(transport.routeTime()))
                    && !start.isBefore(at(date(start), 5))
                    && !transport.routeTime().isAfter(at(date(start), 20))) {
                return List.of(new TransportRouteSegment(transport, selectedRoute, true));
            }
        }
        ServiceTiming timing = transport.serviceTiming();
        OffsetDateTime deadline = deliveryDeadline(transport);
        OffsetDateTime departure;
        boolean dashdocScheduledDeparture = "DASHDOC".equalsIgnoreCase(transport.externalSource())
            && transport.routeTime() != null
            && transport.timeMode() != RouteTimeMode.ARRIVAL;
        if (dashdocScheduledDeparture) {
            departure = transport.routeTime();
        } else if (timing != null && timing.departureStart() != null) {
            departure = timing.departureStart().plusMinutes(minutes(timing.loadingDurationMinutes()));
        } else if (transport.routeTime() != null && transport.timeMode() != RouteTimeMode.ARRIVAL) {
            departure = transport.routeTime();
        } else if (deadline != null) {
            departure = latestDeparture(deadline, selectedRoute.getDuration());
        } else {
            return List.of(new TransportRouteSegment(transport, selectedRoute, false));
        }
        departure = normalizeDeparture(departure, deadline, selectedRoute.getDuration());
        boolean departureIsFixed = dashdocScheduledDeparture
            || (timing != null && timing.departureStart() != null)
            || (transport.routeTime() != null && transport.timeMode() != RouteTimeMode.ARRIVAL);
        GpsModeType mode = selectedRoute.getType() == null ? GpsModeType.FASTEST : selectedRoute.getType();
        Driver driver = transport.driverId() == null ? null : driverService.getEntityById(transport.driverId());
        boolean regional = driver != null && driver.getDriverType() == DriverType.REGIONAL;
        TransportRequest current = timedRequest(transport, departure, RouteTimeMode.DEPARTURE);
        OffsetDateTime availableFrom = departureIsFixed ? departure : null;
        List<TransportRouteSegment> segments = new ArrayList<>();

        if (regional && deadline != null && date(deadline).isAfter(date(departure))) {
            current = returnToParking(current, driver, deadline, mode, segments);
            availableFrom = parkingAvailability(segments.getLast());
        }

        while (true) {
            RouteDto route;
            if (initialRequest != null && Objects.equals(initialRequest.getRouteTime(), current.routeTime())
                    && initialRequest.getTimeMode() == current.timeMode()
                    && Double.compare(initialRequest.getOrigin().getLat(), current.originLat()) == 0
                    && Double.compare(initialRequest.getOrigin().getLng(), current.originLng()) == 0
                    && Double.compare(initialRequest.getDestination().getLat(), current.destinationLat()) == 0
                    && Double.compare(initialRequest.getDestination().getLng(), current.destinationLng()) == 0
                    && segments.isEmpty()) {
                route = selectedRoute;
            } else {
                route = calculate(current, mode);
            }
            initialRequest = null;
            OffsetDateTime start = current.timeMode() == RouteTimeMode.ARRIVAL
                ? current.routeTime().minusSeconds(route.getDuration()) : current.routeTime();
            if (startsTooEarly(start, availableFrom)) {
                throw conflict("le départ recalculé précède la disponibilité du conducteur après la coupure.");
            }
            OffsetDateTime cutoff = at(date(start), 20);
            OffsetDateTime arrival = start.plusSeconds(route.getDuration());
            if (!arrival.isAfter(cutoff) && deadline != null && arrival.isAfter(deadline)) {
                current = timedRequest(current, deadline, RouteTimeMode.ARRIVAL);
                route = calculate(current, mode);
                start = current.routeTime().minusSeconds(route.getDuration());
                if (startsTooEarly(start, availableFrom)) {
                    throw conflict("le départ recalculé précède la disponibilité du conducteur après la coupure.");
                }
                cutoff = at(date(start), 20);
                arrival = start.plusSeconds(route.getDuration());
            }
            boolean overnight = arrival.isAfter(cutoff)
                || (deadline != null && date(deadline).isAfter(date(start)));
            RouteTimeline timeline = null;
            if (overnight && driver != null && driver.getDriverType() == DriverType.SHORT_DISTANCE
                    && driver.getLocationLatitude() != null && driver.getLocationLongitude() != null) {
                timeline = routeOptimizationService.calculateTimeline(calculationRequest(current, mode));
                List<TransportRouteSegment> parkingSegments = planOptionalParking(
                    timedRequest(current, start, RouteTimeMode.DEPARTURE), driver, deadline, mode, timeline);
                if (!parkingSegments.isEmpty()) {
                    segments.addAll(parkingSegments);
                    return segments;
                }
            }
            boolean deliveredOnLaterDay = !regional && deadline != null && date(deadline).isAfter(date(start));
            if (!arrival.isAfter(cutoff)) {
                if (deadline != null && arrival.isAfter(deadline)) {
                    throw conflict("la livraison ne peut pas être réalisée dans la fenêtre prévue.");
                }
                if (deliveredOnLaterDay) {
                    current = stopBeforeDestination(current, start, cutoff, timeline, deadline, mode, segments);
                    availableFrom = at(date(start).plusDays(1), 0);
                    continue;
                }
                segments.add(new TransportRouteSegment(current, route, true));
                return segments;
            }
            if (regional && !segments.isEmpty()) {
                throw conflict("la destination est inaccessible avant 20 h depuis le stationnement du régional.");
            }
            if (regional) {
                current = returnToParking(current, driver, deadline, mode, segments);
                availableFrom = parkingAvailability(segments.getLast());
                continue;
            }

            if (timeline == null) {
                timeline = routeOptimizationService.calculateTimeline(calculationRequest(current, mode));
            }
            Duration interval = Duration.between(start, cutoff);
            double elapsed = interval.getSeconds() + interval.getNano() / 1_000_000_000.0;
            if (elapsed >= timeline.durationSeconds() && !arrival.isAfter(cutoff.plus(HERE_TOLERANCE))
                    && (deadline == null || !arrival.isAfter(deadline))) {
                // La chronologie HERE termine le trajet avant 20 h : le dépassement du calcul principal est dans la tolérance
                if (deliveredOnLaterDay) {
                    current = stopBeforeDestination(current, start, cutoff, timeline, deadline, mode, segments);
                    availableFrom = at(date(start).plusDays(1), 0);
                    continue;
                }
                segments.add(new TransportRouteSegment(current, route, true));
                return segments;
            }
            if (elapsed <= 0 || elapsed >= timeline.durationSeconds()) {
                throw conflict("la chronologie HERE est incompatible avec la durée du trajet à découper.");
            }
            RouteTimeline.Cut cut = timeline.positionAt(elapsed);
            List<Position> waypoints = current.waypoints() == null ? List.of() : current.waypoints();
            if (cut.remainingWaypointIndex() > waypoints.size()) {
                throw conflict("les sections HERE ne correspondent pas aux points de passage.");
            }
            Position stop = cut.position();
            TransportRequest first = segmentRequest(current, current.originName(), current.originAddress(),
                current.originLat(), current.originLng(), "Arrêt de nuit à 20 h", null, stop.getLat(), stop.getLng(),
                waypoints.subList(0, cut.firstWaypointCount()), cutoff, RouteTimeMode.ARRIVAL);
            RouteDto firstRoute = calculate(first, mode);
            OffsetDateTime firstDeparture = cutoff.minusSeconds(firstRoute.getDuration());
            if (firstDeparture.isBefore(start.minus(HERE_TOLERANCE)) || !date(firstDeparture).equals(date(start))) {
                throw conflict("rejoindre le point d'arrêt à 20 h impose un départ avant l'heure disponible.");
            }
            segments.add(new TransportRouteSegment(first, firstRoute, true));
            TransportRequest remaining = segmentRequest(current, "Arrêt de nuit à 20 h", null,
                stop.getLat(), stop.getLng(), current.destinationName(), current.destinationAddress(),
                current.destinationLat(), current.destinationLng(),
                waypoints.subList(cut.remainingWaypointIndex(), waypoints.size()), cutoff, RouteTimeMode.DEPARTURE);
            current = resume(remaining, cutoff, date(cutoff).plusDays(1), deadline, mode);
            availableFrom = at(date(cutoff).plusDays(1), 0);
        }
    }

    // La destination serait atteinte avant 20 h alors que la livraison est un jour suivant :
    // arrêt à 20 km (sinon 10 km) de la destination, le reste est parcouru le jour de la livraison.
    private TransportRequest stopBeforeDestination(TransportRequest current, OffsetDateTime start,
            OffsetDateTime cutoff, RouteTimeline timeline, OffsetDateTime deadline, GpsModeType mode,
            List<TransportRouteSegment> segments) {
        TransportRequest departing = timedRequest(current, start, RouteTimeMode.DEPARTURE);
        if (timeline == null) {
            timeline = routeOptimizationService.calculateTimeline(calculationRequest(departing, mode));
        }
        long distance = PRE_DELIVERY_STOP_METERS;
        RouteTimeline.Cut cut = timeline.positionBeforeEnd(distance);
        if (cut == null) {
            distance = FALLBACK_PRE_DELIVERY_STOP_METERS;
            cut = timeline.positionBeforeEnd(distance);
        }
        if (cut == null) {
            throw conflict("le trajet fait moins de 10 km et ne peut pas être réparti entre le jour de départ "
                + "et le jour de livraison.");
        }
        List<Position> waypoints = current.waypoints() == null ? List.of() : current.waypoints();
        if (cut.remainingWaypointIndex() > waypoints.size()) {
            throw conflict("les sections HERE ne correspondent pas aux points de passage.");
        }
        String label = "Arrêt à " + distance / 1000 + " km de la livraison";
        Position stop = cut.position();
        TransportRequest first = segmentRequest(departing, current.originName(), current.originAddress(),
            current.originLat(), current.originLng(), label, null, stop.getLat(), stop.getLng(),
            waypoints.subList(0, cut.firstWaypointCount()), start, RouteTimeMode.DEPARTURE);
        RouteDto firstRoute = calculate(first, mode);
        OffsetDateTime firstArrival = start.plusSeconds(firstRoute.getDuration());
        if (firstArrival.isAfter(cutoff.plus(HERE_TOLERANCE))) {
            throw conflict("l'arrêt avant livraison ne peut pas être atteint avant 20 h.");
        }
        segments.add(new TransportRouteSegment(first, firstRoute, true));
        TransportRequest remaining = segmentRequest(departing, label, null, stop.getLat(), stop.getLng(),
            current.destinationName(), current.destinationAddress(), current.destinationLat(), current.destinationLng(),
            waypoints.subList(cut.remainingWaypointIndex(), waypoints.size()), firstArrival, RouteTimeMode.DEPARTURE);
        return resume(remaining, firstArrival, date(start).plusDays(1), deadline, mode);
    }

    private List<TransportRouteSegment> planOptionalParking(TransportRequest current, Driver driver,
            OffsetDateTime deadline, GpsModeType mode, RouteTimeline timeline) {
        double lat = driver.getLocationLatitude().doubleValue();
        double lng = driver.getLocationLongitude().doubleValue();
        RouteTimeline.Proximity proximity = timeline.proximityTo(new Position(lat, lng));
        if (proximity.distanceMeters() >= 50_000) {
            return List.of();
        }
        LocalDate nextDay = date(current.routeTime()).plusDays(1);
        OffsetDateTime morning = at(nextDay, 5);
        OffsetDateTime evening = at(nextDay, 20);
        // Le stationnement n'est retenu que si la livraison devient réalisable le lendemain :
        // une fenêtre de livraison qui ouvre après le lendemain 20 h impose de réévaluer la nuit suivante.
        ServiceTiming timing = current.serviceTiming();
        if (timing != null && timing.arrivalStart() != null && timing.arrivalStart().isAfter(evening)) {
            return List.of();
        }
        List<Position> waypoints = current.waypoints() == null ? List.of() : current.waypoints();
        int firstWaypointCount = Math.min(proximity.firstWaypointCount(), waypoints.size());
        int remainingWaypointIndex = Math.min(proximity.remainingWaypointIndex(), waypoints.size());
        TransportRequest parking = segmentRequest(current, current.originName(), current.originAddress(),
            current.originLat(), current.originLng(), driver.getLocationLabel(), driver.getLocationLabel(),
            lat, lng, waypoints.subList(0, firstWaypointCount), current.routeTime(), RouteTimeMode.DEPARTURE);
        RouteDto firstRoute = calculate(parking, mode);
        if (firstRoute.getDuration() > MAX_PARKING_DRIVING_SECONDS) {
            return List.of();
        }
        OffsetDateTime parkingArrival = parking.routeTime().plusSeconds(firstRoute.getDuration());
        OffsetDateTime target = deadline == null || deadline.isAfter(evening) ? evening : deadline;
        if (target.isBefore(morning)) {
            return List.of();
        }
        TransportRequest remaining = segmentRequest(current, driver.getLocationLabel(), driver.getLocationLabel(),
            lat, lng, current.destinationName(), current.destinationAddress(), current.destinationLat(),
            current.destinationLng(), waypoints.subList(remainingWaypointIndex, waypoints.size()),
            deadline == null ? morning : target, deadline == null ? RouteTimeMode.DEPARTURE : RouteTimeMode.ARRIVAL);
        RouteDto secondRoute = calculate(remaining, mode);
        OffsetDateTime secondDeparture = deadline == null ? morning : target.minusSeconds(secondRoute.getDuration());
        OffsetDateTime secondArrival = secondDeparture.plusSeconds(secondRoute.getDuration());
        if (secondDeparture.isBefore(morning) || secondDeparture.isBefore(parkingArrival)
                || secondArrival.isAfter(evening) || (deadline != null && secondArrival.isAfter(deadline))) {
            return List.of();
        }
        TransportRequest preferred = preferredResume(remaining, parkingArrival, nextDay, deadline, mode);
        if (preferred != null) {
            RouteDto preferredRoute = calculate(preferred, mode);
            OffsetDateTime preferredDeparture = preferred.timeMode() == RouteTimeMode.ARRIVAL
                ? preferred.routeTime().minusSeconds(preferredRoute.getDuration()) : preferred.routeTime();
            OffsetDateTime preferredArrival = preferredDeparture.plusSeconds(preferredRoute.getDuration());
            if (!preferredDeparture.isBefore(morning) && preferredDeparture.isAfter(parkingArrival)
                    && !preferredArrival.isAfter(target)) {
                remaining = preferred;
                secondRoute = preferredRoute;
            }
        }
        return List.of(new TransportRouteSegment(parking, firstRoute, true),
            new TransportRouteSegment(remaining, secondRoute, true));
    }

    private TransportRequest returnToParking(TransportRequest current, Driver driver, OffsetDateTime deadline,
            GpsModeType mode, List<TransportRouteSegment> segments) {
        if (driver.getLocationLatitude() == null || driver.getLocationLongitude() == null) {
            throw conflict("le lieu de stationnement du régional est manquant.");
        }
        double lat = driver.getLocationLatitude().doubleValue();
        double lng = driver.getLocationLongitude().doubleValue();
        TransportRequest parking = segmentRequest(current, current.originName(), current.originAddress(),
            current.originLat(), current.originLng(), driver.getLocationLabel(), driver.getLocationLabel(),
            lat, lng, current.waypoints(), current.routeTime(), RouteTimeMode.DEPARTURE);
        RouteDto route = calculate(parking, mode);
        OffsetDateTime arrival = parking.routeTime().plusSeconds(route.getDuration());
        segments.add(new TransportRouteSegment(parking, route, true));
        TransportRequest remaining = segmentRequest(current, driver.getLocationLabel(), driver.getLocationLabel(),
            lat, lng, current.destinationName(), current.destinationAddress(), current.destinationLat(),
            current.destinationLng(), List.of(), arrival, RouteTimeMode.DEPARTURE);
        return resume(remaining, arrival, date(parking.routeTime()).plusDays(1), deadline, mode);
    }

    private TransportRequest resume(TransportRequest remaining, OffsetDateTime lastArrival,
            LocalDate nextDay, OffsetDateTime deadline, GpsModeType mode) {
        OffsetDateTime morning = at(nextDay, 5);
        if (deadline == null) {
            if (lastArrival.isAfter(morning)) {
                morning = normalizeDeparture(lastArrival, null, 0);
            }
            return timedRequest(remaining, morning, RouteTimeMode.DEPARTURE);
        }
        TransportRequest preferred = preferredResume(remaining, lastArrival, nextDay, deadline, mode);
        if (preferred != null) {
            return preferred;
        }
        OffsetDateTime target = deadline.isAfter(at(date(deadline), 20)) ? at(date(deadline), 20) : deadline;
        if (date(target).isBefore(nextDay)) {
            throw conflict("la livraison est prévue avant la reprise du lendemain.");
        }
        RouteDto estimate = calculate(timedRequest(remaining, target, RouteTimeMode.ARRIVAL), mode);
        long available = availableDriving(morning, target);
        OffsetDateTime departure;
        if (estimate.getDuration() <= available) {
            departure = latestDeparture(target, estimate.getDuration());
        } else {
            OffsetDateTime earlyReference = target.isBefore(morning) ? target : morning;
            departure = earlyReference.minusSeconds(estimate.getDuration() - available);
            if (departure.isBefore(at(nextDay, 0))) {
                throw conflict("la livraison impose une reprise avant le lendemain de la coupure à 20 h.");
            }
        }
        if (!departure.isAfter(lastArrival) || !departure.isBefore(target)) {
            throw conflict("la reprise et la livraison sont incompatibles avec la coupure nocturne.");
        }
        return date(departure).equals(date(target))
            ? timedRequest(remaining, target, RouteTimeMode.ARRIVAL)
            : timedRequest(remaining, departure, RouteTimeMode.DEPARTURE);
    }

    private TransportRequest preferredResume(TransportRequest remaining, OffsetDateTime lastArrival,
            LocalDate nextDay, OffsetDateTime deadline, GpsModeType mode) {
        ServiceTiming timing = remaining.serviceTiming();
        if (deadline == null || timing == null || timing.arrivalStart() == null) {
            return null;
        }
        OffsetDateTime target = timing.arrivalStart();
        if (date(target).isBefore(nextDay) || target.isAfter(deadline)
                || target.isAfter(at(date(target), 20))) {
            return null;
        }
        // Jour de livraison : arrivée à la borne minimale, sinon départ à 5 h le jour même dans la limite de la borne maximale
        OffsetDateTime deliveryMorning = at(date(target), 5);
        TransportRequest atMinimum = timedRequest(remaining, target, RouteTimeMode.ARRIVAL);
        RouteDto estimate = calculate(atMinimum, mode);
        OffsetDateTime direct = target.minusSeconds(estimate.getDuration());
        if (!direct.isBefore(deliveryMorning) && direct.isAfter(lastArrival)) {
            return atMinimum;
        }
        if (deliveryMorning.isAfter(lastArrival)) {
            TransportRequest fromMorning = timedRequest(remaining, deliveryMorning, RouteTimeMode.DEPARTURE);
            OffsetDateTime arrival = deliveryMorning.plusSeconds(calculate(fromMorning, mode).getDuration());
            if (!arrival.isBefore(target) && !arrival.isAfter(deadline) && !arrival.isAfter(at(date(target), 20))) {
                return fromMorning;
            }
        }
        // Trajet restant trop long pour le seul jour de livraison : réparti sur les journées précédentes
        OffsetDateTime morning = at(nextDay, 5);
        if (estimate.getDuration() <= availableDriving(morning, target)) {
            OffsetDateTime departure = latestDeparture(target, estimate.getDuration());
            if (!departure.isBefore(morning) && departure.isAfter(lastArrival)) {
                return date(departure).equals(date(target))
                    ? atMinimum
                    : timedRequest(remaining, departure, RouteTimeMode.DEPARTURE);
            }
        }
        return null;
    }

    private OffsetDateTime normalizeDeparture(OffsetDateTime departure, OffsetDateTime deadline, long duration) {
        LocalTime time = departure.atZoneSameInstant(PLANNING_ZONE).toLocalTime();
        if (!time.isBefore(LocalTime.of(20, 0))) {
            return at(date(departure).plusDays(1), 5);
        }
        OffsetDateTime morning = at(date(departure), 5);
        if (departure.isBefore(morning)) {
            if (deadline != null && duration > availableDriving(morning, deadline)) {
                return departure;
            }
            return morning;
        }
        return departure;
    }

    private OffsetDateTime latestDeparture(OffsetDateTime arrival, long duration) {
        OffsetDateTime end = arrival.isAfter(at(date(arrival), 20)) ? at(date(arrival), 20) : arrival;
        long remaining = duration;
        while (remaining > 0) {
            OffsetDateTime morning = at(date(end), 5);
            long available = Math.max(0, Duration.between(morning, end).getSeconds());
            if (remaining <= available) {
                return end.minusSeconds(remaining);
            }
            remaining -= available;
            end = at(date(end).minusDays(1), 20);
        }
        return end;
    }

    private long availableDriving(OffsetDateTime start, OffsetDateTime deadline) {
        long seconds = 0;
        for (LocalDate day = date(start); !day.isAfter(date(deadline)); day = day.plusDays(1)) {
            OffsetDateTime from = day.equals(date(start)) ? start : at(day, 5);
            OffsetDateTime end = at(day, 20).isAfter(deadline) ? deadline : at(day, 20);
            seconds += Math.max(0, Duration.between(from, end).getSeconds());
        }
        return seconds;
    }

    private OffsetDateTime deliveryDeadline(TransportRequest transport) {
        ServiceTiming timing = transport.serviceTiming();
        OffsetDateTime arrival = timing == null ? null
            : timing.arrivalEnd() != null ? timing.arrivalEnd() : timing.arrivalStart();
        if (arrival != null) return arrival;
        return transport.timeMode() == RouteTimeMode.ARRIVAL ? transport.routeTime() : null;
    }

    private RouteDto calculate(TransportRequest transport, GpsModeType mode) {
        RouteDto route = routeOptimizationService.calculateRoute(calculationRequest(transport, mode), mode)
            .getRoutes().stream().findFirst()
            .orElseThrow(() -> conflict("aucun itinéraire disponible pour le segment du service."));
        if (route.getDuration() < 0) {
            throw conflict("la durée du trajet est invalide.");
        }
        return route;
    }

    private RouteRequest calculationRequest(TransportRequest transport, GpsModeType mode) {
        RouteRequest request = routeRequestFactory.fromTransport(transport);
        request.setRouteTime(transport.routeTime());
        request.setTimeMode(transport.timeMode());
        request.setDriverId(transport.driverId());
        request.setMode(mode);
        return request;
    }

    private TransportRequest timedRequest(TransportRequest source, OffsetDateTime time, RouteTimeMode mode) {
        return segmentRequest(source, source.originName(), source.originAddress(), source.originLat(), source.originLng(),
            source.destinationName(), source.destinationAddress(), source.destinationLat(), source.destinationLng(),
            source.waypoints(), time, mode);
    }

    private TransportRequest segmentRequest(TransportRequest source, String originName, String originAddress,
            double originLat, double originLng, String destinationName, String destinationAddress, double destinationLat,
            double destinationLng, List<Position> waypoints, OffsetDateTime routeTime, RouteTimeMode timeMode) {
        return new TransportRequest(source.name(), source.driverId(), source.tractorId(), source.semiTrailerId(),
            source.customerId(), source.emptyTrip(), source.externalId(), source.externalSource(), routeTime, timeMode,
            originName, originAddress, originLat, originLng, destinationName, destinationAddress, destinationLat,
            destinationLng, source.revenue(), source.serviceTiming(), waypoints == null ? List.of() : new ArrayList<>(waypoints));
    }

    private static LocalDate date(OffsetDateTime time) {
        return time.atZoneSameInstant(PLANNING_ZONE).toLocalDate();
    }

    private static OffsetDateTime at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(PLANNING_ZONE).toOffsetDateTime();
    }

    private static int minutes(Integer value) {
        return value == null ? 0 : value;
    }

    private static OffsetDateTime arrival(TransportRouteSegment segment) {
        return segment.request().timeMode() == RouteTimeMode.ARRIVAL ? segment.request().routeTime()
            : segment.request().routeTime().plusSeconds(segment.route().getDuration());
    }

    private static OffsetDateTime parkingAvailability(TransportRouteSegment segment) {
        OffsetDateTime midnight = at(date(segment.request().routeTime()).plusDays(1), 0);
        OffsetDateTime arrival = arrival(segment);
        return arrival.isAfter(midnight) ? arrival : midnight;
    }

    // Un départ recalculé jusqu'à HERE_TOLERANCE avant la disponibilité est accepté
    private static boolean startsTooEarly(OffsetDateTime start, OffsetDateTime availableFrom) {
        return availableFrom != null && start.isBefore(availableFrom.minus(HERE_TOLERANCE));
    }

    private static TransportPlanningException conflict(String reason) {
        return new TransportPlanningException("Planning incompatible : " + reason);
    }
}
