package com.optiroute.backend.service.transport;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.ServiceInfoRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.event.Event;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.service.dashdoc.DashdocConflictException;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper;
import com.optiroute.backend.service.transport.PlanningSettingsService.PlanningSettingsValues;
import com.optiroute.backend.dto.request.transport.ServiceTiming;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
@Slf4j
public class ServiceRouteService {

    private final ServiceRepository serviceRepository;
    private final RouteRepository routeRepository;
    private final EventRepository eventRepository;
    private final TractorRepository tractorRepository;
    private final SemiTrailerRepository semiTrailerRepository;
    private final PlanningSettingsService planningSettings;

    @Transactional
    public Service synchronizeDashdoc(Service existing, List<DashdocTransportMapper.Segment> segments, Map<String, DashdocTransportMapper.SegmentTiming> previous,
        BiFunction<TransportRequest, GpsModeType, List<TransportRouteSegment>> planner) {
        if (segments.isEmpty())
            throw new DashdocConflictException("Aucun segment Dashdoc à synchroniser.");
        List<Route> old = existing == null ? List.of() : routeRepository.findByServiceIdOrderByIdAsc(existing.getId());
        if (old.stream().anyMatch(route -> route.getSegmentUid() == null)) {
            throw new DashdocConflictException("Anciens trajets Dashdoc sans identifiant de segment : suppression préalable nécessaire.");
        }
        Map<String, List<Route>> bySegment = new HashMap<>();
        old.forEach(route -> bySegment.computeIfAbsent(route.getSegmentUid(),key -> new ArrayList<>()).add(route));
        List<String> incomingIds = segments.stream().map(DashdocTransportMapper.Segment::uid).toList();
        Service service = existing == null ? new Service() : existing;
        TransportRequest first = segments.getFirst().request();
        TransportRequest last = segments.getLast().request();
        ServiceTiming firstTiming = first.serviceTiming();
        ServiceTiming lastTiming = last.serviceTiming();
        ServiceTiming serviceTiming = new ServiceTiming(firstTiming.loadingDurationMinutes(), lastTiming.unloadingDurationMinutes(), firstTiming.departureStart(),
            firstTiming.departureEnd(), lastTiming.arrivalStart(), lastTiming.arrivalEnd());
        TransportRequest serviceRequest = copyDashdocRequest(first,service.getCustomerId(),serviceTiming,first.waypoints());
        BigDecimal previousRevenue = service.getRevenue();
        applyService(service,serviceRequest);
        if (existing != null && first.revenue() == null)
            service.setRevenue(previousRevenue);
        service = serviceRepository.save(service);
        for (DashdocTransportMapper.Segment segment : segments) {
            TransportRequest request = segment.request();
            List<Route> current = bySegment.getOrDefault(segment.uid(),List.of());
            boolean sameEndpoints = !current.isEmpty() && Double.compare(current.getFirst().getOriginLat(),request.originLat()) == 0
                && Double.compare(current.getFirst().getOriginLng(),request.originLng()) == 0 && Double.compare(current.getLast().getDestinationLat(),request.destinationLat()) == 0
                && Double.compare(current.getLast().getDestinationLng(),request.destinationLng()) == 0;
            if (sameEndpoints) {
                shiftDashdocSegment(current,segment,previous.get(segment.uid()),false);
            } else {
                List<Event> events = current.isEmpty() ? List.of() : eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(current.stream().map(Route::getId).toList());
                List<Position> waypoints = new ArrayList<>();
                current.forEach(route -> {
                    if (route.getWaypoints() != null)
                        waypoints.addAll(route.getWaypoints());
                });
                for (Event event : events) {
                    var point = event.getPointOfInterest();
                    if (point != null && point.getLatitude() != null && point.getLongitude() != null) {
                        Position position = new Position(point.getLatitude().doubleValue(), point.getLongitude().doubleValue());
                        position.setName(point.getLabel());
                        position.setAddress(point.getAddress());
                        position.setEventId(event.getId());
                        waypoints.add(position);
                    }
                }
                GpsModeType mode = current.isEmpty() || current.getFirst().getRouteType() == null ? GpsModeType.FASTEST : current.getFirst().getRouteType();
                if (current.stream().anyMatch(route -> route.getRouteType() != null && route.getRouteType() != mode)) {
                    throw new DashdocConflictException("Les portions du segment " + segment.uid() + " utilisent des modes GPS différents.");
                }
                boolean emptyTrip = !current.isEmpty() && current.getFirst().isEmptyTrip();
                if (current.stream().anyMatch(route -> route.isEmptyTrip() != emptyTrip)) {
                    throw new DashdocConflictException("Les portions du segment " + segment.uid() + " ont des états à vide différents.");
                }
                ServiceTiming planTiming = new ServiceTiming(0, request.serviceTiming().unloadingDurationMinutes(), null, null,
                    request.timeMode() == RouteTimeMode.ARRIVAL ? request.routeTime() : null, request.timeMode() == RouteTimeMode.ARRIVAL ? request.routeTime() : null);
                TransportRequest planRequest = copyDashdocRequest(request,service.getCustomerId(),planTiming,waypoints,emptyTrip);
                List<TransportRouteSegment> planned = planner.apply(planRequest,mode);
                if (planned.isEmpty())
                    throw new DashdocConflictException("Aucun trajet calculé pour le segment " + segment.uid());
                List<Route> saved = new ArrayList<>();
                for (int i = 0; i < planned.size(); i++) {
                    Route route = i < current.size() ? current.get(i) : new Route();
                    route.setService(service);
                    applyRoute(route,planned.get(i));
                    route.setSegmentUid(segment.uid());
                    saved.add(routeRepository.save(route));
                }
                reassignEvents(events,planned,saved);
                if (current.size() > planned.size())
                    routeRepository.deleteAll(current.subList(planned.size(),current.size()));
                shiftDashdocSegment(saved,segment,null,true);
            }
        }
        for (var entry : bySegment.entrySet()) {
            if (!incomingIds.contains(entry.getKey())) {
                List<Route> removed = entry.getValue();
                eventRepository.deleteAll(eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(removed.stream().map(Route::getId).toList()));
                routeRepository.deleteAll(removed);
            }
        }
        return service;
    }

    private void shiftDashdocSegment(List<Route> routes, DashdocTransportMapper.Segment segment, DashdocTransportMapper.SegmentTiming previous,
            boolean newlyPlanned) {
        TransportRequest request = segment.request();
        Route first = routes.getFirst();
        Route last = routes.getLast();
        if (first.getDepartureStart() == null || last.getArrivalStart() == null
            || routes.stream().anyMatch(route -> route.getDepartureStart() == null || route.getArrivalStart() == null)) {
            throw new DashdocConflictException("Horaires absents pour le segment " + segment.uid());
        }
        if (!newlyPlanned && previous == null) {
            throw new DashdocConflictException("Dernier webhook synchronisé introuvable pour le segment " + segment.uid());
        }
        boolean timeChanged = !newlyPlanned
            && (previous.reference() == null || previous.mode() != request.timeMode()
                || !previous.reference().isEqual(request.routeTime()) || !Objects.equals(previous.loadingStart(),segment.loadingStart())
                || !Objects.equals(first.getLoadingDuration(), request.serviceTiming().loadingDurationMinutes()));
        Duration shift = Duration.ZERO;
        if (timeChanged || (!newlyPlanned && request.timeMode() == RouteTimeMode.ARRIVAL && segment.loadingStart() != null)) {
            OffsetDateTime anchor = request.timeMode() == RouteTimeMode.ARRIVAL ? last.getArrivalStart() : first.getDepartureStart();
            shift = Duration.between(anchor,request.routeTime());
        }
        OffsetDateTime earliest = segment.loadingStart() == null ? null : segment.loadingStart().plusMinutes(request.serviceTiming().loadingDurationMinutes());
        OffsetDateTime shiftedStart = first.getDepartureStart().plus(shift);
        if (earliest != null && shiftedStart.isBefore(earliest)) {
            shift = shift.plus(Duration.between(shiftedStart,earliest));
        }
        for (int i = 0; i < routes.size(); i++) {
            Route route = routes.get(i);
            route.setSegmentUid(segment.uid());
            route.setLoadingDuration(i == 0 ? request.serviceTiming().loadingDurationMinutes() : Integer.valueOf(0));
            route.setUnloadingDuration(i == routes.size() - 1 ? request.serviceTiming().unloadingDurationMinutes() : Integer.valueOf(0));
            route.setDepartureStart(route.getDepartureStart().plus(shift));
            route.setArrivalStart(route.getArrivalStart().plus(shift));
            route.setDriverId(request.driverId());
            route.setTractorId(request.tractorId());
            route.setSemiTrailerId(request.semiTrailerId());
            if (i == 0) {
                route.setOriginName(request.originName());
                route.setOriginAddress(request.originAddress());
            }
            if (i == routes.size() - 1) {
                route.setDestinationName(request.destinationName());
                route.setDestinationAddress(request.destinationAddress());
            }
            routeRepository.save(route);
        }
        List<Event> events = eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(routes.stream().map(Route::getId).toList());
        events.forEach(event -> attachEvent(event,event.getRoute()));
        eventRepository.saveAll(events);
    }

    private static TransportRequest copyDashdocRequest(TransportRequest source, Long customerId, ServiceTiming timing, List<Position> waypoints) {
        return copyDashdocRequest(source,customerId,timing,waypoints,source.emptyTrip());
    }

    @Transactional
    public void shiftDashdocRoutes(List<Route> routes, Duration shift) {
        for (Route route : routes) {
            if (route.getDepartureStart() == null || route.getArrivalStart() == null) {
                throw new DashdocConflictException("Horaires absents pour le trajet " + route.getId());
            }
            route.setDepartureStart(route.getDepartureStart().plus(shift));
            route.setArrivalStart(route.getArrivalStart().plus(shift));
            routeRepository.save(route);
        }
        List<Event> events = eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(routes.stream().map(Route::getId).toList());
        events.forEach(event -> attachEvent(event, event.getRoute()));
        eventRepository.saveAll(events);
    }

    private static TransportRequest copyDashdocRequest(TransportRequest source, Long customerId, ServiceTiming timing, List<Position> waypoints, boolean emptyTrip) {
        return new TransportRequest(source.name(), source.driverId(), source.tractorId(), source.semiTrailerId(), customerId, emptyTrip, source.externalId(),
            source.externalSource(), source.routeTime(), source.timeMode(), source.originName(), source.originAddress(), source.originLat(), source.originLng(),
            source.destinationName(), source.destinationAddress(), source.destinationLat(), source.destinationLng(), source.revenue(), timing, waypoints);
    }

    @Transactional
    public Service create(TransportRequest req, RoutesResponse response) {
        RouteDto fastestRoute = response.getRoutes().stream().min((route1, route2) -> Long.compare(route1.getDuration(),route2.getDuration()))
            .orElseThrow(() -> new IllegalArgumentException("No route available"));

        return create(req,fastestRoute);
    }

    @Transactional
    public Service create(TransportRequest req, RouteDto routeDto) {
        return create(req,List.of(new TransportRouteSegment(req, routeDto, false)));
    }

    @Transactional
    public Service create(TransportRequest req, List<TransportRouteSegment> segments) {
        Service service = new Service();
        applyService(service,req);
        service = serviceRepository.save(service);

        for (int i = 0; i < segments.size(); i++) {
            TransportRouteSegment segment = segments.get(i);
            Route route = new Route();
            route.setService(service);
            applyRoute(route,segment);
            applyDurations(route, req.serviceTiming(), i, segments.size());
            routeRepository.save(route);
        }

        return service;
    }

    @Transactional
    public Service update(Long id, TransportRequest req, RouteDto routeDto) {
        return update(id,req,List.of(new TransportRouteSegment(req, routeDto, false)));
    }

    // Replanification complète du service : les segments sont recalculés et les
    // événements rattachés au nouveau segment correspondant
    @Transactional
    public Service update(Long id, TransportRequest req, List<TransportRouteSegment> segments) {
        Service service = serviceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        List<Route> existingRoutes = routeRepository.findByServiceIdOrderByIdAsc(id);
        List<Event> events = existingRoutes.isEmpty() ? List.of() : eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(existingRoutes.stream().map(Route::getId).toList());

        applyService(service,req);
        service = serviceRepository.save(service);

        List<Route> plannedRoutes = new ArrayList<>();
        for (int index = 0; index < segments.size(); index++) {
            Route route = index < existingRoutes.size() ? existingRoutes.get(index) : new Route();
            route.setService(service);
            applyRoute(route,segments.get(index));
            applyDurations(route, req.serviceTiming(), index, segments.size());
            plannedRoutes.add(routeRepository.save(route));
        }
        reassignEvents(events,segments,plannedRoutes);
        if (existingRoutes.size() > segments.size()) {
            routeRepository.deleteAll(existingRoutes.subList(segments.size(),existingRoutes.size()));
        }

        return service;
    }

    @Transactional
    public Service updateWithEventDeletions(Long id, TransportRequest req, List<TransportRouteSegment> segments, List<Long> deletedEventIds) {
        if (deletedEventIds != null && req.waypoints() != null
            && req.waypoints().stream().anyMatch(point -> point.getEventId() != null && deletedEventIds.contains(point.getEventId()))) {
            throw new TransportPlanningException("Un événement supprimé figure encore dans l'itinéraire.");
        }
        deletePendingEvents(id,null,deletedEventIds,segments != null);
        return segments == null ? updateWithoutRouting(id,req) : update(id,req,segments);
    }

    // Modification isolée d'un segment : les autres segments du service ne sont pas
    // modifiés
    @Transactional
    public Route updateRoute(Long serviceId, Long routeId, RouteSegmentRequest req) {
        Route route = routeRepository.findById(routeId).filter(candidate -> candidate.getService().getId().equals(serviceId))
            .orElseThrow(() -> new EntityNotFoundException("Route " + routeId + " not found for service " + serviceId));
        boolean durationsChanged = !Objects.equals(route.getLoadingDuration(), req.loadingDuration())
            || !Objects.equals(route.getUnloadingDuration(), req.unloadingDuration());
        RouteDto routeDto = req.selectedRoute();
        boolean endpointsChanged = Double.compare(route.getOriginLat(),req.originLat()) != 0 || Double.compare(route.getOriginLng(),req.originLng()) != 0
            || Double.compare(route.getDestinationLat(),req.destinationLat()) != 0 || Double.compare(route.getDestinationLng(),req.destinationLng()) != 0;
        deletePendingEvents(serviceId,routeId,req.deletedEventIds(),endpointsChanged || req.replaceRoute());

        route.setDriverId(req.driverId());
        route.setTractorId(req.tractorId());
        route.setSemiTrailerId(req.semiTrailerId());
        route.setEmptyTrip(req.emptyTrip());
        route.setLoadingDuration(req.loadingDuration());
        route.setUnloadingDuration(req.unloadingDuration());
        route.setWaypoints(userWaypoints(req.waypoints()));

        route.setOriginName(req.originName());
        route.setOriginAddress(req.originAddress());
        route.setOriginLat(req.originLat());
        route.setOriginLng(req.originLng());

        route.setDestinationName(req.destinationName());
        route.setDestinationAddress(req.destinationAddress());
        route.setDestinationLat(req.destinationLat());
        route.setDestinationLng(req.destinationLng());

        if (endpointsChanged || req.replaceRoute()) {
            applyRouteDto(route,routeDto);
        }
        long duration = endpointsChanged || req.replaceRoute() ? routeDto.getDuration() : route.getDurationSeconds();
        if (req.timeMode() == RouteTimeMode.ARRIVAL) {
            route.setArrivalStart(req.routeTime());
            route.setDepartureStart(req.routeTime().minusSeconds(duration));
        } else {
            route.setDepartureStart(req.routeTime());
            route.setArrivalStart(req.routeTime().plusSeconds(duration));
        }
        route = routeRepository.save(route);

        List<Event> events = eventRepository.findByRouteIdOrderByIdAsc(route.getId());
        for (Event event : events) {
            attachEvent(event,route);
        }
        eventRepository.saveAll(events);
        if (durationsChanged && routeRepository.requestEmptyTripRefresh() != 1) {
            throw new IllegalStateException("État des liaisons à vide absent.");
        }

        return route;
    }

    private void deletePendingEvents(Long serviceId, Long routeId, List<Long> ids, boolean routeReplaced) {
        if (ids == null || ids.isEmpty())
            return;
        if (new java.util.HashSet<>(ids).size() != ids.size()) {
            throw new TransportPlanningException("Identifiants d'événements dupliqués.");
        }
        List<Event> events = eventRepository.findAllById(ids);
        if (events.size() != ids.size() || events.stream()
            .anyMatch(event -> !Objects.equals(event.getRoute().getService().getId(),serviceId) || (routeId != null && !Objects.equals(event.getRoute().getId(),routeId)))) {
            throw new TransportPlanningException("Un événement à supprimer n'appartient pas au trajet ou service.");
        }
        if (!routeReplaced && events.stream()
            .anyMatch(event -> event.getPointOfInterest() != null && event.getPointOfInterest().getLatitude() != null && event.getPointOfInterest().getLongitude() != null)) {
            throw new TransportPlanningException("Recalculez l'itinéraire avant de supprimer cet événement.");
        }
        eventRepository.deleteAll(events);
        eventRepository.flush();
    }

    // Mise à jour des informations du service sans toucher aux itinéraires ni aux
    // horaires
    @Transactional
    public Service updateInfo(Long id, ServiceInfoRequest req) {
        Service service = serviceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        if (req.name() != null && !req.name().isBlank()) {
            service.setName(req.name());
        }
        service.setCustomerId(req.customerId());
        service.setRevenue(req.revenue());
        return serviceRepository.save(service);
    }

    @Transactional(readOnly = true)
    public boolean hasSameEndpoints(Long id, TransportRequest req) {
        List<Route> routes = routeRepository.findByServiceIdOrderByIdAsc(id);
        if (routes.isEmpty()) {
            throw new TransportPlanningException("Le service ne contient aucun trajet.");
        }
        Route first = routes.getFirst();
        Route last = routes.getLast();
        return Double.compare(first.getOriginLat(),req.originLat()) == 0 && Double.compare(first.getOriginLng(),req.originLng()) == 0
            && Double.compare(last.getDestinationLat(),req.destinationLat()) == 0 && Double.compare(last.getDestinationLng(),req.destinationLng()) == 0;
    }

    @Transactional
    public Service updateWithoutRouting(Long id, TransportRequest req) {
        List<Route> routes = routeRepository.findByServiceIdOrderByIdAsc(id);
        if (routes.isEmpty()) {
            throw new TransportPlanningException("Le service ne contient aucun trajet.");
        }
        OffsetDateTime previousTime = req.timeMode() == RouteTimeMode.ARRIVAL ? routes.getLast().getArrivalStart() : routes.getFirst().getDepartureStart();
        return updateWithoutRouting(id,req,req.routeTime() != null,previousTime);
    }

    @Transactional
    public void updateDashdocWithoutRouting(Long id, TransportRequest req, boolean timesChanged, OffsetDateTime previousScheduledDeparture) {
        updateWithoutRouting(id,req,timesChanged,previousScheduledDeparture);
    }

    private Service updateWithoutRouting(Long id, TransportRequest req, boolean timesChanged, OffsetDateTime previousTime) {
        Service service = serviceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Service not found with id " + id));
        List<Route> routes = routeRepository.findByServiceIdOrderByIdAsc(id);
        if (routes.isEmpty()) {
            throw new TransportPlanningException("Le service ne contient aucun trajet.");
        }
        Route first = routes.getFirst();
        boolean driverChanged = !Objects.equals(first.getDriverId(),req.driverId());
        boolean tractorChanged = !Objects.equals(first.getTractorId(),req.tractorId());
        boolean trailerChanged = !Objects.equals(first.getSemiTrailerId(),req.semiTrailerId());
        boolean emptyTripChanged = first.isEmptyTrip() != req.emptyTrip();
        if (req.waypoints() != null) {
            List<Position> requested = userWaypoints(req.waypoints());
            if (routes.size() == 1) {
                first.setWaypoints(requested);
            } else {
                List<Position> existing = routes.stream().flatMap(route -> route.getWaypoints() == null ? java.util.stream.Stream.empty() : route.getWaypoints().stream()).toList();
                if (requested.size() != existing.size()
                    || java.util.stream.IntStream.range(0,requested.size()).anyMatch(index -> Double.compare(requested.get(index).getLat(),existing.get(index).getLat()) != 0
                        || Double.compare(requested.get(index).getLng(),existing.get(index).getLng()) != 0)) {
                    throw new TransportPlanningException("Modifiez les étapes de chaque trajet séparément.");
                }
            }
        }
        Duration shift = Duration.ZERO;
        if (timesChanged) {
            if (previousTime == null || req.routeTime() == null) {
                throw new TransportPlanningException("Impossible de recalculer les horaires sans départ.");
            }
            shift = Duration.between(previousTime,req.routeTime());
            for (Route route : routes) {
                if (route.getDepartureStart() == null || route.getArrivalStart() == null) {
                    throw new TransportPlanningException("Impossible de recalculer un trajet sans horaires.");
                }
            }
            ZoneId zone = ZoneId.of("Europe/Paris");
            PlanningSettingsValues settings = planningSettings.current();
            Duration timeShift = shift;
            boolean crossesCutoff = routes.stream().anyMatch(route -> {
                var oldStart = route.getDepartureStart().atZoneSameInstant(zone);
                var newStart = route.getDepartureStart().plus(timeShift).atZoneSameInstant(zone);
                var oldEnd = route.getArrivalStart().atZoneSameInstant(zone);
                var newEnd = route.getArrivalStart().plus(timeShift).atZoneSameInstant(zone);
                return (!oldStart.toLocalTime().isBefore(settings.dayStartTime()) && newStart.toLocalTime().isBefore(settings.dayStartTime()))
                    || (!oldEnd.toLocalTime().isAfter(settings.dayEndTime()) && newEnd.toLocalTime().isAfter(settings.dayEndTime())) || (java.time.temporal.ChronoUnit.DAYS
                        .between(oldStart.toLocalDate(),newStart.toLocalDate()) != java.time.temporal.ChronoUnit.DAYS.between(oldEnd.toLocalDate(),newEnd.toLocalDate()));
            });
            OffsetDateTime deadline = req.serviceTiming() == null ? null : req.serviceTiming().arrivalEnd();
            if (crossesCutoff || (deadline != null && routes.getLast().getArrivalStart().plus(shift).isAfter(deadline))) {
                log.warn("Le décalage du service {} conserve les trajets mais peut dépasser une coupure ou une fenêtre de livraison.",id);
            }
        }
        applyService(service,req);
        if (req.serviceTiming() != null) {
            boolean durationsChanged = !Objects.equals(routes.getFirst().getLoadingDuration(), req.serviceTiming().loadingDurationMinutes())
                || !Objects.equals(routes.getLast().getUnloadingDuration(), req.serviceTiming().unloadingDurationMinutes());
            routes.getFirst().setLoadingDuration(req.serviceTiming().loadingDurationMinutes());
            routes.getLast().setUnloadingDuration(req.serviceTiming().unloadingDurationMinutes());
            if (durationsChanged && routeRepository.requestEmptyTripRefresh() != 1) {
                throw new IllegalStateException("État des liaisons à vide absent.");
            }
        }
        routes.getFirst().setOriginName(req.originName());
        routes.getFirst().setOriginAddress(req.originAddress());
        routes.getLast().setDestinationName(req.destinationName());
        routes.getLast().setDestinationAddress(req.destinationAddress());
        for (Route route : routes) {
            if (driverChanged)
                route.setDriverId(req.driverId());
            if (tractorChanged)
                route.setTractorId(req.tractorId());
            if (trailerChanged)
                route.setSemiTrailerId(req.semiTrailerId());
            if (emptyTripChanged)
                route.setEmptyTrip(req.emptyTrip());
            if (timesChanged) {
                route.setDepartureStart(route.getDepartureStart().plus(shift));
                route.setArrivalStart(route.getArrivalStart().plus(shift));
            }
        }
        List<Event> events = eventRepository.findByRouteIdInOrderByRouteIdAscIdAsc(routes.stream().map(Route::getId).toList());
        for (Event event : events) {
            attachEvent(event,event.getRoute());
        }
        eventRepository.saveAll(events);
        return service;
    }

    @Transactional
    public void delete(Long id) {
        if (!serviceRepository.existsById(id)) {
            throw new EntityNotFoundException("Service not found with id " + id);
        }

        // Les événements n'ont pas de sens sans le transport : ils sont supprimés avec
        // lui
        eventRepository.deleteByServiceId(id);
        routeRepository.deleteByServiceId(id);
        serviceRepository.deleteById(id);
    }

    // Un événement suit le segment qui passe par son point d'intérêt ; sans point
    // d'intérêt, celui du même jour, sinon le premier
    private void reassignEvents(List<Event> events, List<TransportRouteSegment> segments, List<Route> routes) {
        if (events.isEmpty()) {
            return;
        }

        Map<Long, Route> routeByEventId = new HashMap<>();
        for (int index = 0; index < segments.size(); index++) {
            List<Position> waypoints = segments.get(index).request().waypoints();
            if (waypoints == null)
                continue;
            for (Position waypoint : waypoints) {
                if (waypoint.getEventId() != null) {
                    routeByEventId.putIfAbsent(waypoint.getEventId(),routes.get(index));
                }
            }
        }

        for (Event event : events) {
            Route target = routeByEventId.get(event.getId());
            if (target == null) {
                target = routes.stream().filter(route -> sameDay(event,route.getDepartureStart())).findFirst().orElse(routes.getFirst());
            }
            event.setRoute(target);
            attachEvent(event,target);
        }
        eventRepository.saveAll(events);
    }

    private static boolean sameDay(Event event, OffsetDateTime departure) {
        return event.getEventDate() != null && departure != null && event.getEventDate().toLocalDate().equals(departure.toLocalDateTime().toLocalDate());
    }

    // Aligne la date et le véhicule de l'événement sur son segment (le véhicule du
    // segment a pu changer)
    private void attachEvent(Event event, Route route) {
        if (route.getDepartureStart() != null) {
            event.setEventDate(route.getDepartureStart().toLocalDateTime());
        }
        if (event.getTractor() != null && !Objects.equals(event.getTractor().getId(),route.getTractorId())) {
            if (route.getTractorId() == null) {
                throw new TransportPlanningException("Le trajet n'a plus de tracteur alors qu'un événement y est rattaché.");
            }
            event.setTractor(tractorRepository.getReferenceById(route.getTractorId()));
        }
        if (event.getSemiTrailer() != null && !Objects.equals(event.getSemiTrailer().getId(),route.getSemiTrailerId())) {
            if (route.getSemiTrailerId() == null) {
                throw new TransportPlanningException(
                    "Le trajet n'a plus de semi-remorque alors qu'un événement y est rattaché. " + "Supprimez cet événement ou conservez une semi-remorque.");
            }
            event.setSemiTrailer(semiTrailerRepository.getReferenceById(route.getSemiTrailerId()));
        }
    }

    private static List<Position> userWaypoints(List<Position> waypoints) {
        return waypoints == null ? new ArrayList<>() : new ArrayList<>(waypoints.stream().filter(waypoint -> waypoint.getEventId() == null).toList());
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
            service.setDepartureStart(timing.departureStart());
            service.setDepartureEnd(timing.departureEnd());
            service.setArrivalStart(timing.arrivalStart());
            service.setArrivalEnd(timing.arrivalEnd());
        }
    }

    private static void applyDurations(Route route, ServiceTiming timing, int index, int count) {
        if (timing != null) {
            route.setLoadingDuration(index == 0 ? timing.loadingDurationMinutes() : Integer.valueOf(0));
            route.setUnloadingDuration(index == count - 1 ? timing.unloadingDurationMinutes() : Integer.valueOf(0));
        }
    }

    // Les coûts driver/vehicle/structure restent null pour l'instant
    private void applyRoute(Route route, TransportRouteSegment segment) {
        TransportRequest req = segment.request();
        RouteDto routeDto = segment.route();
        route.setDriverId(req.driverId());
        route.setTractorId(req.tractorId());
        route.setSemiTrailerId(req.semiTrailerId());

        applyRouteTimes(route,req,routeDto,segment.calculatedTimes());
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

        applyRouteDto(route,routeDto);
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
