package com.optiroute.backend.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.EventRequest;
import com.optiroute.backend.dto.response.EventResponse;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.event.Event;
import com.optiroute.backend.entity.event.PointOfInterest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.PointOfInterestRepository;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.cost.CostParameterAssignmentType;

import jakarta.persistence.EntityNotFoundException;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final RouteRepository routeRepository;
    private final CostParameterRepository costParameterRepository;
    private final PointOfInterestRepository pointOfInterestRepository;
    private final TractorRepository tractorRepository;
    private final SemiTrailerRepository semiTrailerRepository;
    private final RouteOptimizationService routeOptimizationService;

    public EventService(EventRepository eventRepository, RouteRepository routeRepository, CostParameterRepository costParameterRepository,
        PointOfInterestRepository pointOfInterestRepository, TractorRepository tractorRepository, SemiTrailerRepository semiTrailerRepository,
        RouteOptimizationService routeOptimizationService) {
        this.eventRepository = eventRepository;
        this.routeRepository = routeRepository;
        this.costParameterRepository = costParameterRepository;
        this.pointOfInterestRepository = pointOfInterestRepository;
        this.tractorRepository = tractorRepository;
        this.semiTrailerRepository = semiTrailerRepository;
        this.routeOptimizationService = routeOptimizationService;
    }

    @Transactional
    public EventResponse create(EventRequest request) {
        return create(request, true);
    }

    @Transactional
    public EventResponse createForPlannedRoute(EventRequest request) {
        return create(request, false);
    }

    private EventResponse create(EventRequest request, boolean recalculate) {
        Event event = new Event();
        Route route = applyRequest(event, request);
        event.setEventDate(route.getDepartureStart() == null ? LocalDateTime.now() : route.getDepartureStart().toLocalDateTime());
        event.setDurationMinutes(request.durationMinutes() == null ? 0 : request.durationMinutes());

        Event saved = eventRepository.save(event);

        if (recalculate && event.getPointOfInterest() != null) {
            recalculateRoute(route);
        }

        return toResponse(saved);
    }

    @Transactional
    public EventResponse update(Long id, EventRequest request) {
        Event event = eventRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Event not found with id " + id));
        Route previousRoute = event.getRoute();
        boolean previouslyLocated = event.getPointOfInterest() != null;
        Route route = applyRequest(event, request);

        if (!previousRoute.getId().equals(route.getId())) {
            event.setEventDate(route.getDepartureStart() == null ? LocalDateTime.now() : route.getDepartureStart().toLocalDateTime());
        }

        event.setDurationMinutes(request.durationMinutes() == null ? 0 : request.durationMinutes());
        Event saved = eventRepository.save(event);
        eventRepository.flush();
        if (previouslyLocated) {
            recalculateRoute(previousRoute);
        }
        if (!previousRoute.getId().equals(route.getId())) {
            if (event.getPointOfInterest() != null) {
                recalculateRoute(route);
            }
        } else if (!previouslyLocated && event.getPointOfInterest() != null) {
            recalculateRoute(route);
        }

        return toResponse(saved);
    }

    private Route applyRequest(Event event, EventRequest request) {
        if ((request.tractorId() == null) == (request.semiTrailerId() == null)) {
            throw new IllegalArgumentException("Exactly one of tractor or semi-trailer must be provided");
        }

        Route route = request.routeId() == null
            ? routeRepository.findFirstByServiceId(request.serviceId()).orElseThrow(() -> new EntityNotFoundException("Route not found for service " + request.serviceId()))
            : routeRepository.findById(request.routeId()).filter(candidate -> candidate.getService().getId().equals(request.serviceId()))
                .orElseThrow(() -> new EntityNotFoundException("Route " + request.routeId() + " not found for service " + request.serviceId()));

        CostParameter costParameter = costParameterRepository.findById(request.costParameterId())
            .orElseThrow(() -> new EntityNotFoundException("Cost parameter not found with id " + request.costParameterId()));

        if (costParameter.getAssignmentType() != CostParameterAssignmentType.MANUAL) {
            throw new IllegalArgumentException("Cost parameter is not manually assignable");
        }

        PointOfInterest pointOfInterest = request.pointOfInterestId() == null ? null
            : pointOfInterestRepository.findById(request.pointOfInterestId())
                .orElseThrow(() -> new EntityNotFoundException("Point of interest not found with id " + request.pointOfInterestId()));

        Tractor tractor = null;
        SemiTrailer semiTrailer = null;

        if (request.tractorId() != null) {
            if (!request.tractorId().equals(route.getTractorId())) {
                throw new IllegalArgumentException("Tractor does not belong to this route");
            }
            tractor = tractorRepository.findById(request.tractorId()).orElseThrow(() -> new EntityNotFoundException("Tractor not found with id " + request.tractorId()));
        } else {
            if (!request.semiTrailerId().equals(route.getSemiTrailerId())) {
                throw new IllegalArgumentException("Semi-trailer does not belong to this route");
            }
            semiTrailer = semiTrailerRepository.findById(request.semiTrailerId())
                .orElseThrow(() -> new EntityNotFoundException("Semi-trailer not found with id " + request.semiTrailerId()));
        }

        event.setRoute(route);
        event.setCostParameter(costParameter);
        event.setPointOfInterest(pointOfInterest);
        event.setTractor(tractor);
        event.setSemiTrailer(semiTrailer);
        return route;
    }

    @Transactional
    public void delete(Long id) {
        Event event = eventRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Event not found with id " + id));
        Route route = event.getRoute();

        eventRepository.delete(event);
        eventRepository.flush();
        if (event.getPointOfInterest() != null) {
            recalculateRoute(route);
        }
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getByService(Long serviceId) {
        return getByService(serviceId,null);
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getByService(Long serviceId, Long routeId) {
        Route route = routeId == null ? routeRepository.findFirstByServiceId(serviceId).orElse(null)
            : routeRepository.findById(routeId).filter(candidate -> candidate.getService().getId().equals(serviceId))
                .orElseThrow(() -> new EntityNotFoundException("Route " + routeId + " not found for service " + serviceId));
        return route == null ? List.of() : eventRepository.findByRouteIdOrderByIdAsc(route.getId()).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getByTractor(Long tractorId) {
        return eventRepository.findByTractorIdOrderByEventDateDescIdDesc(tractorId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getBySemiTrailer(Long semiTrailerId) {
        return eventRepository.findBySemiTrailerIdOrderByEventDateDescIdDesc(semiTrailerId).stream().map(this::toResponse).toList();
    }

    private EventResponse toResponse(Event event) {
        PointOfInterest poi = event.getPointOfInterest();
        Tractor tractor = event.getTractor();
        SemiTrailer semiTrailer = event.getSemiTrailer();

        return new EventResponse(event.getId(), event.getRoute().getId(), event.getCostParameter().getId(), event.getCostParameter().getLabel(), poi == null ? null : poi.getId(),
            poi == null ? null : poi.getLabel(), tractor == null ? null : tractor.getId(), semiTrailer == null ? null : semiTrailer.getId(), poi == null ? null : poi.getLatitude(),
            poi == null ? null : poi.getLongitude(), event.getEventDate(), event.getDurationMinutes() == null ? 0 : event.getDurationMinutes());
    }

    // Recalcule l'itinéraire avec les points d'intérêt de tous les événements de la
    // route comme étapes
    private void recalculateRoute(Route route) {
        List<Position> waypoints = new ArrayList<>(route.getWaypoints() == null ? List.of() : route.getWaypoints());
        waypoints.addAll(eventRepository.findByRouteIdOrderByIdAsc(route.getId()).stream().map(Event::getPointOfInterest)
            .filter(poi -> poi != null && poi.getLatitude() != null && poi.getLongitude() != null)
            .map(poi -> new Position(poi.getLatitude().doubleValue(), poi.getLongitude().doubleValue())).toList());

        GpsModeType mode = route.getRouteType() == null ? GpsModeType.FASTEST : route.getRouteType();

        RouteRequest routeRequest = new RouteRequest();
        routeRequest.setOrigin(new Position(route.getOriginLat(), route.getOriginLng()));
        routeRequest.setDestination(new Position(route.getDestinationLat(), route.getDestinationLng()));
        routeRequest.setWaypoints(waypoints);
        routeRequest.setMode(mode);
        routeRequest.setRouteTime(route.getArrivalStart() != null ? route.getArrivalStart() : route.getDepartureStart());
        routeRequest.setTimeMode(route.getArrivalStart() != null ? RouteTimeMode.ARRIVAL : RouteTimeMode.DEPARTURE);
        routeRequest.setTractorId(route.getTractorId());
        routeRequest.setSemiTrailerId(route.getSemiTrailerId());
        routeRequest.setDriverId(route.getDriverId());
        routeRequest.setEmptyTrip(route.isEmptyTrip());

        List<RouteDto> routes = routeOptimizationService.calculateRoute(routeRequest,mode).getRoutes();

        RouteDto selected = routes.stream().findFirst().orElseThrow(() -> new IllegalStateException("No route available"));

        route.setDistanceMeters(selected.getDistanceMeters());
        route.setDurationSeconds(selected.getDuration());
        route.setPolyline(selected.getPolyline());
        route.setRouteType(selected.getType());
        route.setFuelCost(selected.getCosts().getFuelCost());
        route.setTollCost(selected.getCosts().getTollCost());

        if (!"DASHDOC".equalsIgnoreCase(route.getService().getExternalSource()) && route.getArrivalStart() != null) {
            route.setDepartureStart(route.getArrivalStart().minusSeconds(selected.getDuration()));
        } else if (!"DASHDOC".equalsIgnoreCase(route.getService().getExternalSource()) && route.getDepartureStart() != null) {
            route.setArrivalStart(route.getDepartureStart().plusSeconds(selected.getDuration()));
        }

        routeRepository.save(route);
    }
}
