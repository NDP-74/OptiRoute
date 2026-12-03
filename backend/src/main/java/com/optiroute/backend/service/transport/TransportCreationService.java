package com.optiroute.backend.service.transport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.EventRequest;
import com.optiroute.backend.dto.request.transport.PendingEventRequest;
import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.entity.event.PointOfInterest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.PointOfInterestRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.service.EventService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
class TransportCreationService {
    private final ServiceRouteService serviceRoutes;
    private final RouteRepository routes;
    private final PointOfInterestRepository points;
    private final EventService events;

    @Transactional
    public com.optiroute.backend.entity.transport.Service create(TransportRequest request,
            List<TransportRouteSegment> segments, List<PendingEventRequest> pending) {
        List<PendingEventRequest> drafts = pending == null ? List.of() : pending;
        Map<Long, Integer> segmentByEvent = validateDrafts(
            segments.stream().map(segment -> segment.request().waypoints()).toList(), drafts, false);
        var saved = serviceRoutes.create(request, segments);
        List<Route> savedRoutes = routes.findByServiceIdOrderByIdAsc(saved.getId());
        if (savedRoutes.size() != segments.size() || savedRoutes.isEmpty()) {
            throw new TransportPlanningException("Impossible de rattacher les événements aux trajets.");
        }
        saveDrafts(saved.getId(), savedRoutes, drafts, segmentByEvent);
        return saved;
    }

    @Transactional
    public com.optiroute.backend.entity.transport.Service update(Long serviceId, TransportRequest request,
            List<TransportRouteSegment> segments, List<PendingEventRequest> drafts, List<Long> deletedEventIds) {
        List<List<Position>> waypoints = segments == null
            ? List.of(request.waypoints() == null ? List.of() : request.waypoints())
            : segments.stream().map(segment -> segment.request().waypoints()).toList();
        Map<Long, Integer> segmentByEvent = validateDrafts(waypoints, drafts, true);
        if (segments == null && !segmentByEvent.isEmpty()) {
            throw new TransportPlanningException("Recalculez l'itinéraire avant d'ajouter un événement géolocalisé.");
        }
        var saved = serviceRoutes.updateWithEventDeletions(serviceId, request, segments, deletedEventIds);
        List<Route> savedRoutes = routes.findByServiceIdOrderByIdAsc(serviceId);
        if (savedRoutes.isEmpty() || (segments != null && savedRoutes.size() != segments.size())) {
            throw new TransportPlanningException("Impossible de rattacher les événements aux trajets.");
        }
        saveDrafts(serviceId, savedRoutes, drafts, segmentByEvent);
        return saved;
    }

    @Transactional
    public void updateRoute(Long serviceId, Long routeId, RouteSegmentRequest request) {
        List<PendingEventRequest> drafts = request.events();
        Map<Long, Integer> segmentByEvent = validateDrafts(
            List.of(request.waypoints() == null ? List.of() : request.waypoints()), drafts, true);
        if (!request.replaceRoute() && !segmentByEvent.isEmpty()) {
            throw new TransportPlanningException("Recalculez l'itinéraire avant d'ajouter un événement géolocalisé.");
        }
        Route route = serviceRoutes.updateRoute(serviceId, routeId, request);
        saveDrafts(serviceId, List.of(route), drafts, segmentByEvent);
    }

    private Map<Long, Integer> validateDrafts(List<List<Position>> segmentWaypoints,
            List<PendingEventRequest> drafts, boolean allowExistingEvents) {
        Map<Long, PendingEventRequest> byId = new HashMap<>();
        Map<Long, PointOfInterest> pointByEvent = new HashMap<>();
        for (PendingEventRequest event : drafts) {
            if (event.clientId() == null || event.clientId() >= 0 || byId.putIfAbsent(event.clientId(), event) != null) {
                throw new TransportPlanningException("Identifiant d'événement provisoire invalide ou dupliqué.");
            }
            if (event.pointOfInterestId() != null) {
                pointByEvent.put(event.clientId(), points.findById(event.pointOfInterestId())
                    .orElseThrow(() -> new TransportPlanningException("Point d'intérêt introuvable.")));
            }
        }
        Map<Long, Integer> segmentByEvent = new HashMap<>();
        for (int index = 0; index < segmentWaypoints.size(); index++) {
            List<Position> waypoints = segmentWaypoints.get(index);
            if (waypoints == null) continue;
            for (Position waypoint : waypoints) {
                if (waypoint.getEventId() == null) continue;
                if (allowExistingEvents && waypoint.getEventId() > 0) continue;
                PendingEventRequest event = byId.get(waypoint.getEventId());
                if (event == null || event.pointOfInterestId() == null
                        || segmentByEvent.putIfAbsent(event.clientId(), index) != null) {
                    throw new TransportPlanningException("Étape d'événement provisoire invalide ou dupliquée.");
                }
                PointOfInterest point = pointByEvent.get(event.clientId());
                if (point.getLatitude() == null || point.getLongitude() == null
                        || Double.compare(point.getLatitude().doubleValue(), waypoint.getLat()) != 0
                        || Double.compare(point.getLongitude().doubleValue(), waypoint.getLng()) != 0) {
                    throw new TransportPlanningException("Le lieu de l'événement a changé : recalculez l'itinéraire.");
                }
            }
        }
        for (PendingEventRequest event : drafts) {
            PointOfInterest point = pointByEvent.get(event.clientId());
            if (point != null && point.getLatitude() != null && point.getLongitude() != null
                    && !segmentByEvent.containsKey(event.clientId())) {
                throw new TransportPlanningException("Le lieu de l'événement est absent de l'itinéraire.");
            }
        }
        return segmentByEvent;
    }

    private void saveDrafts(Long serviceId, List<Route> savedRoutes, List<PendingEventRequest> drafts,
            Map<Long, Integer> segmentByEvent) {
        for (PendingEventRequest event : drafts) {
            Route route = savedRoutes.get(segmentByEvent.getOrDefault(event.clientId(), 0));
            events.createForPlannedRoute(new EventRequest(serviceId, route.getId(), event.costParameterId(),
                event.pointOfInterestId(), event.tractorId(), event.semiTrailerId(), event.durationMinutes()));
        }
    }
}
