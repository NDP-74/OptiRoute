package com.optiroute.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.request.EventRequest;
import com.optiroute.backend.dto.response.EventResponse;
import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.event.Event;
import com.optiroute.backend.entity.event.PointOfInterest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.PointOfInterestRepository;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.cost.CostParameterAssignmentType;

import jakarta.persistence.EntityNotFoundException;

class EventServiceTest {

    private final EventRepository eventRepository = mock(EventRepository.class);
    private final RouteRepository routeRepository = mock(RouteRepository.class);
    private final CostParameterRepository costParameterRepository = mock(CostParameterRepository.class);
    private final PointOfInterestRepository pointOfInterestRepository = mock(PointOfInterestRepository.class);
    private final TractorRepository tractorRepository = mock(TractorRepository.class);
    private final SemiTrailerRepository semiTrailerRepository = mock(SemiTrailerRepository.class);
    private final RouteOptimizationService optimizationService = mock(RouteOptimizationService.class);
    private final EventService service = new EventService(eventRepository, routeRepository, costParameterRepository, pointOfInterestRepository,
            tractorRepository, semiTrailerRepository, optimizationService);

    @Test
    void shouldUpdateEventAndRecalculateRouteWithItsNewPointOfInterest() {
        Route route = prepareRoute(List.of());
        Service transport = route.getService();
        transport.setId(7L);
        when(routeRepository.findById(10L)).thenReturn(Optional.of(route));

        CostParameter costParameter = new CostParameter();
        costParameter.setId(3L);
        costParameter.setLabel("Péage modifié");
        costParameter.setAssignmentType(CostParameterAssignmentType.MANUAL);
        when(costParameterRepository.findById(3L)).thenReturn(Optional.of(costParameter));

        PointOfInterest pointOfInterest = new PointOfInterest();
        pointOfInterest.setId(8L);
        pointOfInterest.setLabel("Nouvelle étape");
        pointOfInterest.setLatitude(BigDecimal.valueOf(47.5));
        pointOfInterest.setLongitude(BigDecimal.valueOf(1.5));
        when(pointOfInterestRepository.findById(8L)).thenReturn(Optional.of(pointOfInterest));

        Tractor tractor = new Tractor();
        tractor.setId(20L);
        when(tractorRepository.findById(20L)).thenReturn(Optional.of(tractor));

        Event event = Event.builder().id(1L).route(route).build();
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventRepository.findByRouteIdOrderByIdAsc(10L)).thenReturn(List.of(event));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        EventResponse response = service.update(1L, new EventRequest(7L, 10L, 3L, 8L, 20L, null, 15));
        RouteRequest request = capturedRequest();

        assertEquals("Péage modifié", response.costParameterLabel());
        assertEquals(8L, response.pointOfInterestId());
        assertEquals(15, response.durationMinutes());
        assertEquals(List.of(47.5), request.getWaypoints().stream().map(Position::getLat).toList());
        assertEquals(List.of(1.5), request.getWaypoints().stream().map(Position::getLng).toList());

        var order = inOrder(eventRepository, optimizationService, routeRepository);
        order.verify(eventRepository).save(event);
        order.verify(eventRepository).flush();
        order.verify(eventRepository).findByRouteIdOrderByIdAsc(10L);
        order.verify(optimizationService).calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST));
        order.verify(routeRepository).save(route);
    }

    @Test
    void shouldCreateAnEventOnAnAlreadyPlannedRouteWithoutRecalculating() {
        Route route = prepareRoute(List.of());
        route.getService().setId(7L);
        when(routeRepository.findById(10L)).thenReturn(Optional.of(route));
        CostParameter cost = new CostParameter();
        cost.setAssignmentType(CostParameterAssignmentType.MANUAL);
        when(costParameterRepository.findById(3L)).thenReturn(Optional.of(cost));
        PointOfInterest point = locatedEvent().getPointOfInterest();
        point.setId(8L);
        when(pointOfInterestRepository.findById(8L)).thenReturn(Optional.of(point));
        Tractor tractor = new Tractor();
        tractor.setId(20L);
        when(tractorRepository.findById(20L)).thenReturn(Optional.of(tractor));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.createForPlannedRoute(new EventRequest(7L, 10L, 3L, 8L, 20L, null, 15));

        verify(eventRepository).save(any(Event.class));
        verifyNoInteractions(optimizationService);
    }

    @Test
    void shouldPreserveUserWaypointsAndArrivalAnchorWhenRecalculating() {
        Route route = prepareRoute(List.of(locatedEvent()));
        route.setWaypoints(List.of(new Position(47.0, 3.0), new Position(46.0, 4.0)));
        OffsetDateTime arrival = route.getDepartureStart().plusHours(2);
        route.setArrivalStart(arrival);

        service.delete(1L);

        RouteRequest request = capturedRequest();
        assertEquals(List.of(47.0, 46.0, 48.0), request.getWaypoints().stream().map(Position::getLat).toList());
        assertEquals(2, route.getWaypoints().size());
        assertEquals(RouteTimeMode.ARRIVAL, request.getTimeMode());
        assertEquals(arrival, request.getRouteTime());
        assertEquals(arrival, route.getArrivalStart());
        assertEquals(arrival.minusSeconds(900), route.getDepartureStart());
    }

    @Test
    void shouldKeepUserWaypointsWhenLastEventIsDeleted() {
        Route route = prepareRoute(List.of());
        route.setWaypoints(List.of(new Position(47.0, 3.0)));

        service.delete(1L);

        assertEquals(1, capturedRequest().getWaypoints().size());
        assertEquals(47.0, capturedRequest().getWaypoints().getFirst().getLat());
    }

    @Test
    void shouldDeleteAndFlushBeforeRecalculatingWithRemainingWaypoints() {
        Route route = prepareRoute(List.of(locatedEvent()));

        service.delete(1L);

        var order = inOrder(eventRepository, optimizationService, routeRepository);
        order.verify(eventRepository).findById(1L);
        order.verify(eventRepository).delete(any(Event.class));
        order.verify(eventRepository).flush();
        order.verify(eventRepository).findByRouteIdOrderByIdAsc(10L);
        order.verify(optimizationService).calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST));
        order.verify(routeRepository).save(route);

        RouteRequest request = capturedRequest();
        assertEquals(1, request.getWaypoints().size());
        assertEquals(48.0, request.getWaypoints().getFirst().getLat());
        assertEquals(2.0, request.getWaypoints().getFirst().getLng());
        assertEquals(route.getDepartureStart(), request.getRouteTime());
        assertEquals(RouteTimeMode.DEPARTURE, request.getTimeMode());
        assertEquals(route.getTractorId(), request.getTractorId());
        assertEquals(12000L, route.getDistanceMeters());
        assertEquals(900L, route.getDurationSeconds());
        assertEquals("updated-polyline", route.getPolyline());
        assertEquals(new BigDecimal("12.50"), route.getFuelCost());
        assertEquals(new BigDecimal("3.00"), route.getTollCost());
        assertEquals(route.getDepartureStart().plusSeconds(900), route.getArrivalStart());
    }

    @Test
    void shouldRecalculateDirectRouteWhenLastEventIsDeleted() {
        prepareRoute(List.of());

        service.delete(1L);

        assertEquals(List.of(), capturedRequest().getWaypoints());
    }

    @Test
    void shouldIgnoreRemainingEventsWithoutCoordinates() {
        prepareRoute(List.of(new Event(), Event.builder().pointOfInterest(new PointOfInterest()).build()));

        service.delete(1L);

        assertEquals(List.of(), capturedRequest().getWaypoints());
    }

    @Test
    void shouldRejectUnknownEventWithoutDeletingOrRecalculating() {
        when(eventRepository.findById(1L)).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> service.delete(1L));

        verifyNoInteractions(optimizationService, routeRepository);
        verify(eventRepository).findById(1L);
        verifyNoMoreInteractions(eventRepository);
    }

    @Test
    void shouldDeleteEventWithoutLocationWithoutRecalculating() {
        Route route = prepareRoute(List.of());
        when(eventRepository.findById(1L)).thenReturn(Optional.of(Event.builder().id(1L).route(route).build()));

        service.delete(1L);

        verifyNoInteractions(optimizationService, routeRepository);
    }

    @Test
    void shouldUpdateEventWithoutOldOrNewLocationWithoutRecalculating() {
        Route route = prepareRoute(List.of());
        route.getService().setId(7L);
        when(routeRepository.findById(10L)).thenReturn(Optional.of(route));
        CostParameter cost = new CostParameter();
        cost.setAssignmentType(CostParameterAssignmentType.MANUAL);
        when(costParameterRepository.findById(3L)).thenReturn(Optional.of(cost));
        Tractor tractor = new Tractor();
        tractor.setId(20L);
        when(tractorRepository.findById(20L)).thenReturn(Optional.of(tractor));
        Event event = Event.builder().id(1L).route(route).build();
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.update(1L, new EventRequest(7L, 10L, 3L, null, 20L, null, 15));

        verifyNoInteractions(optimizationService);
    }

    @Test
    void shouldRecalculateWhenRemovingAnEventsLocation() {
        Route route = prepareRoute(List.of());
        route.getService().setId(7L);
        when(routeRepository.findById(10L)).thenReturn(Optional.of(route));
        CostParameter cost = new CostParameter();
        cost.setAssignmentType(CostParameterAssignmentType.MANUAL);
        when(costParameterRepository.findById(3L)).thenReturn(Optional.of(cost));
        Tractor tractor = new Tractor();
        tractor.setId(20L);
        when(tractorRepository.findById(20L)).thenReturn(Optional.of(tractor));
        Event event = locatedEvent();
        event.setRoute(route);
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.update(1L, new EventRequest(7L, 10L, 3L, null, 20L, null, 15));

        verify(optimizationService).calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST));
    }

    @Test
    void shouldOnlyRecalculatePreviousRouteWhenMovingAndRemovingLocation() {
        Route previous = prepareRoute(List.of());
        previous.getService().setId(7L);
        Route next = new Route();
        next.setId(11L);
        next.setService(previous.getService());
        next.setTractorId(20L);
        when(routeRepository.findById(11L)).thenReturn(Optional.of(next));
        CostParameter cost = new CostParameter();
        cost.setAssignmentType(CostParameterAssignmentType.MANUAL);
        when(costParameterRepository.findById(3L)).thenReturn(Optional.of(cost));
        Tractor tractor = new Tractor();
        tractor.setId(20L);
        when(tractorRepository.findById(20L)).thenReturn(Optional.of(tractor));
        Event event = locatedEvent();
        event.setRoute(previous);
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.update(1L, new EventRequest(7L, 11L, 3L, null, 20L, null, 15));

        verify(optimizationService).calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST));
        verify(eventRepository, never()).findByRouteIdOrderByIdAsc(11L);
    }

    @Test
    void shouldPropagateRecalculationFailureWithoutSavingRoute() {
        prepareRoute(List.of());
        when(optimizationService.calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST)))
                .thenThrow(new IllegalStateException("Routing unavailable"));

        assertThrows(IllegalStateException.class, () -> service.delete(1L));

        verifyNoInteractions(routeRepository);
    }

    @Test
    void shouldReturnEventsAssignedToTractor() {
        Event event = vehicleEvent();
        Tractor tractor = new Tractor();
        tractor.setId(20L);
        event.setTractor(tractor);
        when(eventRepository.findByTractorIdOrderByEventDateDescIdDesc(20L)).thenReturn(List.of(event));

        List<EventResponse> responses = service.getByTractor(20L);

        assertEquals(1, responses.size());
        assertEquals(5L, responses.get(0).id());
        assertEquals("Péage", responses.get(0).costParameterLabel());
        assertEquals(20L, responses.get(0).tractorId());
    }

    @Test
    void shouldReturnEventsAssignedToSemiTrailer() {
        Event event = vehicleEvent();
        SemiTrailer semiTrailer = new SemiTrailer();
        semiTrailer.setId(30L);
        event.setSemiTrailer(semiTrailer);
        when(eventRepository.findBySemiTrailerIdOrderByEventDateDescIdDesc(30L)).thenReturn(List.of(event));

        List<EventResponse> responses = service.getBySemiTrailer(30L);

        assertEquals(1, responses.size());
        assertEquals(30L, responses.get(0).semiTrailerId());
    }

    private Event vehicleEvent() {
        Route route = new Route();
        route.setId(10L);
        route.setService(new Service());
        CostParameter costParameter = new CostParameter();
        costParameter.setId(3L);
        costParameter.setLabel("Péage");
        return Event.builder().id(5L).route(route).costParameter(costParameter).build();
    }

    private Route prepareRoute(List<Event> remainingEvents) {
        Route route = new Route();
        route.setId(10L);
        route.setRouteType(GpsModeType.CHEAPEST);
        route.setService(new Service());
        route.setDepartureStart(OffsetDateTime.parse("2026-10-12T08:00:00+02:00"));
        route.setTractorId(20L);
        Event event = Event.builder().id(1L).route(route).pointOfInterest(locatedEvent().getPointOfInterest()).build();
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventRepository.findByRouteIdOrderByIdAsc(10L)).thenReturn(remainingEvents);

        RouteCostDetailsDto costs = new RouteCostDetailsDto();
        costs.setFuelCost(new BigDecimal("12.5"));
        costs.setTollCost(new BigDecimal("3.0"));
        RouteDto selected = new RouteDto();
        selected.setDistanceMeters(12000);
        selected.setDuration(900);
        selected.setPolyline("updated-polyline");
        selected.setType(GpsModeType.CHEAPEST);
        selected.setCosts(costs);
        RoutesResponse response = new RoutesResponse();
        response.setRoutes(List.of(selected));
        when(optimizationService.calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST))).thenReturn(response);
        return route;
    }

    private Event locatedEvent() {
        PointOfInterest poi = new PointOfInterest();
        poi.setLatitude(BigDecimal.valueOf(48));
        poi.setLongitude(BigDecimal.valueOf(2));
        return Event.builder().pointOfInterest(poi).build();
    }

    private RouteRequest capturedRequest() {
        ArgumentCaptor<RouteRequest> captor = ArgumentCaptor.forClass(RouteRequest.class);
        verify(optimizationService).calculateRoute(captor.capture(), eq(GpsModeType.CHEAPEST));
        return captor.getValue();
    }
}
