package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.ServiceInfoRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.cost.CostCategoryResponse;
import com.optiroute.backend.dto.response.cost.TransportCostDetailsResponse;
import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.entity.event.Event;
import com.optiroute.backend.entity.event.PointOfInterest;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.entity.vehicle.TrailerType;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.route.RouteCostService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;

import jakarta.validation.Validation;

class ServiceRouteServiceTest {
    private final ServiceRepository services = mock(ServiceRepository.class);
    private final RouteRepository routes = mock(RouteRepository.class);
    private final EventRepository events = mock(EventRepository.class);
    private final TractorRepository tractors = mock(TractorRepository.class);
    private final SemiTrailerRepository semiTrailers = mock(SemiTrailerRepository.class);
    private final ServiceRouteService subject = new ServiceRouteService(services, routes, events, tractors, semiTrailers,
        PlanningSettingsTestSupport.defaultSettings());
    private final JsonMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();

    @Test
    void overlapShiftPreservesTheRouteAndRealignsItsEvents() {
        Route route = new Route(); route.setId(10L); route.setLoadingDuration(20); route.setUnloadingDuration(30);
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T09:00:00Z"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-18T10:00:00Z"));
        route.setDistanceMeters(80000L);
        Event event = new Event(); event.setRoute(route);
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(10L))).thenReturn(List.of(event));

        subject.shiftDashdocRoutes(List.of(route), java.time.Duration.ofMinutes(45));

        assertEquals(java.time.OffsetDateTime.parse("2026-12-18T09:45:00Z"), route.getDepartureStart());
        assertEquals(java.time.OffsetDateTime.parse("2026-12-18T10:45:00Z"), route.getArrivalStart());
        assertEquals(route.getDepartureStart().toLocalDateTime(), event.getEventDate());
        assertEquals(80000L, route.getDistanceMeters());
        assertEquals(20, route.getLoadingDuration()); assertEquals(30, route.getUnloadingDuration());
        verify(routes).save(route); verify(events).saveAll(List.of(event));
    }

    @Test
    void preciseUpdateReanchorsRouteAfterDateOnlySnapshot() throws Exception {
        Service service = new Service(); service.setId(3L);
        Route route = new Route(); route.setId(10L); route.setService(service); route.setSegmentUid("segment");
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T09:00:00+01:00"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-18T10:00:00+01:00"));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(route));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TransportRequest request = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-18T12:00:00+01:00","timeMode":"ARRIVAL",
             "serviceTiming":{"loadingDurationMinutes":45}}
            """, TransportRequest.class);
        var segment = new DashdocTransportMapper.Segment("segment", 0, request, null);
        var previous = new DashdocTransportMapper.SegmentTiming("segment", 0, null, null, null, null, null);

        subject.synchronizeDashdoc(service, List.of(segment), Map.of("segment", previous),
            (ignored, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); });

        assertEquals(java.time.OffsetDateTime.parse("2026-12-18T11:00:00+01:00"), route.getDepartureStart());
        assertEquals(java.time.OffsetDateTime.parse("2026-12-18T12:00:00+01:00"), route.getArrivalStart());
    }

    @Test
    void changingTrailerLoadingDurationReanchorsDepartureWithoutGps() throws Exception {
        Service service = new Service(); service.setId(3L);
        Route route = new Route(); route.setId(10L); route.setService(service); route.setSegmentUid("segment");
        route.setLoadingDuration(45);
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T10:45:00Z"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-18T11:45:00Z"));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(route));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var loadingStart = java.time.OffsetDateTime.parse("2026-12-18T10:00:00Z");
        TransportRequest shorter = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-18T10:00:00Z","timeMode":"DEPARTURE",
             "serviceTiming":{"loadingDurationMinutes":15,"unloadingDurationMinutes":20}}
            """, TransportRequest.class);
        var shortSegment = new DashdocTransportMapper.Segment("segment", 0, shorter, loadingStart);
        var snapshot = timing(shortSegment);

        subject.synchronizeDashdoc(service, List.of(shortSegment), Map.of("segment", snapshot),
            (ignored, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); });
        assertEquals(loadingStart.plusMinutes(15), route.getDepartureStart());
        assertEquals(15, route.getLoadingDuration());
        assertEquals(20, route.getUnloadingDuration());

        TransportRequest longer = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-18T10:00:00Z","timeMode":"DEPARTURE",
             "serviceTiming":{"loadingDurationMinutes":60,"unloadingDurationMinutes":35}}
            """, TransportRequest.class);
        subject.synchronizeDashdoc(service, List.of(new DashdocTransportMapper.Segment("segment", 0, longer, loadingStart)),
            Map.of("segment", snapshot), (ignored, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); });
        assertEquals(loadingStart.plusMinutes(60), route.getDepartureStart());
        assertEquals(loadingStart.plusMinutes(120), route.getArrivalStart());
        assertEquals(35, route.getUnloadingDuration());
    }

    @Test
    void segmentDurationsAreStoredOnlyAtItsFirstAndLastPortions() throws Exception {
        Service service = new Service(); service.setId(3L);
        Route first = new Route(); first.setId(10L); first.setSegmentUid("segment");
        first.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T10:00:00Z"));
        first.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-18T12:00:00Z"));
        Route last = new Route(); last.setId(11L); last.setSegmentUid("segment");
        last.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-19T08:00:00Z"));
        last.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-19T10:00:00Z"));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(first, last));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TransportRequest request = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-19T10:00:00Z","timeMode":"ARRIVAL",
             "serviceTiming":{"loadingDurationMinutes":15,"unloadingDurationMinutes":60}}
            """, TransportRequest.class);
        var segment = new DashdocTransportMapper.Segment("segment", 0, request, null);
        subject.synchronizeDashdoc(service, List.of(segment), Map.of("segment", timing(segment)),
            (ignored, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); });
        assertEquals(15, first.getLoadingDuration());
        assertEquals(0, first.getUnloadingDuration());
        assertEquals(0, last.getLoadingDuration());
        assertEquals(60, last.getUnloadingDuration());
    }

    @Test
    void dashdocDurationsFollowServiceBoundariesAfterSegmentReordering() throws Exception {
        var transport = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
            {"uid":"transport","segments":[
              {"uid":"a","sort_order":0,"trucker":{"display_name":"Camille Martin"},
               "vehicle":{"license_plate":"AB123CD"},"trailers":[{"license_plate":"XY456ZZ"}],
               "origin":{"address":{"name":"A","latitude":44,"longitude":4}},
               "destination":{"address":{"name":"B","latitude":43,"longitude":4}},
               "scheduled_end_range":{"start":"2026-12-18T12:00:00Z"}},
              {"uid":"b","sort_order":1,"trucker":{"display_name":"Camille Martin"},
               "vehicle":{"license_plate":"AB123CD"},"trailers":[{"license_plate":"XY456ZZ"}],
               "origin":{"address":{"name":"B","latitude":43,"longitude":4}},
               "destination":{"address":{"name":"C","latitude":42,"longitude":4}},
               "scheduled_end_range":{"start":"2026-12-18T15:00:00Z"}},
              {"uid":"c","sort_order":2,"trucker":{"display_name":"Camille Martin"},
               "vehicle":{"license_plate":"AB123CD"},"trailers":[{"license_plate":"XY456ZZ"}],
               "origin":{"address":{"name":"C","latitude":42,"longitude":4}},
               "destination":{"address":{"name":"D","latitude":41,"longitude":4}},
               "scheduled_end_range":{"start":"2026-12-18T18:00:00Z"}}
            ]}
            """);
        Driver driver = new Driver(); driver.setId(1L); driver.setFirstName("Camille"); driver.setLastName("Martin");
        Tractor tractor = new Tractor(); tractor.setId(2L); tractor.setRegistration("AB123CD");
        TrailerType type = new TrailerType(); type.setLoadingDuration(15); type.setUnloadingDuration(60);
        SemiTrailer trailer = new SemiTrailer(); trailer.setId(3L); trailer.setRegistration("XY456ZZ"); trailer.setTrailerType(type);
        var dashdoc = new DashdocTransportMapper();
        var mapped = dashdoc.mapSegments(transport, List.of(driver), List.of(tractor), List.of(trailer));
        var previous = dashdoc.segmentTimings(transport).stream()
            .collect(java.util.stream.Collectors.toMap(DashdocTransportMapper.SegmentTiming::uid, timing -> timing));
        when(services.save(any())).thenAnswer(call -> {
            Service service = call.getArgument(0); service.setId(3L); return service;
        });
        List<Route> saved = new java.util.ArrayList<>();
        when(routes.save(any())).thenAnswer(call -> {
            Route route = call.getArgument(0);
            if (route.getId() == null) { route.setId((long) saved.size() + 1); saved.add(route); }
            return route;
        });
        java.util.function.BiFunction<TransportRequest, GpsModeType, List<TransportRouteSegment>> planner = (request, mode) -> {
            TransportRouteSegment portion = new TransportRouteSegment(request, estimate(), true);
            return request.originLat() == 44 ? List.of(portion, portion) : List.of(portion);
        };
        Service service = subject.synchronizeDashdoc(null, mapped, Map.of(), planner);
        assertEquals(List.of(15, 0, 0, 0), saved.stream().map(Route::getLoadingDuration).toList());
        assertEquals(List.of(0, 0, 0, 60), saved.stream().map(Route::getUnloadingDuration).toList());

        ((com.fasterxml.jackson.databind.node.ObjectNode) transport.withArray("segments").get(2)).put("sort_order", -1);
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(saved);
        subject.synchronizeDashdoc(service, dashdoc.mapSegments(transport, List.of(driver), List.of(tractor), List.of(trailer)), previous,
            (request, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); });

        assertEquals(List.of(0, 0, 0, 15), saved.stream().map(Route::getLoadingDuration).toList());
        assertEquals(List.of(0, 0, 60, 0), saved.stream().map(Route::getUnloadingDuration).toList());
    }

    @Test
    void manualMultidayTransportStoresHandlingOnlyOnFirstAndLastPortions() throws Exception {
        TransportRequest request = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-18T10:00:00Z","timeMode":"DEPARTURE",
             "serviceTiming":{"loadingDurationMinutes":15,"unloadingDurationMinutes":60}}
            """, TransportRequest.class);
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var planned = List.of(new TransportRouteSegment(request, estimate(), false),
            new TransportRouteSegment(request, estimate(), false));

        subject.create(request, planned);

        ArgumentCaptor<Route> capture = ArgumentCaptor.forClass(Route.class);
        verify(routes, times(2)).save(capture.capture());
        assertEquals(15, capture.getAllValues().getFirst().getLoadingDuration());
        assertEquals(0, capture.getAllValues().getFirst().getUnloadingDuration());
        assertEquals(0, capture.getAllValues().getLast().getLoadingDuration());
        assertEquals(60, capture.getAllValues().getLast().getUnloadingDuration());
    }

    @Test
    void dashdocArrivalShiftsForLoadingAndTimeUpdatesReuseGps() throws Exception {
        when(services.save(any())).thenAnswer(invocation -> {
            Service service = invocation.getArgument(0);
            service.setId(3L);
            return service;
        });
        List<Route> saved = new java.util.ArrayList<>();
        when(routes.save(any())).thenAnswer(invocation -> {
            Route route = invocation.getArgument(0);
            if (route.getId() == null) {
                route.setId(10L);
                saved.add(route);
            }
            return route;
        });
        TransportRequest request = mapper.readValue("""
            {"name":"Dashdoc","driverId":1,"tractorId":2,"externalId":"uid","externalSource":"DASHDOC",
             "routeTime":"2026-12-08T12:00:00+01:00","timeMode":"ARRIVAL",
             "originLat":44,"originLng":4,"destinationLat":43,"destinationLng":5,
             "serviceTiming":{"loadingDurationMinutes":45,"unloadingDurationMinutes":45,
                              "arrivalEnd":"2026-12-08T12:15:00+01:00"}}
            """, TransportRequest.class);
        var loadingStart = java.time.OffsetDateTime.parse("2026-12-08T09:39:00+01:00");
        var segment = new DashdocTransportMapper.Segment("segment", 0, request, loadingStart);
        var calculations = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.BiFunction<TransportRequest, GpsModeType, List<TransportRouteSegment>> plan = (source, mode) -> {
            calculations.incrementAndGet();
            RouteDto dto = new RouteDto();
            dto.setDuration(7200); dto.setDistanceMeters(100_000); dto.setPolyline("gps");
            dto.setCosts(new RouteCostDetailsDto());
            return List.of(new TransportRouteSegment(source, dto, true));
        };

        Service service = subject.synchronizeDashdoc(null, List.of(segment), Map.of(), plan);
        Route route = saved.getFirst();
        assertEquals(loadingStart.plusMinutes(45).toInstant(), route.getDepartureStart().toInstant());
        assertEquals(java.time.OffsetDateTime.parse("2026-12-08T12:24:00+01:00").toInstant(), route.getArrivalStart().toInstant());
        var oldTiming = timing(segment);
        var defaults = PlanningSettingsTestSupport.defaultSettings().current();
        assertEquals(1, DashdocRouteWarnings.forRoute(route, saved, Map.of("segment", oldTiming), defaults).size());

        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(saved);
        TransportRequest changed = mapper.readValue("""
            {"name":"Dashdoc","driverId":1,"tractorId":2,"externalId":"uid","externalSource":"DASHDOC",
             "routeTime":"2026-12-08T12:20:00+01:00","timeMode":"ARRIVAL",
             "originLat":44,"originLng":4,"destinationLat":43,"destinationLng":5,
             "serviceTiming":{"loadingDurationMinutes":45,"unloadingDurationMinutes":45,
                              "arrivalEnd":"2026-12-08T15:00:00+01:00"}}
            """, TransportRequest.class);
        var changedSegment = new DashdocTransportMapper.Segment("segment", 0, changed, loadingStart);
        subject.synchronizeDashdoc(service, List.of(changedSegment), Map.of("segment", oldTiming), plan);
        assertEquals(1, calculations.get());
        assertEquals(loadingStart.plusMinutes(45).toInstant(), route.getDepartureStart().toInstant());
        assertEquals(java.time.OffsetDateTime.parse("2026-12-08T12:24:00+01:00").toInstant(), route.getArrivalStart().toInstant());
        assertEquals("gps", route.getPolyline());
        assertTrue(DashdocRouteWarnings.forRoute(route, saved, Map.of("segment", timing(changedSegment)), defaults).isEmpty());

        subject.synchronizeDashdoc(service, List.of(new DashdocTransportMapper.Segment("segment", 0, changed,
            loadingStart.minusHours(1))), Map.of("segment", timing(changedSegment)), plan);
        assertEquals(java.time.OffsetDateTime.parse("2026-12-08T10:20:00+01:00").toInstant(), route.getDepartureStart().toInstant());
        assertEquals(1, calculations.get());
    }

    @Test
    void dashdocRemovalDeletesAllPortionsAndInternalEventsButKeepsOtherSegments() throws Exception {
        Service service = new Service(); service.setId(3L);
        Route removed = new Route(); removed.setId(8L); removed.setSegmentUid("old");
        removed.setWaypoints(List.of(new Position(44, 4)));
        Route removedContinuation = new Route(); removedContinuation.setId(9L); removedContinuation.setSegmentUid("old");
        Route kept = new Route(); kept.setId(10L); kept.setSegmentUid("kept");
        kept.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-08T11:00:00Z"));
        kept.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-08T12:00:00Z"));
        Event removedEvent = new Event(); removedEvent.setRoute(removed);
        Event continuationEvent = new Event(); continuationEvent.setRoute(removedContinuation);
        Event keptEvent = new Event(); keptEvent.setRoute(kept);
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(removed, removedContinuation, kept));
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(8L, 9L)))
            .thenReturn(List.of(removedEvent, continuationEvent));
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(10L))).thenReturn(List.of(keptEvent));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TransportRequest request = mapper.readValue("""
            {"driverId":1,"routeTime":"2026-12-08T12:00:00Z","timeMode":"ARRIVAL",
             "serviceTiming":{"loadingDurationMinutes":45}}
            """, TransportRequest.class);
        var segment = new DashdocTransportMapper.Segment("kept", 0, request, null);
        assertSame(service, subject.synchronizeDashdoc(service, List.of(segment), Map.of("kept", timing(segment)),
            (ignored, mode) -> { throw new AssertionError("Unexpected GPS recalculation"); }));
        var deletionOrder = inOrder(events, routes);
        deletionOrder.verify(events).deleteAll(List.of(removedEvent, continuationEvent));
        deletionOrder.verify(routes).deleteAll(List.of(removed, removedContinuation));
        verify(events, times(1)).deleteAll(any());
        verify(routes, times(1)).deleteAll(any());
        verify(events).saveAll(List.of(keptEvent));
        verify(routes).save(kept);
        verify(services, never()).deleteById(any());
    }

    @Test
    void dashdocReconcilesSegmentsByUidWithoutRecalculatingUnchangedGeometry() throws Exception {
        when(services.save(any())).thenAnswer(invocation -> {
            Service service = invocation.getArgument(0);
            service.setId(3L);
            return service;
        });
        List<Route> saved = new java.util.ArrayList<>();
        when(routes.save(any())).thenAnswer(invocation -> {
            Route route = invocation.getArgument(0);
            if (route.getId() == null) {
                route.setId((long) saved.size() + 1);
                saved.add(route);
            }

            return route;
        });
        TransportRequest first = mapper.readValue("""
            {"driverId":1,"tractorId":2,"externalId":"uid","externalSource":"DASHDOC",
             "routeTime":"2026-12-08T12:00:00Z","timeMode":"ARRIVAL",
             "originLat":44,"originLng":4,"destinationLat":43,"destinationLng":5,
             "serviceTiming":{"loadingDurationMinutes":45}}
            """, TransportRequest.class);
        TransportRequest second = mapper.readValue("""
            {"driverId":3,"tractorId":4,"externalId":"uid","externalSource":"DASHDOC",
             "routeTime":"2026-12-08T15:00:00Z","timeMode":"ARRIVAL",
             "originLat":43,"originLng":5,"destinationLat":42,"destinationLng":6,
             "serviceTiming":{"loadingDurationMinutes":45}}
            """, TransportRequest.class);
        var calculations = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.BiFunction<TransportRequest, GpsModeType, List<TransportRouteSegment>> plan = (source, mode) -> {
            calculations.incrementAndGet();
            RouteDto dto = new RouteDto();
            dto.setDuration(3600); dto.setDistanceMeters(100_000); dto.setPolyline("gps");
            dto.setCosts(new RouteCostDetailsDto());
            return List.of(new TransportRouteSegment(source, dto, true));
        };
        var firstSegment = new DashdocTransportMapper.Segment("first", 0, first, null);
        var secondSegment = new DashdocTransportMapper.Segment("second", 1, second, null);
        Service service = subject.synchronizeDashdoc(null, List.of(firstSegment, secondSegment), Map.of(), plan);
        service.setRevenue(new BigDecimal("125.00"));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(saved);
        subject.synchronizeDashdoc(service, List.of(
            new DashdocTransportMapper.Segment("second", 0, second, null),
            new DashdocTransportMapper.Segment("first", 1, first, null)),
            Map.of("first", timing(firstSegment), "second", timing(secondSegment)), plan);

        assertEquals(2, calculations.get());
        assertEquals(1L, saved.getFirst().getId());
        assertEquals("first", saved.getFirst().getSegmentUid());
        assertEquals(2L, saved.getLast().getId());
        assertEquals("second", saved.getLast().getSegmentUid());
        assertEquals(3L, saved.getLast().getDriverId());
        assertEquals(new BigDecimal("125.00"), service.getRevenue());
        var reordered = Map.of("first", timing(new DashdocTransportMapper.Segment("first", 1, first, null)),
            "second", timing(new DashdocTransportMapper.Segment("second", 0, second, null)));
        assertEquals(List.of(saved.getLast(), saved.getFirst()), saved.stream().sorted(DashdocRouteWarnings.order(reordered)).toList());
    }

    @Test
    void dashdocCoordinateChangeRecalculatesWithSavedModeAndEmptyTrip() throws Exception {
        Service service = new Service();
        service.setId(3L);
        Route route = new Route();
        route.setId(8L);
        route.setSegmentUid("segment");
        route.setService(service);
        route.setOriginLat(44); route.setOriginLng(4);
        route.setDestinationLat(43); route.setDestinationLng(5);
        route.setRouteType(GpsModeType.CHEAPEST);
        route.setEmptyTrip(true);
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(route));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(routes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TransportRequest changed = mapper.readValue("""
            {"driverId":1,"tractorId":2,"externalId":"uid","externalSource":"DASHDOC",
             "routeTime":"2026-12-08T12:00:00Z","timeMode":"ARRIVAL",
             "originLat":45,"originLng":4,"destinationLat":43,"destinationLng":5,
             "serviceTiming":{"loadingDurationMinutes":45}}
            """, TransportRequest.class);
        var segment = new DashdocTransportMapper.Segment("segment", 0, changed, null);
        subject.synchronizeDashdoc(service, List.of(segment), Map.of("segment", timing(segment)), (request, mode) -> {
            assertEquals(GpsModeType.CHEAPEST, mode);
            assertTrue(request.emptyTrip());
            RouteDto dto = new RouteDto();
            dto.setType(mode); dto.setDuration(3600); dto.setDistanceMeters(100_000);
            dto.setPolyline("economic"); dto.setCosts(new RouteCostDetailsDto());
            return List.of(new TransportRouteSegment(request, dto, true));
        });
        assertEquals(GpsModeType.CHEAPEST, route.getRouteType());
        assertEquals("economic", route.getPolyline());
        assertTrue(route.isEmptyTrip());
    }

    @Test
    void dashdocDeadlineWarningUsesTheLastPortionOfItsOwnSegment() {
        var target = java.time.OffsetDateTime.parse("2026-12-08T12:00:00+01:00");
        Route first = new Route(); first.setId(1L); first.setSegmentUid("a");
        first.setDepartureStart(target.minusHours(5)); first.setArrivalStart(target.plusMinutes(5));
        Route last = new Route(); last.setId(2L); last.setSegmentUid("a");
        last.setDepartureStart(target.plusMinutes(10)); last.setArrivalStart(target.plusMinutes(30));
        var timing = new DashdocTransportMapper.SegmentTiming("a", 0, target, RouteTimeMode.ARRIVAL, null, null, target);
        var defaults = PlanningSettingsTestSupport.defaultSettings().current();
        assertTrue(DashdocRouteWarnings.forRoute(first, List.of(first, last), Map.of("a", timing), defaults).isEmpty());
        assertEquals(List.of("Arrivée après la fin du créneau de livraison."),
            DashdocRouteWarnings.forRoute(last, List.of(first, last), Map.of("a", timing), defaults));
    }

    @Test
    void planningWarningUsesTheConfiguredDayWindow() {
        Route route = new Route();
        route.setId(1L);
        route.setSegmentUid("segment");
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-08T05:30:00+01:00"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-12-08T18:00:00+01:00"));
        var settings = new PlanningSettingsService.PlanningSettingsValues(
            java.time.LocalTime.of(6, 0), java.time.LocalTime.of(19, 0), 50);

        assertTrue(DashdocRouteWarnings.forRoute(route, List.of(route), Map.of(), settings)
            .contains("Horaires hors de la plage habituelle de 06:00 à 19:00."));
    }

    private static DashdocTransportMapper.SegmentTiming timing(DashdocTransportMapper.Segment segment) {
        return new DashdocTransportMapper.SegmentTiming(segment.uid(), segment.order(), segment.request().routeTime(),
            segment.request().timeMode(), segment.loadingStart(), segment.request().serviceTiming().departureEnd(),
            segment.request().serviceTiming().arrivalEnd());
    }

    @Test
    void manualUpdateShiftsAllSegmentsAndPreservesGeometryAndCosts() throws Exception {
        Service service = new Service();
        Route first = new Route();
        first.setId(1L);
        first.setService(service);
        first.setDepartureStart(java.time.OffsetDateTime.parse("2026-11-20T08:00:00+01:00"));
        first.setArrivalStart(first.getDepartureStart().plusHours(2));
        first.setPolyline("first");
        first.setFuelCost(new BigDecimal("12.50"));
        Route second = new Route();
        second.setId(2L);
        second.setService(service);
        second.setDepartureStart(first.getDepartureStart().plusDays(1));
        second.setArrivalStart(second.getDepartureStart().plusHours(3));
        second.setPolyline("second");
        when(services.findById(3L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(first, second));
        TransportRequest request = mapper.readValue("""
            {"name":"Mission","driverId":1,"tractorId":2,"routeTime":"2026-11-20T09:00:00+01:00",
             "timeMode":"DEPARTURE"}
            """, TransportRequest.class);

        subject.updateWithoutRouting(3L, request);

        assertEquals(java.time.OffsetDateTime.parse("2026-11-20T09:00:00+01:00"), first.getDepartureStart());
        assertEquals(java.time.OffsetDateTime.parse("2026-11-21T09:00:00+01:00"), second.getDepartureStart());
        assertEquals("first", first.getPolyline());
        assertEquals("second", second.getPolyline());
        assertEquals(new BigDecimal("12.50"), first.getFuelCost());
        verify(routes, never()).deleteByServiceId(anyLong());
    }

    @Test
    void multidayWaypointChangesMustBeEditedOnTheirSegment() throws Exception {
        Service service = new Service();
        Route first = new Route();
        Route second = new Route();
        first.setWaypoints(List.of(new Position(48, 2)));
        when(services.findById(3L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(first, second));
        TransportRequest request = mapper.readValue("""
            {"driverId":1,"waypoints":[{"lat":47,"lng":3}]}
            """, TransportRequest.class);

        assertThrows(TransportPlanningException.class, () -> subject.updateWithoutRouting(3L, request));
        assertEquals(48, first.getWaypoints().getFirst().getLat());
    }

    @Test
    void dashdocTimeUpdateShiftsExistingRoutesWithoutReplacingGeometry() throws Exception {
        Service service = new Service();
        Route route = new Route();
        route.setId(5L);
        route.setService(service);
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-11-20T08:00:00+01:00"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-11-20T10:00:00+01:00"));
        route.setPolyline("original");
        when(services.findById(3L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(route));
        TransportRequest request = mapper.readValue("""
            {"name":"Dashdoc","driverId":1,"tractorId":2,"externalSource":"DASHDOC",
             "routeTime":"2026-11-20T09:00:00+01:00","timeMode":"DEPARTURE",
             "serviceTiming":{"departureStart":"2026-11-20T09:00:00+01:00",
                              "arrivalEnd":"2026-11-20T12:00:00+01:00"}}
            """, TransportRequest.class);

        subject.updateDashdocWithoutRouting(3L, request, true, route.getDepartureStart());

        assertEquals(java.time.OffsetDateTime.parse("2026-11-20T09:00:00+01:00"), route.getDepartureStart());
        assertEquals(java.time.OffsetDateTime.parse("2026-11-20T11:00:00+01:00"), route.getArrivalStart());
        assertEquals("original", route.getPolyline());
        verify(routes, never()).deleteByServiceId(anyLong());
    }

    @Test
    void dashdocTimeUpdateShiftsRoutesPastTheExistingCutoff() throws Exception {
        Service service = new Service();
        Route route = new Route();
        route.setId(5L);
        route.setService(service);
        route.setDepartureStart(java.time.OffsetDateTime.parse("2026-11-20T17:00:00+01:00"));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-11-20T19:00:00+01:00"));
        when(services.findById(3L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(3L)).thenReturn(List.of(route));
        TransportRequest request = mapper.readValue("""
            {"name":"Dashdoc","driverId":1,"tractorId":2,"routeTime":"2026-11-20T19:00:00+01:00",
             "serviceTiming":{"arrivalEnd":"2026-11-20T23:00:00+01:00"}}
            """, TransportRequest.class);

        subject.updateDashdocWithoutRouting(3L, request, true, route.getDepartureStart());
        assertEquals(java.time.OffsetDateTime.parse("2026-11-20T21:00:00+01:00"), route.getArrivalStart());
    }

    @Test
    void shouldDeleteTheServiceEventsBeforeItsRoutes() {
        when(services.existsById(3L)).thenReturn(true);

        subject.delete(3L);

        var order = inOrder(events, routes, services);
        order.verify(events).deleteByServiceId(3L);
        order.verify(routes).deleteByServiceId(3L);
        order.verify(services).deleteById(3L);
    }

    @Test
    void shouldDefaultRevenueToZeroAndNormalizeNullAssignment() {
        Service service = new Service();

        assertEquals(BigDecimal.ZERO,service.getRevenue());
        service.setRevenue(null);
        assertEquals(BigDecimal.ZERO,service.getRevenue());
    }

    @Test
    void shouldSaveIndependentServiceAndRouteWindowsAndOrderedWaypoints() throws Exception {
        TransportRequest request = mapper.readValue("""
            {
              "name": "Mission",
              "routeTime": "2026-10-29T10:00:00+01:00",
              "timeMode": "ARRIVAL",
              "serviceTiming": {
                "loadingDurationMinutes": 45, "unloadingDurationMinutes": 30,
                "departureStart": "2026-10-29T06:00:00+01:00",
                "arrivalStart": "2026-10-29T10:00:00+01:00",
                "arrivalEnd": "2026-10-30T12:00:00+01:00"
              },
              "waypoints": [
                {"lat": 48, "lng": 2, "name": "Premier", "address": "Adresse 1"},
                {"lat": 47, "lng": 3, "name": "Second"}
              ]
            }
            """,TransportRequest.class);
        when(services.save(any(Service.class))).thenAnswer(invocation -> invocation.getArgument(0));
        RouteDto estimate = estimate();
        estimate.setCosts(new RouteCostService().calculateCosts(200, 30, 1.80, 12));

        Service saved = subject.create(request,estimate);

        assertEquals(request.serviceTiming().departureStart(),saved.getDepartureStart());
        assertEquals(request.serviceTiming().arrivalEnd(),saved.getArrivalEnd());
        ArgumentCaptor<Route> capture = ArgumentCaptor.forClass(Route.class);
        verify(routes).save(capture.capture());
        Route route = capture.getValue();
        assertEquals(45,route.getLoadingDuration());
        assertEquals(30,route.getUnloadingDuration());
        assertSame(saved,route.getService());
        assertEquals(new BigDecimal("53.55"),route.getFuelCost());
        assertEquals(new BigDecimal("10.00"),route.getTollCost());
        assertEquals(request.routeTime().minusSeconds(900),route.getDepartureStart());
        assertEquals(request.routeTime(),route.getArrivalStart());
        assertEquals(List.of(48.0,47.0),route.getWaypoints().stream().map(Position::getLat).toList());
        String json = mapper.writeValueAsString(route.getWaypoints());
        Position[] restored = mapper.readValue(json,Position[].class);
        assertEquals("Premier",restored[0].getName());
        assertEquals("Adresse 1",restored[0].getAddress());
        assertEquals(47.0,restored[1].getLat());

        var calculation = new RouteRequestFactory().fromTransport(request);
        assertEquals(RouteTimeMode.DEPARTURE,calculation.getTimeMode());
        assertEquals(request.serviceTiming().departureStart(),calculation.getRouteTime());
        assertEquals(2,calculation.getWaypoints().size());
    }

    @Test
    void shouldCalculateOnlyMinimumRouteTimesAndKeepStoredWaypointsOnManualUpdate() throws Exception {
        TransportRequest request = mapper.readValue("""
            {"routeTime": "2026-10-29T05:00:00+01:00", "timeMode": "DEPARTURE"}
            """,TransportRequest.class);
        Service existing = new Service();
        Route route = new Route();
        route.setWaypoints(List.of(new Position(48, 2)));
        when(services.findById(1L)).thenReturn(Optional.of(existing));
        when(services.save(existing)).thenReturn(existing);
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));

        subject.update(1L,request,estimate());

        assertNull(route.getLoadingDuration());
        assertEquals(1,route.getWaypoints().size());
        assertEquals(request.routeTime(),route.getDepartureStart());
        assertEquals(request.routeTime().plusSeconds(900),route.getArrivalStart());
        var calculation = new RouteRequestFactory().fromTransport(request);
        assertEquals(RouteTimeMode.DEPARTURE,calculation.getTimeMode());
        assertEquals(request.routeTime(),calculation.getRouteTime());
        assertTrue(calculation.getWaypoints().isEmpty());
    }

    @Test
    void shouldKeepDashdocSourceWindowsOnServiceAndUseTheirStartTimesOnRoute() throws Exception {
        TransportRequest request = mapper.readValue("""
            {
              "externalId": "dashdoc-123",
              "externalSource": "DASHDOC",
              "routeTime": "2026-10-29T10:00:00Z",
              "timeMode": "ARRIVAL",
              "serviceTiming": {
                "departureStart": "2026-10-29T05:00:00Z",
                "departureEnd": "2026-10-29T06:00:00Z",
                "arrivalStart": "2026-10-29T10:00:00Z",
                "arrivalEnd": "2026-10-29T12:00:00Z"
              }
            }
            """,TransportRequest.class);
        when(services.save(any(Service.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Service service = subject.create(request,estimate());

        assertEquals("dashdoc-123",service.getExternalId());
        assertEquals("DASHDOC",service.getExternalSource());
        ArgumentCaptor<Route> capture = ArgumentCaptor.forClass(Route.class);
        verify(routes).save(capture.capture());
        Route route = capture.getValue();
        assertEquals(request.serviceTiming().departureStart(),route.getDepartureStart());
        assertEquals(request.serviceTiming().arrivalStart(),route.getArrivalStart());
        assertEquals(request.serviceTiming().departureEnd(),service.getDepartureEnd());
        assertEquals(request.serviceTiming().arrivalEnd(),service.getArrivalEnd());
    }

    @Test
    void shouldAllowExplicitlyClearingUserWaypoints() throws Exception {
        TransportRequest request = mapper.readValue("{\"waypoints\": []}",TransportRequest.class);
        Service existing = new Service();
        Route route = new Route();
        route.setWaypoints(List.of(new Position(48, 2)));
        when(services.findById(1L)).thenReturn(Optional.of(existing));
        when(services.save(existing)).thenReturn(existing);
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));

        subject.update(1L,request,estimate());

        assertTrue(route.getWaypoints().isEmpty());
    }

    @Test
    void shouldReturnServiceTimingAndUserWaypointsInDetailResponse() {
        Service service = new Service();
        Route route = new Route();
        route.setId(1L);
        route.setLoadingDuration(45);
        route.setWaypoints(List.of(new Position(48, 2)));
        route.setArrivalStart(java.time.OffsetDateTime.parse("2026-10-29T10:00:00Z"));
        when(services.findById(1L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));
        TransportCostService costs = mock(TransportCostService.class);
        CostCategoryResponse emptyCosts = new CostCategoryResponse(List.of(), BigDecimal.valueOf(0));
        when(costs.calculate(any(Route.class))).thenReturn(new TransportCostDetailsResponse(emptyCosts, emptyCosts, emptyCosts, BigDecimal.valueOf(0)));
        EmptyTripService emptyTrips = mock(EmptyTripService.class);
        when(emptyTrips.warningsFor(any())).thenReturn(Map.of(1L, List.of("Liaison à vide en retard.")));
        TransportDetailService details = new TransportDetailService(services, routes, null, null, null, null, costs,
            null, PlanningSettingsTestSupport.defaultSettings(), emptyTrips);

        var response = details.getDetail(1L);

        assertEquals(45,response.serviceTiming().loadingDurationMinutes());
        assertEquals(route.getArrivalStart(),response.arrivalStart());
        assertEquals(48.0,response.waypoints().getFirst().getLat());
        assertEquals(1,response.routes().size());
        assertEquals(List.of("Liaison à vide en retard."), response.routes().getFirst().warnings());
        route.setWaypoints(null);
        assertTrue(details.getDetail(1L).waypoints().isEmpty());
    }

    @Test
    void shouldReturnAllRoutesAndKeepSelectedRouteCostsAndRevenueInSummary() {
        Service service = new Service();
        service.setRevenue(new java.math.BigDecimal("1000.00"));
        Route first = new Route();
        first.setId(11L);
        first.setDistanceMeters(300_000L);
        first.setLoadingDuration(15);
        first.setUnloadingDuration(20);
        Route second = new Route();
        second.setId(12L);
        second.setDistanceMeters(500_000L);
        second.setLoadingDuration(45);
        second.setUnloadingDuration(60);
        when(services.findById(1L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(first,second));
        CostCategoryResponse firstVehicle = new CostCategoryResponse(List.of(), BigDecimal.valueOf(100));
        CostCategoryResponse secondVehicle = new CostCategoryResponse(List.of(), BigDecimal.valueOf(200));
        CostCategoryResponse noCosts = new CostCategoryResponse(List.of(), BigDecimal.valueOf(0));
        TransportCostService costs = mock(TransportCostService.class);
        when(costs.calculate(first)).thenReturn(new TransportCostDetailsResponse(firstVehicle, noCosts, noCosts, BigDecimal.valueOf(100)));
        when(costs.calculate(second)).thenReturn(new TransportCostDetailsResponse(secondVehicle, noCosts, noCosts, BigDecimal.valueOf(200)));
        EmptyTripService emptyTrips = mock(EmptyTripService.class);
        TransportDetailService details = new TransportDetailService(services, routes, null, null, null, null, costs,
            null, PlanningSettingsTestSupport.defaultSettings(), emptyTrips);

        var response = details.getDetail(1L,12L);

        assertEquals(12L,response.routeId());
        assertEquals(2,response.routeNumber());
        assertEquals(2,response.routeCount());
        assertEquals(625.0,response.revenue().doubleValue());
        assertEquals(200.0,response.costs().totalCost().doubleValue());
        assertEquals(2,response.routes().size());
        assertEquals(11L,response.routes().getFirst().routeId());
        assertEquals(100.0,response.routes().getFirst().costs().vehicle().totalCost().doubleValue());
        assertEquals(12L,response.routes().get(1).routeId());
        assertEquals(15, response.routes().getFirst().loadingDuration());
        assertEquals(60, response.routes().getLast().unloadingDuration());
        assertEquals(45, response.serviceTiming().loadingDurationMinutes());
        assertEquals(200.0,response.routes().get(1).costs().vehicle().totalCost().doubleValue());
        first.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T13:00:00Z"));
        second.setDepartureStart(java.time.OffsetDateTime.parse("2026-12-18T09:00:00Z"));
        when(emptyTrips.hasOverlapCorrection(any())).thenReturn(true);
        var corrected = details.getDetail(1L, 12L);
        assertEquals(1, corrected.routeNumber());
        assertEquals(12L, corrected.routes().getFirst().routeId());
        assertEquals(200.0, corrected.costs().totalCost().doubleValue());
    }

    @Test
    void shouldReturnStoredRoutingCostsForEachRouteAndTheSelectedRoute() {
        Service service = new Service();
        Route first = new Route();
        first.setId(11L);
        first.setDistanceMeters(300_000L);
        first.setFuelCost(new BigDecimal("31.25"));
        first.setTollCost(new BigDecimal("8.75"));
        Route second = new Route();
        second.setId(12L);
        second.setDistanceMeters(500_000L);
        second.setFuelCost(new BigDecimal("41.50"));
        second.setTollCost(new BigDecimal("12.35"));
        when(services.findById(1L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(first,second));
        CostCategoryResponse emptyCosts = new CostCategoryResponse(List.of(), BigDecimal.ZERO);
        TransportCostService costs = mock(TransportCostService.class);
        when(costs.calculate(any(Route.class))).thenReturn(new TransportCostDetailsResponse(emptyCosts, emptyCosts, emptyCosts, BigDecimal.ZERO));
        TransportDetailService details = new TransportDetailService(services, routes, null, null, null, null, costs,
            null, PlanningSettingsTestSupport.defaultSettings(), mock(EmptyTripService.class));

        var response = details.getDetail(1L,12L);

        assertEquals(new BigDecimal("31.25"),response.routes().getFirst().routingCosts().getFuelCost());
        assertEquals(new BigDecimal("8.75"),response.routes().getFirst().routingCosts().getTollCost());
        assertEquals(new BigDecimal("40.00"),response.routes().getFirst().routingCosts().getTotalCost());
        assertEquals(new BigDecimal("41.50"),response.routingCosts().getFuelCost());
        assertEquals(new BigDecimal("12.35"),response.routingCosts().getTollCost());
        assertEquals(new BigDecimal("53.85"),response.routingCosts().getTotalCost());
        assertEquals(response.routingCosts(),response.routes().get(1).routingCosts());

        first.setFuelCost(null);
        first.setTollCost(null);
        var missingCosts = details.getDetail(1L).routingCosts();
        assertEquals(new BigDecimal("0.00"),missingCosts.getFuelCost());
        assertEquals(new BigDecimal("0.00"),missingCosts.getTollCost());
        assertEquals(new BigDecimal("0.00"),missingCosts.getTotalCost());
    }

    @Test
    void shouldSaveSeveralRouteSegmentsUnderTheSameService() throws Exception {
        TransportRequest firstRequest = mapper.readValue("""
            {"originName":"Départ","destinationName":"Stationnement","originLat":48.0,"originLng":2.0,
             "destinationLat":47.0,"destinationLng":3.0,"routeTime":"2026-10-29T08:00:00+01:00",
             "timeMode":"DEPARTURE"}
            """,TransportRequest.class);
        TransportRequest secondRequest = mapper.readValue("""
            {"originName":"Stationnement","destinationName":"Livraison","originLat":47.0,"originLng":3.0,
             "destinationLat":46.0,"destinationLng":4.0,"routeTime":"2026-10-30T10:30:00+01:00",
             "timeMode":"ARRIVAL"}
            """,TransportRequest.class);
        when(services.save(any(Service.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Service service = subject.create(firstRequest,
            List.of(new TransportRouteSegment(firstRequest, estimate(), true),new TransportRouteSegment(secondRequest, estimate(), true)));

        ArgumentCaptor<Route> capture = ArgumentCaptor.forClass(Route.class);
        verify(routes,times(2)).save(capture.capture());
        List<Route> savedRoutes = capture.getAllValues();
        assertSame(service,savedRoutes.get(0).getService());
        assertSame(service,savedRoutes.get(1).getService());
        assertEquals("Stationnement",savedRoutes.get(0).getDestinationName());
        assertEquals("Stationnement",savedRoutes.get(1).getOriginName());
        assertEquals(secondRequest.routeTime().minusSeconds(900),savedRoutes.get(1).getDepartureStart());
        assertEquals(secondRequest.routeTime(),savedRoutes.get(1).getArrivalStart());
    }

    @Test
    void shouldRejectNegativeDurationsInvertedWindowsAndInvalidWaypoints() throws Exception {
        TransportRequest invalid = mapper.readValue("""
            {
              "driverId": 1,
              "serviceTiming": {
                "loadingDurationMinutes": -1,
                "arrivalStart": "2026-10-30T10:00:00Z",
                "arrivalEnd": "2026-10-29T10:00:00Z"
              },
              "waypoints": [{"lat": 91, "lng": 2}, null]
            }
            """,TransportRequest.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertEquals(4,factory.getValidator().validate(invalid).size());
            assertTrue(factory.getValidator().validate(mapper.readValue("{\"driverId\": 1}",TransportRequest.class)).isEmpty());
        }
    }

    @Test
    void shouldRequireADriver() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().validate(mapper.readValue("{}",TransportRequest.class));
            assertEquals(1,violations.size());
            assertEquals("driverId",violations.iterator().next().getPropertyPath().toString());
        }
    }

    @Test
    void shouldMoveEventsToTheReplannedSegmentCarryingTheirPointOrDayBeforeDeletingSurplusRoutes() throws Exception {
        TransportRequest firstRequest = mapper.readValue("""
            {"tractorId": 7, "routeTime": "2026-10-29T08:00:00+01:00", "timeMode": "DEPARTURE",
             "waypoints": [{"lat": 48, "lng": 2}]}
            """,TransportRequest.class);
        TransportRequest secondRequest = mapper.readValue("""
            {"tractorId": 7, "routeTime": "2026-10-30T08:00:00+01:00", "timeMode": "DEPARTURE",
             "waypoints": [{"lat": 46, "lng": 4, "eventId": 101}]}
            """,TransportRequest.class);
        Service existing = new Service();
        Route first = new Route();
        first.setId(11L);
        Route second = new Route();
        second.setId(12L);
        Route third = new Route();
        third.setId(13L);
        Tractor oldTractor = new Tractor();
        oldTractor.setId(3L);
        Tractor newTractor = new Tractor();
        newTractor.setId(7L);
        Event withPoint = Event.builder().id(101L).route(first).tractor(oldTractor).build();
        Event withoutPoint = Event.builder().id(102L).route(third).tractor(oldTractor).eventDate(java.time.LocalDateTime.parse("2026-10-30T07:00:00")).build();
        when(services.findById(1L)).thenReturn(Optional.of(existing));
        when(services.save(existing)).thenReturn(existing);
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(first,second,third));
        when(routes.save(any(Route.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(11L,12L,13L))).thenReturn(List.of(withPoint,withoutPoint));
        when(tractors.getReferenceById(7L)).thenReturn(newTractor);

        subject.update(1L,firstRequest,List.of(new TransportRouteSegment(firstRequest, estimate(), true),new TransportRouteSegment(secondRequest, estimate(), true)));

        assertSame(second,withPoint.getRoute());
        assertSame(second,withoutPoint.getRoute());
        assertSame(newTractor,withPoint.getTractor());
        assertEquals(second.getDepartureStart().toLocalDateTime(),withPoint.getEventDate());
        assertTrue(second.getWaypoints().isEmpty(),"event points must not be stored as user waypoints");
        assertEquals(1,first.getWaypoints().size());
        var order = inOrder(events,routes);
        order.verify(events).saveAll(List.of(withPoint,withoutPoint));
        order.verify(routes).deleteAll(List.of(third));
    }

    @Test
    void shouldRefuseReplanningThatRemovesTheSemiTrailerOfAnEvent() throws Exception {
        TransportRequest request = mapper.readValue("{\"tractorId\": 7}",TransportRequest.class);
        Service existing = new Service();
        Route route = new Route();
        route.setId(11L);
        SemiTrailer semiTrailer = new SemiTrailer();
        semiTrailer.setId(5L);
        Event event = Event.builder().id(101L).route(route).semiTrailer(semiTrailer).build();
        when(services.findById(1L)).thenReturn(Optional.of(existing));
        when(services.save(existing)).thenReturn(existing);
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));
        when(routes.save(any(Route.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(11L))).thenReturn(List.of(event));

        assertThrows(TransportPlanningException.class,() -> subject.update(1L,request,estimate()));
    }

    @Test
    void shouldUpdateOnlyTheEditedSegmentAndKeepItsEvents() throws Exception {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        Event event = Event.builder().id(101L).route(route).build();
        RouteDto selected = estimate();
        selected.setType(GpsModeType.CHEAPEST);
        RouteSegmentRequest request = new RouteSegmentRequest(4L, 7L, null, true, java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.ARRIVAL, "Départ",
            "Adresse départ", 48, 2, "Arrivée", "Adresse arrivée", 46, 4, List.of(position(47,3,null),position(46.5,3.5,101L)), selected, false, null, null, 15, 20);
        when(routes.findById(12L)).thenReturn(Optional.of(route));
        when(routes.save(route)).thenReturn(route);
        when(routes.requestEmptyTripRefresh()).thenReturn(1);
        when(events.findByRouteIdOrderByIdAsc(12L)).thenReturn(List.of(event));

        subject.updateRoute(1L,12L,request);

        assertEquals(GpsModeType.CHEAPEST,route.getRouteType());
        assertEquals(request.routeTime(),route.getArrivalStart());
        assertEquals(request.routeTime().minusSeconds(900),route.getDepartureStart());
        assertEquals(List.of(47.0),route.getWaypoints().stream().map(Position::getLat).toList());
        assertEquals("Départ",route.getOriginName());
        assertTrue(route.isEmptyTrip());
        assertEquals(15, route.getLoadingDuration());
        assertEquals(20, route.getUnloadingDuration());
        verify(routes).requestEmptyTripRefresh();
        assertSame(route,event.getRoute());
        assertEquals(route.getDepartureStart().toLocalDateTime(),event.getEventDate());
        verify(routes,times(1)).save(any());
        verify(services,never()).save(any());
        assertThrows(jakarta.persistence.EntityNotFoundException.class,() -> subject.updateRoute(2L,12L,request));
    }

    @Test
    void shouldPreserveStoredRouteWhenOnlySegmentTimeChanges() {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        route.setOriginLat(48);
        route.setOriginLng(2);
        route.setDestinationLat(46);
        route.setDestinationLng(4);
        route.setDurationSeconds(3600L);
        route.setPolyline("original");
        route.setFuelCost(new BigDecimal("12.50"));
        RouteDto staleSelection = estimate();
        RouteSegmentRequest request = new RouteSegmentRequest(4L, 7L, null, false,
            java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.ARRIVAL,
            "Départ", null, 48, 2, "Arrivée", null, 46, 4, List.of(), staleSelection, false, null, null, null, null);
        when(routes.findById(12L)).thenReturn(Optional.of(route));
        when(routes.save(route)).thenReturn(route);

        subject.updateRoute(1L, 12L, request);

        assertEquals("original", route.getPolyline());
        assertEquals(3600L, route.getDurationSeconds());
        assertEquals(new BigDecimal("12.50"), route.getFuelCost());
        assertEquals(request.routeTime().minusHours(1), route.getDepartureStart());
    }

    @Test
    void shouldSaveExplicitlySelectedAlternativeWithoutChangingEndpoints() {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        route.setOriginLat(48);
        route.setOriginLng(2);
        route.setDestinationLat(46);
        route.setDestinationLng(4);
        route.setDurationSeconds(3600L);
        route.setPolyline("original");
        RouteDto selected = estimate();
        selected.setType(GpsModeType.CHEAPEST);
        RouteSegmentRequest request = new RouteSegmentRequest(4L, 7L, null, false,
            java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.ARRIVAL,
            "Départ", null, 48, 2, "Arrivée", null, 46, 4, List.of(), selected, true, null, null, null, null);
        when(routes.findById(12L)).thenReturn(Optional.of(route));
        when(routes.save(route)).thenReturn(route);

        subject.updateRoute(1L, 12L, request);

        assertEquals(GpsModeType.CHEAPEST, route.getRouteType());
        assertEquals(selected.getPolyline(), route.getPolyline());
        assertEquals(selected.getDuration(), route.getDurationSeconds());
        assertEquals(request.routeTime().minusSeconds(selected.getDuration()), route.getDepartureStart());
    }

    @Test
    void segmentUpdateDeletesUnlocatedEventsWithoutReplacingTheRoute() {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        route.setOriginLat(48);
        route.setOriginLng(2);
        route.setDestinationLat(46);
        route.setDestinationLng(4);
        route.setDurationSeconds(3600L);
        route.setPolyline("original");
        Event deleted = Event.builder().id(101L).route(route).build();
        RouteSegmentRequest request = new RouteSegmentRequest(4L, 7L, null, false,
            java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.ARRIVAL,
            "Départ", null, 48, 2, "Arrivée", null, 46, 4, List.of(), estimate(), false, List.of(101L), null, null, null);
        when(routes.findById(12L)).thenReturn(Optional.of(route));
        when(routes.save(route)).thenReturn(route);
        when(events.findAllById(List.of(101L))).thenReturn(List.of(deleted));

        subject.updateRoute(1L, 12L, request);

        assertEquals("original", route.getPolyline());
        var order = inOrder(events, routes);
        order.verify(events).deleteAll(List.of(deleted));
        order.verify(events).flush();
        order.verify(routes).save(route);
    }

    @Test
    void segmentDeletionRequiresRecalculationAndRejectsEventsFromAnotherSegment() {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        route.setOriginLat(48);
        route.setOriginLng(2);
        route.setDestinationLat(46);
        route.setDestinationLng(4);
        PointOfInterest point = new PointOfInterest();
        point.setLatitude(BigDecimal.ONE);
        point.setLongitude(BigDecimal.ONE);
        Event deleted = Event.builder().id(101L).route(route).pointOfInterest(point).build();
        RouteSegmentRequest request = new RouteSegmentRequest(4L, 7L, null, false,
            java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.ARRIVAL,
            "Départ", null, 48, 2, "Arrivée", null, 46, 4, List.of(), estimate(), false, List.of(101L), null, null, null);
        when(routes.findById(12L)).thenReturn(Optional.of(route));
        when(events.findAllById(List.of(101L))).thenReturn(List.of(deleted));

        assertThrows(TransportPlanningException.class, () -> subject.updateRoute(1L, 12L, request));
        Route otherRoute = new Route();
        otherRoute.setId(13L);
        otherRoute.setService(service);
        deleted.setRoute(otherRoute);
        assertThrows(TransportPlanningException.class, () -> subject.updateRoute(1L, 12L, request));
        verify(events, never()).deleteAll(anyList());
        verify(routes, never()).save(any());

        deleted.setRoute(route);
        when(routes.save(route)).thenReturn(route);
        RouteSegmentRequest recalculated = new RouteSegmentRequest(4L, 7L, null, false,
            request.routeTime(), request.timeMode(), "Départ", null, 48, 2, "Arrivée", null, 46, 4,
            List.of(), estimate(), true, List.of(101L), null, null, null);
        subject.updateRoute(1L, 12L, recalculated);
        verify(events).deleteAll(List.of(deleted));
        assertEquals(recalculated.selectedRoute().getDuration(), route.getDurationSeconds());
    }

    @Test
    void serviceUpdateDeletesEventsBeforeReassigningTheRemainingEvents() throws Exception {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        Event deleted = Event.builder().id(101L).route(route).build();
        TransportRequest request = mapper.readValue("{\"tractorId\":7}", TransportRequest.class);
        when(events.findAllById(List.of(101L))).thenReturn(List.of(deleted));
        when(services.findById(1L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));

        subject.updateWithEventDeletions(1L, request, null, List.of(101L));

        var order = inOrder(events);
        order.verify(events).deleteAll(List.of(deleted));
        order.verify(events).flush();
        order.verify(events).findByRouteIdInOrderByRouteIdAscIdAsc(List.of(12L));
    }

    @Test
    void serviceUpdateRollsBackEventDeletionWhenTheUpdateFails() throws Exception {
        Service service = new Service();
        service.setId(1L);
        Route route = new Route();
        route.setId(12L);
        route.setService(service);
        Event deleted = Event.builder().id(101L).route(route).build();
        TransportRequest request = mapper.readValue("{\"tractorId\":7}", TransportRequest.class);
        when(events.findAllById(List.of(101L))).thenReturn(List.of(deleted));
        when(services.findById(1L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(route));
        when(events.findByRouteIdInOrderByRouteIdAscIdAsc(List.of(12L)))
            .thenThrow(new TransportPlanningException("Update failed"));
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        when(transactions.getTransaction(any())).thenReturn(status);
        ProxyFactory proxy = new ProxyFactory(subject);
        proxy.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
        ServiceRouteService transactional = (ServiceRouteService) proxy.getProxy();

        assertThrows(TransportPlanningException.class,
            () -> transactional.updateWithEventDeletions(1L, request, null, List.of(101L)));

        verify(events).deleteAll(List.of(deleted));
        verify(transactions).rollback(status);
        verify(transactions, never()).commit(status);
    }

    @Test
    void shouldUpdateServiceInformationWithoutTouchingRoutes() {
        Service service = new Service();
        service.setName("Ancien");
        when(services.findById(1L)).thenReturn(Optional.of(service));

        subject.updateInfo(1L,new ServiceInfoRequest("Client", 9L, new java.math.BigDecimal("1500.00")));

        assertEquals("Client",service.getName());
        assertEquals(9L,service.getCustomerId());
        assertEquals(new java.math.BigDecimal("1500.00"),service.getRevenue());
        verify(services).save(service);
        verifyNoInteractions(routes);
    }

    private Position position(double lat, double lng, Long eventId) {
        Position position = new Position(lat, lng);
        position.setEventId(eventId);
        return position;
    }

    @Test
    void shouldDeleteSurplusRoutesWithoutEventsOnUpdate() throws Exception {
        TransportRequest request = mapper.readValue("{}",TransportRequest.class);
        Service existing = new Service();
        Route kept = new Route();
        kept.setId(11L);
        Route removed = new Route();
        removed.setId(12L);
        when(services.findById(1L)).thenReturn(Optional.of(existing));
        when(services.save(existing)).thenReturn(existing);
        when(routes.findByServiceIdOrderByIdAsc(1L)).thenReturn(List.of(kept,removed));

        subject.update(1L,request,estimate());

        verify(routes).deleteAll(List.of(removed));
    }

    private RouteDto estimate() {
        RouteDto estimate = new RouteDto();
        estimate.setDuration(900L);
        estimate.setDistanceMeters(12000L);
        estimate.setPolyline("polyline");
        RouteCostDetailsDto costs = new RouteCostDetailsDto();
        costs.setFuelCost(new BigDecimal("12.5"));
        costs.setTollCost(new BigDecimal("3.0"));
        estimate.setCosts(costs);
        return estimate;
    }
}
