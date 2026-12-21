package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportFromRouteRequest;
import com.optiroute.backend.dto.request.transport.PendingEventRequest;
import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.model.RouteTimeline;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.service.driver.DriverService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.driver.DriverType;

class TransportFacadeServiceTest {

    @Test
    void dashdocRecalculationRequestsOnlyTheSavedEconomicMode() {
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        ServiceRouteService services = mock(ServiceRouteService.class);
        TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
        TransportFacadeService facade = new TransportFacadeService(services, new RouteRequestFactory(), routing, planner,
            mock(TransportCreationService.class), PlanningSettingsTestSupport.defaultSettings());
        OffsetDateTime arrival = OffsetDateTime.parse("2026-12-08T12:00:00+01:00");
        TransportRequest request = new TransportRequest("Mission", 7L, 2L, null, null, true, "uid", "DASHDOC",
            arrival, RouteTimeMode.ARRIVAL, "Origine", null, 48, 2, "Livraison", null, 46, 4,
            null, new ServiceTiming(0, 45, null, null, arrival, arrival), List.of());
        var segment = new DashdocTransportMapper.Segment("segment", 0, request, null);
        RouteDto economic = route(3600);
        economic.setType(GpsModeType.CHEAPEST);
        RoutesResponse response = new RoutesResponse();
        response.setRoutes(List.of(economic));
        when(routing.calculateRoute(any(), eq(GpsModeType.CHEAPEST))).thenReturn(response);
        when(services.synchronizeDashdoc(any(), anyList(), anyMap(), any())).thenAnswer(invocation -> {
            java.util.function.BiFunction<TransportRequest, GpsModeType, List<TransportRouteSegment>> calculate =
                invocation.getArgument(3);
            calculate.apply(request, GpsModeType.CHEAPEST);
            return invocation.getArgument(0);
        });

        facade.synchronizeDashdoc(new Service(), List.of(segment), java.util.Map.of());

        verify(routing).calculateRoute(any(), eq(GpsModeType.CHEAPEST));
        verify(routing, never()).calculateRoute(any(), eq(GpsModeType.FASTEST));
        verify(planner).plan(eq(request), eq(economic), any(RouteRequest.class));
    }

    @ParameterizedTest
    @CsvSource({"DASHDOC,0", "MANUAL,45"})
    void automaticSingleDayCreationUsesOneFastestRequest(String source, int loadingMinutes) {
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        RoutesResponse response = new RoutesResponse();
        RouteDto fastest = route(3600);
        fastest.setType(GpsModeType.FASTEST);
        response.setRoutes(List.of(fastest));
        when(routing.calculateRoute(any(), eq(GpsModeType.FASTEST))).thenReturn(response);
        ServiceRouteService services = mock(ServiceRouteService.class);
        RouteRequestFactory factory = new RouteRequestFactory();
        TransportFacadeService facade = new TransportFacadeService(services, factory, routing,
            new TransportRoutePlanner(mock(DriverService.class), factory, routing,
                PlanningSettingsTestSupport.defaultSettings()), mock(TransportCreationService.class),
            PlanningSettingsTestSupport.defaultSettings());
        OffsetDateTime departure = OffsetDateTime.parse("2026-10-29T08:00:00+01:00");
        TransportRequest request = new TransportRequest("Mission", null, null, null, null, false, "uid", source,
            departure, RouteTimeMode.DEPARTURE, "Origine", null, 48, 2, "Livraison", null, 46, 4,
            null, new ServiceTiming(loadingMinutes, null, departure, null, null, null), List.of());

        facade.createTransport(request);

        var calculation = ArgumentCaptor.forClass(RouteRequest.class);
        verify(routing, times(1)).calculateRoute(calculation.capture(), eq(GpsModeType.FASTEST));
        assertEquals(departure.plusMinutes(loadingMinutes), calculation.getValue().getRouteTime());
        verifyNoMoreInteractions(routing);
        verify(services).create(eq(request), anyList());
    }

    @Test
    void unchangedEndpointsUpdateWithoutPlanningOrRouting() {
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        ServiceRouteService services = mock(ServiceRouteService.class);
        TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
        TransportFacadeService facade = new TransportFacadeService(services, new RouteRequestFactory(), routing, planner,
            mock(TransportCreationService.class), PlanningSettingsTestSupport.defaultSettings());
        TransportRequest request = new TransportRequest("Mission", 7L, null, null, null, false, null, "MANUAL",
            OffsetDateTime.parse("2026-10-29T09:00:00+01:00"), RouteTimeMode.DEPARTURE,
            "Origine", null, 48, 2, "Livraison", null, 46, 4, null, null, List.of());
        when(services.hasSameEndpoints(1L, request)).thenReturn(true);

        facade.updateTransport(1L, request);
        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, route(3600)));

        verify(services, times(2)).updateWithoutRouting(1L, request);
        verifyNoInteractions(routing, planner);
    }

    @Test
    void explicitReplanningPersistsTheNewRouteEvenWithUnchangedEndpoints() {
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        ServiceRouteService services = mock(ServiceRouteService.class);
        TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
        TransportFacadeService facade = new TransportFacadeService(services, new RouteRequestFactory(), routing, planner,
            mock(TransportCreationService.class), PlanningSettingsTestSupport.defaultSettings());
        TransportRequest request = new TransportRequest("Mission", 7L, null, null, null, true, null, "MANUAL",
            OffsetDateTime.parse("2026-10-29T09:00:00+01:00"), RouteTimeMode.DEPARTURE,
            "Origine", null, 48, 2, "Livraison", null, 46, 4, null, null, List.of());
        RouteDto selectedRoute = route(3600);
        var segments = List.of(new TransportRouteSegment(request, selectedRoute, false));
        when(planner.plan(request, selectedRoute)).thenReturn(segments);

        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, selectedRoute, null, true, null));

        verify(services).update(1L, request, segments);
        verify(services, never()).updateWithoutRouting(anyLong(), any());
        verifyNoInteractions(routing);
    }

    @Test
    void replanningFlagDefaultsToFalseForExistingApiClients() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String oldRequest = "{\"transport\":{},\"selectedRoute\":{}}";
        String replanningRequest = "{\"transport\":{},\"selectedRoute\":{},\"replan\":true}";

        assertFalse(mapper.readValue(oldRequest, TransportFromRouteRequest.class).replan());
        assertTrue(mapper.readValue(replanningRequest, TransportFromRouteRequest.class).replan());
    }

    @Test
    void updateRoutesEventDeletionsThroughTheTransactionalService() {
        ServiceRouteService services = mock(ServiceRouteService.class);
        TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
        TransportFacadeService facade = new TransportFacadeService(services, new RouteRequestFactory(),
            mock(RouteOptimizationService.class), planner, mock(TransportCreationService.class),
            PlanningSettingsTestSupport.defaultSettings());
        TransportRequest request = new TransportRequest("Mission", 7L, null, null, null, false, null, "MANUAL",
            OffsetDateTime.parse("2026-10-29T09:00:00+01:00"), RouteTimeMode.DEPARTURE,
            "Origine", null, 48, 2, "Livraison", null, 46, 4, null, null, List.of());
        RouteDto selected = route(3600);
        when(services.hasSameEndpoints(1L, request)).thenReturn(true);

        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, selected, null, false, List.of(101L)));
        verify(services).updateWithEventDeletions(1L, request, null, List.of(101L));
        verifyNoInteractions(planner);

        var segments = List.of(new TransportRouteSegment(request, selected, false));
        when(planner.plan(request, selected)).thenReturn(segments);
        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, selected, null, true, List.of(101L)));
        verify(services).updateWithEventDeletions(1L, request, segments, List.of(101L));
    }

    @Test
    void updateRoutesDraftEventsThroughTheTransactionalService() {
        ServiceRouteService services = mock(ServiceRouteService.class);
        TransportCreationService drafts = mock(TransportCreationService.class);
        TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
        TransportFacadeService facade = new TransportFacadeService(services, new RouteRequestFactory(),
            mock(RouteOptimizationService.class), planner, drafts, PlanningSettingsTestSupport.defaultSettings());
        var pending = List.of(new PendingEventRequest(-1L, 3L, null, 20L, null, 0));
        TransportRequest request = new TransportRequest("Mission", 7L, 20L, null, null, false, null, "MANUAL",
            OffsetDateTime.parse("2026-10-29T09:00:00+01:00"), RouteTimeMode.DEPARTURE,
            "Origine", null, 48, 2, "Livraison", null, 46, 4, null, null, List.of());
        RouteDto selected = route(3600);
        when(services.hasSameEndpoints(1L, request)).thenReturn(true);
        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, selected, pending, false, List.of(101L)));
        verify(drafts).update(1L, request, null, pending, List.of(101L));
        verifyNoInteractions(planner);

        var segments = List.of(new TransportRouteSegment(request, selected, false));
        when(planner.plan(request, selected)).thenReturn(segments);
        facade.updateFromRoute(1L, new TransportFromRouteRequest(request, selected, pending, true, List.of(101L)));
        verify(drafts).update(1L, request, segments, pending, List.of(101L));

        var segment = new RouteSegmentRequest(7L, 20L, null, false, request.routeTime(), request.timeMode(),
            "Origine", null, 48, 2, "Livraison", null, 46, 4, List.of(), selected, false, List.of(), pending, null, null);
        facade.updateRoute(1L, 12L, segment);
        verify(drafts).updateRoute(1L, 12L, segment);
    }

    @ParameterizedTest
    @CsvSource({"automatic,LONG_HAUL", "from-route,LONG_HAUL", "update,LONG_HAUL",
        "automatic,SHORT_DISTANCE", "from-route,SHORT_DISTANCE", "update,SHORT_DISTANCE",
        "automatic,REGIONAL", "from-route,REGIONAL", "update,REGIONAL"})
    void shouldPersistBothSegmentsThroughEveryFacadeEntry(String entry, DriverType driverType) {
        DriverService drivers = mock(DriverService.class);
        Driver driver = new Driver();
        driver.setDriverType(driverType);
        driver.setLocationLabel("Depot");
        driver.setLocationLatitude(new java.math.BigDecimal("47.5"));
        driver.setLocationLongitude(new java.math.BigDecimal("2.5"));
        when(drivers.getEntityById(7L)).thenReturn(driver);
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        when(routing.calculateTimeline(any())).thenReturn(new RouteTimeline(List.of(
            new RouteTimeline.Portion(List.of(new Position(48, 2), new Position(46, 4)), 28800, 0)
        ), 28800));
        RoutesResponse fullResponse = new RoutesResponse();
        fullResponse.setRoutes(List.of(route(28800)));
        RoutesResponse first = new RoutesResponse();
        first.setRoutes(List.of(route(7200)));
        RoutesResponse second = new RoutesResponse();
        second.setRoutes(List.of(route(10800)));
        when(routing.calculateRoute(any(), any())).thenAnswer(invocation -> {
            RouteRequest calculation = invocation.getArgument(0);
            return calculation.getOrigin().getLat() == 48
                ? calculation.getDestination().getLat() == 46 ? fullResponse : first : second;
        });
        ServiceRepository services = mock(ServiceRepository.class);
        RouteRepository routes = mock(RouteRepository.class);
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(services.findById(1L)).thenReturn(Optional.of(new Service()));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(new Route()));
        RouteRequestFactory factory = new RouteRequestFactory();
        TransportFacadeService facade = new TransportFacadeService(new ServiceRouteService(services, routes, mock(com.optiroute.backend.repository.EventRepository.class),
            mock(com.optiroute.backend.repository.vehicle.TractorRepository.class), mock(com.optiroute.backend.repository.vehicle.SemiTrailerRepository.class),
            PlanningSettingsTestSupport.defaultSettings()),
            factory, routing, new TransportRoutePlanner(drivers, factory, routing, PlanningSettingsTestSupport.defaultSettings()),
            mock(TransportCreationService.class), PlanningSettingsTestSupport.defaultSettings());
        OffsetDateTime departure = OffsetDateTime.parse("2026-10-29T18:00:00+01:00");
        TransportRequest request = new TransportRequest("Mission", 7L, null, null, null, false, null, "MANUAL",
            departure, RouteTimeMode.DEPARTURE, "Origine", null, 48, 2, "Livraison", null, 46, 4, null,
            new ServiceTiming(null, null, departure, null,
                driverType == DriverType.REGIONAL ? departure.plusDays(1).withHour(10) : null,
                departure.plusDays(1).minusHours(7)), List.of());
        TransportFromRouteRequest fromRoute = new TransportFromRouteRequest(request, route(28800));

        Service saved = switch (entry) {
            case "automatic" -> facade.createTransport(request);
            case "from-route" -> facade.createFromRoute(fromRoute);
            case "update" -> facade.updateFromRoute(1L, fromRoute);
            default -> throw new AssertionError(entry);
        };

        var capture = ArgumentCaptor.forClass(Route.class);
        verify(routes, times(2)).save(capture.capture());
        Route firstSaved = capture.getAllValues().getFirst();
        Route secondSaved = capture.getAllValues().getLast();
        assertSame(saved, firstSaved.getService());
        assertSame(saved, secondSaved.getService());
        assertEquals(departure.withHour(20), firstSaved.getArrivalStart());
        assertEquals(firstSaved.getDestinationLat(), secondSaved.getOriginLat());
        assertEquals(departure, firstSaved.getDepartureStart());
        assertEquals(departure.plusDays(1).withHour(driverType == DriverType.REGIONAL ? 7 : 8),
            secondSaved.getDepartureStart());
        if (entry.equals("automatic")) {
            var initialCalculation = ArgumentCaptor.forClass(RouteRequest.class);
            verify(routing, atLeastOnce()).calculateRoute(initialCalculation.capture(), eq(GpsModeType.FASTEST));
            assertEquals(departure, initialCalculation.getAllValues().getFirst().getRouteTime());
            assertEquals(RouteTimeMode.DEPARTURE, initialCalculation.getAllValues().getFirst().getTimeMode());
        }
        if (driverType != DriverType.LONG_HAUL) {
            assertEquals("Depot", firstSaved.getDestinationName());
            assertEquals(47.5, firstSaved.getDestinationLat());
            assertEquals("Depot", secondSaved.getOriginName());
        }
    }

    private RouteDto route(long duration) {
        RouteDto route = new RouteDto();
        route.setDuration(duration);
        route.setCosts(new RouteCostDetailsDto());
        return route;
    }
}
