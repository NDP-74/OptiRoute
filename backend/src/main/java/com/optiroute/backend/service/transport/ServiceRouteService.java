package com.optiroute.backend.service.transport;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.ServiceInfoRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.event.Event;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.DashdocRecalculationRequiredException;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.type.RouteTimeMode;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class ServiceRouteService {

    private final ServiceRepository serviceRepository;
    private final RouteRepository routeRepository;
    private final EventRepository eventRepository;
    private final TractorRepository tractorRepository;
    private final SemiTrailerRepository semiTrailerRepository;

    @Transactional
    public Service create(TransportRequest req, RoutesResponse response) {
        RouteDto fastestRoute = response.getRoutes().stream().min((route1, route2) -> Long.compare(route1.getDuration(),route2.getDuration()))
            .orElseThrow(() -> new IllegalArgumentException("No route available"));

        return create(req,fastestRoute);
    }

    @Transactional
    public Service create(TransportRequest req, RouteDto routeDto) {
        return create(req, List.of(new TransportRouteSegment(req, routeDto, false)));
    }

    @Transactional
    public Service create(TransportRequest req, List<TransportRouteSegment> segments) {
        Service service = new Service();
        applyService(service,req);
        service = serviceRepository.save(service);

        for (TransportRouteSegment segment : segments) {
            Route route = new Route();
            route.setService(service);
            applyRoute(route, segment);
            routeRepository.save(route);
        }

        return service;
    }

    @Transactional
    public Service update(Long id, TransportRequest req, RouteDto routeDto) {
        return update(id, req, List.of(new TransportRouteSegment(req, routeDto, false)));
    }

    // Replanification complète du service : les segments sont recalculés et les événements rattachés au nouveau segment correspondant
    @Transactional
    public Service update(Long id, TransportRequest req, List<TransportRouteSegment> segments) {
        Service service = serviceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        List<Route> existingRoutes = routeRepository.findByServiceIdOrderByIdAsc(id);
        List<Event> events = existingRoutes.isEmpty() ? List.of()
            : eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(existingRoutes.stream().map(Route::getId).toList());

        applyService(service,req);
        service = serviceRepository.save(service);

        List<Route> plannedRoutes = new ArrayList<>();
        for (int index = 0; index < segments.size(); index++) {
            Route route = index < existingRoutes.size() ? existingRoutes.get(index) : new Route();
            route.setService(service);
            applyRoute(route, segments.get(index));
            plannedRoutes.add(routeRepository.save(route));
        }
        reassignEvents(events, segments, plannedRoutes);
        if (existingRoutes.size() > segments.size()) {
            routeRepository.deleteAll(existingRoutes.subList(segments.size(), existingRoutes.size()));
        }

        return service;
    }

    // Modification isolée d'un segment : les autres segments du service ne sont pas modifiés
    @Transactional
    public Route updateRoute(Long serviceId, Long routeId, RouteSegmentRequest req) {
        Route route = routeRepository.findById(routeId).filter(candidate -> candidate.getService().getId().equals(serviceId))
            .orElseThrow(() -> new EntityNotFoundException("Route " + routeId + " not found for service " + serviceId));
        RouteDto routeDto = req.selectedRoute();

        route.setDriverId(req.driverId());
        route.setTractorId(req.tractorId());
        route.setSemiTrailerId(req.semiTrailerId());
        route.setEmptyTrip(req.emptyTrip());
        route.setWaypoints(userWaypoints(req.waypoints()));

        route.setOriginName(req.originName());
        route.setOriginAddress(req.originAddress());
        route.setOriginLat(req.originLat());
        route.setOriginLng(req.originLng());

        route.setDestinationName(req.destinationName());
        route.setDestinationAddress(req.destinationAddress());
        route.setDestinationLat(req.destinationLat());
        route.setDestinationLng(req.destinationLng());

        applyRouteDto(route, routeDto);
        if (req.timeMode() == RouteTimeMode.ARRIVAL) {
            route.setArrivalStart(req.routeTime());
            route.setDepartureStart(req.routeTime().minusSeconds(routeDto.getDuration()));
        } else {
            route.setDepartureStart(req.routeTime());
            route.setArrivalStart(req.routeTime().plusSeconds(routeDto.getDuration()));
        }
        route = routeRepository.save(route);

        List<Event> events = eventRepository.findByRouteIdOrderByIdAsc(route.getId());
        for (Event event : events) {
            attachEvent(event, route);
        }
        eventRepository.saveAll(events);

        return route;
    }

    // Mise à jour des informations du service sans toucher aux itinéraires ni aux horaires
    @Transactional
    public Service updateInfo(Long id, ServiceInfoRequest req) {
        Service service = serviceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        if (req.name() != null && !req.name().isBlank()) {
            service.setName(req.name());
        }
        service.setCustomerId(req.customerId());
        service.setRevenue(req.revenue());
        service.setLoadingDurationMinutes(req.loadingDurationMinutes());
        service.setUnloadingDurationMinutes(req.unloadingDurationMinutes());

        return serviceRepository.save(service);
    }

    @Transactional(noRollbackFor = DashdocRecalculationRequiredException.class)
    public void updateDashdocWithoutRouting(Long id, TransportRequest req, boolean timesChanged,
            OffsetDateTime previousScheduledDeparture) {
        Service service = serviceRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        List<Route> routes = routeRepository.findByServiceIdOrderByIdAsc(id);
        if (routes.isEmpty()) {
            throw new TransportPlanningException("Le service Dashdoc ne contient aucun trajet.");
        }
        Duration shift = Duration.ZERO;
        if (timesChanged) {
            if (previousScheduledDeparture == null || req.routeTime() == null) {
                throw new TransportPlanningException("Impossible de recalculer les horaires sans départ.");
            }
            shift = Duration.between(previousScheduledDeparture, req.routeTime());
            ZoneId zone = ZoneId.of("Europe/Paris");
            for (Route route : routes) {
                if (route.getDepartureStart() == null || route.getArrivalStart() == null) {
                    throw new TransportPlanningException("Impossible de recalculer un trajet sans horaires.");
                }
                LocalTime oldArrival = route.getArrivalStart().atZoneSameInstant(zone).toLocalTime();
                LocalTime newArrival = route.getArrivalStart().plus(shift).atZoneSameInstant(zone).toLocalTime();
                LocalTime oldDeparture = route.getDepartureStart().atZoneSameInstant(zone).toLocalTime();
                LocalTime newDeparture = route.getDepartureStart().plus(shift).atZoneSameInstant(zone).toLocalTime();
                long startDays = java.time.temporal.ChronoUnit.DAYS.between(
                    route.getDepartureStart().atZoneSameInstant(zone).toLocalDate(),
                    route.getDepartureStart().plus(shift).atZoneSameInstant(zone).toLocalDate());
                long endDays = java.time.temporal.ChronoUnit.DAYS.between(
                    route.getArrivalStart().atZoneSameInstant(zone).toLocalDate(),
                    route.getArrivalStart().plus(shift).atZoneSameInstant(zone).toLocalDate());
                if (startDays != endDays) {
                    throw new DashdocRecalculationRequiredException("Le changement d'horaires modifie le découpage du trajet.");
                }
                if (!oldDeparture.isBefore(LocalTime.of(5, 0)) && newDeparture.isBefore(LocalTime.of(5, 0))) {
                    throw new DashdocRecalculationRequiredException("Le changement d'horaires précède la reprise à 5 h.");
                }
                if (!oldArrival.isAfter(LocalTime.of(20, 0)) && newArrival.isAfter(LocalTime.of(20, 0))) {
                    throw new DashdocRecalculationRequiredException("Le changement d'horaires dépasse la coupure de 20 h.");
                }
            }
            OffsetDateTime deadline = req.serviceTiming() == null ? null : req.serviceTiming().arrivalEnd();
            if (deadline != null && routes.getLast().getArrivalStart().plus(shift).isAfter(deadline)) {
                throw new DashdocRecalculationRequiredException("Le changement d'horaires dépasse la fenêtre de livraison.");
            }
        }
        applyService(service, req);
        routes.getFirst().setOriginName(req.originName());
        routes.getFirst().setOriginAddress(req.originAddress());
        routes.getLast().setDestinationName(req.destinationName());
        routes.getLast().setDestinationAddress(req.destinationAddress());
        for (Route route : routes) {
            route.setDriverId(req.driverId());
            route.setTractorId(req.tractorId());
            route.setSemiTrailerId(req.semiTrailerId());
            if (timesChanged) {
                route.setDepartureStart(route.getDepartureStart().plus(shift));
                route.setArrivalStart(route.getArrivalStart().plus(shift));
            }
        }
        List<Event> events = eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(
            routes.stream().map(Route::getId).toList());
        for (Event event : events) {
            attachEvent(event, event.getRoute());
        }
        eventRepository.saveAll(events);
    }

    @Transactional
    public void delete(Long id) {
        if (!serviceRepository.existsById(id)) {
            throw new EntityNotFoundException("Service not found with id " + id);
        }

        // Les événements n'ont pas de sens sans le transport : ils sont supprimés avec lui
        eventRepository.deleteByServiceId(id);
        routeRepository.deleteByServiceId(id);
        serviceRepository.deleteById(id);
    }

    // Un événement suit le segment qui passe par son point d'intérêt ; sans point d'intérêt, celui du même jour, sinon le premier
    private void reassignEvents(List<Event> events, List<TransportRouteSegment> segments, List<Route> routes) {
        if (events.isEmpty()) {
            return;
        }

        Map<Long, Route> routeByEventId = new HashMap<>();
        for (int index = 0; index < segments.size(); index++) {
            List<Position> waypoints = segments.get(index).request().waypoints();
            if (waypoints == null) continue;
            for (Position waypoint : waypoints) {
                if (waypoint.getEventId() != null) {
                    routeByEventId.putIfAbsent(waypoint.getEventId(), routes.get(index));
                }
            }
        }

        for (Event event : events) {
            Route target = routeByEventId.get(event.getId());
            if (target == null) {
                target = routes.stream().filter(route -> sameDay(event, route.getDepartureStart())).findFirst().orElse(routes.getFirst());
            }
            event.setRoute(target);
            attachEvent(event, target);
        }
        eventRepository.saveAll(events);
    }

    private static boolean sameDay(Event event, OffsetDateTime departure) {
        return event.getEventDate() != null && departure != null
            && event.getEventDate().toLocalDate().equals(departure.toLocalDateTime().toLocalDate());
    }

    // Aligne la date et le véhicule de l'événement sur son segment (le véhicule du segment a pu changer)
    private void attachEvent(Event event, Route route) {
        if (route.getDepartureStart() != null) {
            event.setEventDate(route.getDepartureStart().toLocalDateTime());
        }
        if (event.getTractor() != null && !Objects.equals(event.getTractor().getId(), route.getTractorId())) {
            if (route.getTractorId() == null) {
                throw new TransportPlanningException("Le trajet n'a plus de tracteur alors qu'un événement y est rattaché.");
            }
            event.setTractor(tractorRepository.getReferenceById(route.getTractorId()));
        }
        if (event.getSemiTrailer() != null && !Objects.equals(event.getSemiTrailer().getId(), route.getSemiTrailerId())) {
            if (route.getSemiTrailerId() == null) {
                throw new TransportPlanningException("Le trajet n'a plus de semi-remorque alors qu'un événement y est rattaché. "
                    + "Supprimez cet événement ou conservez une semi-remorque.");
            }
            event.setSemiTrailer(semiTrailerRepository.getReferenceById(route.getSemiTrailerId()));
        }
    }

    private static List<Position> userWaypoints(List<Position> waypoints) {
        return waypoints == null ? new ArrayList<>()
            : new ArrayList<>(waypoints.stream().filter(waypoint -> waypoint.getEventId() == null).toList());
    }

    private void applyService(Service service, TransportRequest req) {
        service.setName(req.name());
        service.setCustomerId(req.customerId());
        service.setRevenue(req.revenue());
        if (req.externalId() != null) {
            service.setExternalId(req.externalId());
        }
        if (req.externalSource() != null) {
            service.setExternalSource(req.externalSource());
        }
        if (req.serviceTiming() != null) {
            var timing = req.serviceTiming();
            service.setLoadingDurationMinutes(timing.loadingDurationMinutes());
            service.setUnloadingDurationMinutes(timing.unloadingDurationMinutes());
            service.setDepartureStart(timing.departureStart());
            service.setDepartureEnd(timing.departureEnd());
            service.setArrivalStart(timing.arrivalStart());
            service.setArrivalEnd(timing.arrivalEnd());
        }
    }

    // Les coûts driver/vehicle/structure restent null pour l'instant
    private void applyRoute(Route route, TransportRouteSegment segment) {
        TransportRequest req = segment.request();
        RouteDto routeDto = segment.route();
        route.setDriverId(req.driverId());
        route.setTractorId(req.tractorId());
        route.setSemiTrailerId(req.semiTrailerId());

        applyRouteTimes(route, req, routeDto, segment.calculatedTimes());
        if (req.waypoints() != null) {
            route.setWaypoints(userWaypoints(req.waypoints()));
        }
        route.setEmptyTrip(req.emptyTrip());

        route.setOriginName(req.originName());
        route.setOriginAddress(req.originAddress());
        route.setOriginLat(req.originLat());
        route.setOriginLng(req.originLng());

        route.setDestinationName(req.destinationName());
        route.setDestinationAddress(req.destinationAddress());
        route.setDestinationLat(req.destinationLat());
        route.setDestinationLng(req.destinationLng());

        applyRouteDto(route, routeDto);
    }

    private static void applyRouteDto(Route route, RouteDto routeDto) {
        route.setDistanceMeters(routeDto.getDistanceMeters());
        route.setDurationSeconds(routeDto.getDuration());
        route.setPolyline(routeDto.getPolyline());
        if (routeDto.getType() != null) {
            route.setRouteType(routeDto.getType());
        }
        route.setFuelCost(routeDto.getCosts().getFuelCost());
        route.setTollCost(routeDto.getCosts().getTollCost());
    }

    private void applyRouteTimes(Route route, TransportRequest req, RouteDto routeDto, boolean calculatedTimes) {
        Service service = route.getService();
        if (!calculatedTimes && "DASHDOC".equalsIgnoreCase(service.getExternalSource())) {
            route.setDepartureStart(service.getDepartureStart());
            route.setArrivalStart(service.getArrivalStart());
            return;
        }

        if (req.routeTime() == null) {
            route.setDepartureStart(null);
            route.setArrivalStart(null);
            return;
        }

        if (req.timeMode() == RouteTimeMode.ARRIVAL) {
            route.setArrivalStart(req.routeTime());
            route.setDepartureStart(req.routeTime().minusSeconds(routeDto.getDuration()));
        } else {
            route.setDepartureStart(req.routeTime());
            route.setArrivalStart(req.routeTime().plusSeconds(routeDto.getDuration()));
        }
    }
}
