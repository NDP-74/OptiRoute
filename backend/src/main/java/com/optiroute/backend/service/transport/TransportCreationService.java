package com.optiroute.backend.service.transport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.EventRequest;
import com.optiroute.backend.dto.request.transport.PendingEventRequest;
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
        Map<Long, PendingEventRequest> byId = new HashMap<>();
        for (PendingEventRequest event : drafts) {
            if (event.clientId() == null || event.clientId() >= 0 || byId.putIfAbsent(event.clientId(), event) != null) {
                throw new TransportPlanningException("Identifiant d'événement provisoire invalide ou dupliqué.");
            }
        }
        Map<Long, Integer> segmentByEvent = new HashMap<>();
        for (int index = 0; index < segments.size(); index++) {
            List<Position> waypoints = segments.get(index).request().waypoints();
            if (waypoints == null) continue;
            for (Position waypoint : waypoints) {
                if (waypoint.getEventId() == null) continue;
                PendingEventRequest event = byId.get(waypoint.getEventId());
                if (event == null || event.pointOfInterestId() == null
                        || segmentByEvent.putIfAbsent(event.clientId(), index) != null) {
                    throw new TransportPlanningException("Étape d'événement provisoire invalide ou dupliquée.");
                }
                PointOfInterest point = points.findById(event.pointOfInterestId())
                    .orElseThrow(() -> new TransportPlanningException("Point d'intérêt introuvable."));
                if (point.getLatitude() == null || point.getLongitude() == null
                        || Double.compare(point.getLatitude().doubleValue(), waypoint.getLat()) != 0
                        || Double.compare(point.getLongitude().doubleValue(), waypoint.getLng()) != 0) {
                    throw new TransportPlanningException("Le lieu de l'événement a changé : recalculez l'itinéraire.");
                }
            }
        }
        for (PendingEventRequest event : drafts) {
            if (event.pointOfInterestId() != null && !segmentByEvent.containsKey(event.clientId())) {
                throw new TransportPlanningException("Le lieu de l'événement est absent de l'itinéraire.");
            }
        }
        var saved = serviceRoutes.create(request, segments);
        List<Route> savedRoutes = routes.findByServiceIdOrderByIdAsc(saved.getId());
        if (savedRoutes.size() != segments.size() || savedRoutes.isEmpty()) {
            throw new TransportPlanningException("Impossible de rattacher les événements aux trajets.");
        }
        for (PendingEventRequest event : drafts) {
            Route route = savedRoutes.get(segmentByEvent.getOrDefault(event.clientId(), 0));
            events.createForPlannedRoute(new EventRequest(saved.getId(), route.getId(), event.costParameterId(),
                event.pointOfInterestId(), event.tractorId(), event.semiTrailerId(), event.durationMinutes()));
        }
        return saved;
    }
}
