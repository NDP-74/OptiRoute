package com.optiroute.backend.service.transport;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.ServiceInfoRequest;
import com.optiroute.backend.dto.request.transport.TransportFromRouteRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper;
import com.optiroute.backend.type.GpsModeType;

import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class TransportFacadeService {

    private final ServiceRouteService serviceRouteService;

    private final RouteRequestFactory routeRequestFactory;
    private final RouteOptimizationService routeOptimizationService;
    private final TransportRoutePlanner transportRoutePlanner;
    private final TransportCreationService transportCreationService;
    private final PlanningSettingsService planningSettings;

    // Les appels HERE (calcul et planification) sont faits hors transaction ; seule l'écriture du service
    // et de ses trajets est transactionnelle (ServiceRouteService), sans sauvegarde partielle en cas d'échec.
    public Service createTransport(TransportRequest request) {
        RouteRequest routeRequest = initialRouteRequest(request);
        RouteDto selectedRoute = calculateRoute(routeRequest);
        return serviceRouteService.create(request, transportRoutePlanner.plan(request, selectedRoute, routeRequest));
    }

    public Service synchronizeDashdoc(Service existing, List<DashdocTransportMapper.Segment> segments,
            Map<String, DashdocTransportMapper.SegmentTiming> previous) {
        return serviceRouteService.synchronizeDashdoc(existing, segments, previous, (request, mode) -> {
            RouteRequest routeRequest = initialRouteRequest(request);
            RouteDto selectedRoute = calculateRoute(routeRequest, mode);
            return transportRoutePlanner.plan(request, selectedRoute, routeRequest);
        });
    }

    public Service updateTransport(Long id, TransportRequest request) {
        if (serviceRouteService.hasSameEndpoints(id, request)) {
            return serviceRouteService.updateWithoutRouting(id, request);
        }
        RouteRequest routeRequest = initialRouteRequest(request);
        RouteDto selectedRoute = calculateRoute(routeRequest);
        return serviceRouteService.update(id, request, transportRoutePlanner.plan(request, selectedRoute, routeRequest));
    }

    private RouteRequest initialRouteRequest(TransportRequest request) {
        RouteRequest routeRequest = routeRequestFactory.fromTransport(request);
        routeRequest.setDriverId(request.driverId());
        if (!"DASHDOC".equalsIgnoreCase(request.externalSource()) && request.serviceTiming() != null
                && request.serviceTiming().departureStart() != null) {
            int loading = request.serviceTiming().loadingDurationMinutes() == null
                ? 0 : request.serviceTiming().loadingDurationMinutes();
            var departure = request.serviceTiming().departureStart().plusMinutes(loading);
            LocalTime localTime = departure.atZoneSameInstant(ZoneId.of("Europe/Paris")).toLocalTime();
            var settings = planningSettings.current();
            if (!localTime.isBefore(settings.dayStartTime()) && localTime.isBefore(settings.dayEndTime())) {
                routeRequest.setRouteTime(departure);
            }
        }
        return routeRequest;
    }

    private RouteDto calculateRoute(RouteRequest routeRequest) {
        RoutesResponse routeResponse = routeOptimizationService.calculateRoute(routeRequest, GpsModeType.FASTEST);
        return routeResponse.getRoutes().stream()
            .min((first, second) -> Long.compare(first.getDuration(), second.getDuration()))
            .orElseThrow(() -> new TransportPlanningException("Planning incompatible : aucun itinéraire disponible."));
    }

    private RouteDto calculateRoute(RouteRequest routeRequest, GpsModeType mode) {
        RoutesResponse routeResponse = routeOptimizationService.calculateRoute(routeRequest, mode);

        return routeResponse.getRoutes().stream()
            .filter(route -> route.getType() == mode)
            .findFirst()
            .orElseThrow(() -> new TransportPlanningException("Planning incompatible : aucun itinéraire disponible."));
    }

    public Service createFromRoute(TransportFromRouteRequest request) {
        if (request.deletedEventIds() != null && !request.deletedEventIds().isEmpty()) {
            throw new TransportPlanningException("La suppression d'événements est réservée à la modification.");
        }
        var segments = transportRoutePlanner.plan(request.transport(), request.selectedRoute());
        if (request.events() == null || request.events().isEmpty()) {
            return serviceRouteService.create(request.transport(), segments);
        }
        return transportCreationService.create(request.transport(), segments, request.events());
    }

    public Service updateFromRoute(Long id, TransportFromRouteRequest request) {
        boolean hasDraftEvents = request.events() != null && !request.events().isEmpty();
        if (!request.replan() && serviceRouteService.hasSameEndpoints(id, request.transport())) {
            if (hasDraftEvents) {
                return transportCreationService.update(id, request.transport(), null, request.events(), request.deletedEventIds());
            }
            if (request.deletedEventIds() != null && !request.deletedEventIds().isEmpty()) {
                return serviceRouteService.updateWithEventDeletions(id, request.transport(), null, request.deletedEventIds());
            }
            return serviceRouteService.updateWithoutRouting(id, request.transport());
        }
        if (hasDraftEvents) {
            return transportCreationService.update(id, request.transport(),
                transportRoutePlanner.plan(request.transport(), request.selectedRoute()), request.events(), request.deletedEventIds());
        }
        if (request.deletedEventIds() != null && !request.deletedEventIds().isEmpty()) {
            return serviceRouteService.updateWithEventDeletions(id, request.transport(),
                transportRoutePlanner.plan(request.transport(), request.selectedRoute()), request.deletedEventIds());
        }
        return serviceRouteService.update(id, request.transport(),
            transportRoutePlanner.plan(request.transport(), request.selectedRoute()));
    }

    @Transactional
    public void updateRoute(Long serviceId, Long routeId, RouteSegmentRequest request) {
        if (request.events() != null && !request.events().isEmpty()) {
            transportCreationService.updateRoute(serviceId, routeId, request);
        } else {
            serviceRouteService.updateRoute(serviceId, routeId, request);
        }
    }

    @Transactional
    public void updateServiceInfo(Long id, ServiceInfoRequest request) {
        serviceRouteService.updateInfo(id, request);
    }

    @Transactional
    public void deleteTransport(Long id) {
        serviceRouteService.delete(id);
    }
}
