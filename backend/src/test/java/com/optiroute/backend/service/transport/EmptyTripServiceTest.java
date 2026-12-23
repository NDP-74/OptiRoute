package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.driver.DriverType;

class EmptyTripServiceTest {
    private final RouteRepository routes = mock(RouteRepository.class);
    private final EmptyTripLinkRepository links = mock(EmptyTripLinkRepository.class);
    private final EventRepository events = mock(EventRepository.class);
    private final DashdocSnapshotService snapshots = mock(DashdocSnapshotService.class);
    private final RouteOptimizationService routing = mock(RouteOptimizationService.class);
    private final ServiceRouteService transports = mock(ServiceRouteService.class);
    private final OvernightEmptyTripPlanner overnight = mock(OvernightEmptyTripPlanner.class);
    private final EmptyTripService subject = new EmptyTripService(routes, links, events, snapshots,
        new RouteRequestFactory(), routing, transports, overnight);
    private final List<Route> all = new ArrayList<>();
    private final List<EmptyTripLink> stored = new ArrayList<>();
    private Route previous;
    private Route next;
    private RouteDto gps;

    @BeforeEach
    void setUp() {
        previous = loaded(1, 11, "09:00", "10:00");
        previous.setDestinationLat(44); previous.setDestinationLng(4);
        previous.setDestinationName("Verfeuil"); previous.setDestinationAddress("Rue A");
        previous.setUnloadingDuration(45);
        next = loaded(2, 12, "12:45", "14:00");
        next.setOriginLat(45); next.setOriginLng(5);
        next.setOriginName("Sorgues"); next.setOriginAddress("Rue B");
        next.getService().setExternalSource("DASHDOC");
        next.getService().setExternalId("dashdoc");
        next.setSegmentUid("next");
        loading(time("12:00"));
        all.addAll(List.of(previous, next));
        when(routes.findAll()).thenReturn(all);
        when(routes.findById(anyLong())).thenAnswer(call ->
            all.stream().filter(route -> route.getId().equals(call.getArgument(0))).findFirst());
        when(routes.findByServiceIdOrderByIdAsc(anyLong())).thenAnswer(call ->
            all.stream().filter(route -> route.getService().getId().equals(call.getArgument(0))).toList());
        when(routes.existsConflictingEmptyTrip(anyBoolean(), anyLong(), anyLong(), anyLong(), any(), any())).thenAnswer(call ->
            all.stream().anyMatch(route -> route.isEmptyTrip()
                && (!(boolean) call.getArgument(0) || !Objects.equals(route.getService().getId(), call.getArgument(1)))
                && (Objects.equals(route.getDriverId(), call.getArgument(2))
                    || Objects.equals(route.getTractorId(), call.getArgument(3)))
                && route.getDepartureStart() != null && route.getArrivalStart() != null
                && !route.getDepartureStart().isAfter(call.getArgument(4))
                && !route.getArrivalStart().isBefore(call.getArgument(5))));
        when(links.findAll()).thenAnswer(call -> new ArrayList<>(stored));
        when(links.save(any())).thenAnswer(call -> {
            EmptyTripLink link = call.getArgument(0);
            if (link.getId() == null) {
                link.setId((long) stored.size() + 1);
                stored.add(link);
            }
            return link;
        });
        doAnswer(call -> stored.remove(call.getArgument(0))).when(links).delete(any());
        Service generated = new Service(); generated.setId(100L);
        when(transports.create(any(TransportRequest.class), any(RouteDto.class))).thenReturn(generated);
        when(transports.updateWithoutRouting(eq(100L), any())).thenReturn(generated);
        when(transports.update(eq(100L), any(), any(RouteDto.class))).thenReturn(generated);
        gps = new RouteDto(); gps.setType(GpsModeType.FASTEST); gps.setDuration(3600);
        var response = new RoutesResponse();
        response.setRoutes(List.of(gps));
        when(routing.calculateRoute(any(), any())).thenReturn(response);
        when(routes.requestEmptyTripRefresh()).thenReturn(1);
        doAnswer(call -> {
            List<Route> portions = call.getArgument(0);
            Duration shift = call.getArgument(1);
            portions.forEach(route -> {
                route.setDepartureStart(route.getDepartureStart().plus(shift));
                route.setArrivalStart(route.getArrivalStart().plus(shift));
            });
            return null;
        }).when(transports).shiftDashdocRoutes(anyList(), any(Duration.class));
    }

    @Test
    void requestingReconciliationMarksTheRefreshPending() {
        subject.requestReconciliation();
        verify(routes).requestEmptyTripRefresh();
        verifyNoInteractions(routing, transports);
    }

    @Test
    void requestingReconciliationFailsWhenRefreshStateIsMissing() {
        when(routes.requestEmptyTripRefresh()).thenReturn(0);
        assertThrows(IllegalStateException.class, subject::requestReconciliation);
    }

    @Test
    void arrivesAtLoadingStartWithoutChangingLoadedRoutes() {
        EmptyTripLink link = reconcile();
        subject.generate(link);
        ArgumentCaptor<TransportRequest> capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(capture.capture(), same(gps));
        TransportRequest request = capture.getValue();
        assertTrue(request.emptyTrip());
        assertEquals("Verfeuil - Sorgues", request.name());
        assertEquals(RouteTimeMode.DEPARTURE, request.timeMode());
        assertEquals(time("11:00"), request.routeTime());
        assertEquals(previous.getDestinationLat(), request.originLat());
        assertEquals(next.getOriginLat(), request.destinationLat());
        assertEquals(0, request.serviceTiming().loadingDurationMinutes());
        assertEquals(time("12:45"), next.getDepartureStart());
        assertEquals("DONE", link.getStatus());
        assertEquals(100L, link.getGeneratedServiceId());
        assertNull(link.getWarning());
        var routeCapture = ArgumentCaptor.forClass(com.optiroute.backend.dto.request.route.RouteRequest.class);
        verify(routing).calculateRoute(routeCapture.capture(), eq(GpsModeType.FASTEST));
        assertEquals(RouteTimeMode.ARRIVAL, routeCapture.getValue().getTimeMode());
        assertEquals(time("12:00"), routeCapture.getValue().getRouteTime());
    }

    @Test
    void previousSegmentUnloadingDurationDeterminesAvailability() {
        previous.setUnloadingDuration(90);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        ArgumentCaptor<TransportRequest> capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(capture.capture(), same(gps));
        assertEquals(time("11:30"), capture.getValue().routeTime());
    }

    @Test
    void persistsAndReschedulesASeparateEmptyServiceThroughTheExistingTransportWriter() {
        ServiceRepository services = mock(ServiceRepository.class);
        when(services.save(any())).thenAnswer(call -> {
            Service service = call.getArgument(0); service.setId(100L);
            when(services.findById(100L)).thenReturn(java.util.Optional.of(service));
            return service;
        });
        when(routes.save(any())).thenAnswer(call -> {
            Route route = call.getArgument(0);
            if (route.getId() == null) { route.setId(3L); all.add(route); }
            return route;
        });
        gps.setDistanceMeters(100_000); gps.setPolyline("gps"); gps.setCosts(new RouteCostDetailsDto());
        var writer = new ServiceRouteService(services, routes, events, mock(TractorRepository.class),
            mock(SemiTrailerRepository.class), PlanningSettingsTestSupport.defaultSettings());
        var realSubject = new EmptyTripService(routes, links, events, snapshots, new RouteRequestFactory(), routing, writer, overnight);
        realSubject.reconcile();
        EmptyTripLink link = stored.getFirst();
        realSubject.generate(link);
        Route empty = all.getLast();
        assertTrue(empty.isEmptyTrip());
        assertEquals(100L, empty.getService().getId());
        assertEquals(0, empty.getService().getRevenue().signum());
        assertEquals(time("11:00"), empty.getDepartureStart());
        assertEquals(time("12:00"), empty.getArrivalStart());
        loading(time("13:00"));
        realSubject.reconcile();
        realSubject.generate(link);
        assertEquals(time("12:00"), empty.getDepartureStart());
        assertEquals(time("13:00"), empty.getArrivalStart());
        assertEquals(3, all.size());
        assertEquals(time("12:45"), next.getDepartureStart());
        verify(routing, times(1)).calculateRoute(any(), any());
    }

    @Test
    void persistsBothRegionalLegsAndReplansThemWithoutDuplicates() {
        next.setDepartureStart(next.getDepartureStart().plusDays(1));
        next.setArrivalStart(next.getArrivalStart().plusDays(1));
        loading(time("12:00").plusDays(1), time("12:30").plusDays(1));
        ServiceRepository services = mock(ServiceRepository.class);
        when(services.save(any())).thenAnswer(call -> {
            Service service = call.getArgument(0); service.setId(100L);
            when(services.findById(100L)).thenReturn(java.util.Optional.of(service));
            return service;
        });
        when(routes.save(any())).thenAnswer(call -> {
            Route route = call.getArgument(0);
            if (route.getId() == null) { route.setId((long) all.size() + 1); all.add(route); }
            return route;
        });
        gps.setDistanceMeters(100_000); gps.setPolyline("gps"); gps.setCosts(new RouteCostDetailsDto());
        var driver = new com.optiroute.backend.entity.driver.Driver();
        driver.setDriverType(com.optiroute.backend.type.driver.DriverType.REGIONAL);
        driver.setLocationLabel("Dépôt");
        driver.setLocationLatitude(java.math.BigDecimal.valueOf(44.5));
        driver.setLocationLongitude(java.math.BigDecimal.valueOf(4.5));
        var drivers = mock(com.optiroute.backend.repository.driver.DriverRepository.class);
        when(drivers.findById(1L)).thenReturn(java.util.Optional.of(driver));
        var settings = PlanningSettingsTestSupport.defaultSettings();
        var realOvernight = new OvernightEmptyTripPlanner(drivers, settings, new RouteRequestFactory(), routing,
            mock(TransportRoutePlanner.class));
        var writer = new ServiceRouteService(services, routes, events, mock(TractorRepository.class),
            mock(SemiTrailerRepository.class), settings);
        var realSubject = new EmptyTripService(routes, links, events, snapshots, new RouteRequestFactory(),
            routing, writer, realOvernight);

        realSubject.reconcile();
        EmptyTripLink link = stored.getFirst();
        realSubject.generate(link);
        assertEquals(4, all.size());
        Route evening = all.get(2), morning = all.get(3);
        assertTrue(evening.isEmptyTrip()); assertTrue(morning.isEmptyTrip());
        assertEquals(evening.getService().getId(), morning.getService().getId());
        assertEquals(time("10:45"), evening.getDepartureStart());
        assertEquals(time("12:00").plusDays(1), morning.getArrivalStart());
        assertEquals(0, evening.getLoadingDuration()); assertEquals(0, morning.getUnloadingDuration());

        loading(time("12:15").plusDays(1), time("12:30").plusDays(1));
        realSubject.reconcile();
        realSubject.generate(link);
        assertEquals(4, all.size());
        assertEquals(100L, link.getGeneratedServiceId());
        assertEquals(time("12:15").plusDays(1), morning.getArrivalStart());
    }

    @Test
    void departureWaitsForUnloadingEvenWhenItCausesLateArrival() {
        previous.setArrivalStart(time("11:00"));
        EmptyTripLink link = reconcile();
        subject.generate(link);
        var capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(capture.capture(), same(gps));
        assertEquals(time("11:45"), capture.getValue().routeTime());
        assertNull(link.getWarning());
        verify(routing, times(1)).calculateRoute(any(), any());
    }

    @Test
    void arrivingAfterLoadingStartButWithinTheWindowDoesNotWarn() {
        previous.setArrivalStart(time("11:00"));
        loading(time("12:00"), time("13:00"));
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertNull(link.getWarning());
    }

    @Test
    void arrivingAfterTheLoadingWindowDoesNotWarn() {
        previous.setArrivalStart(time("11:00"));
        loading(time("12:00"), time("12:30"));
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertNull(link.getWarning());
    }

    @Test
    void arrivingExactlyAtTheLoadingWindowEndDoesNotWarn() {
        previous.setArrivalStart(time("11:15"));
        loading(time("12:00"), time("13:00"));
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertNull(link.getWarning());
    }

    @Test
    void exactAvailabilityBoundaryIsNotLate() {
        previous.setArrivalStart(time("10:15"));
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertNull(link.getWarning());
    }

    @Test
    void timeUpdatesReuseTheGeneratedServiceAndGps() {
        EmptyTripLink link = reconcile();
        generated(link);
        loading(time("13:00"));
        subject.reconcile();
        assertEquals(1, stored.size());
        subject.generate(link);
        var capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).updateWithoutRouting(eq(100L), capture.capture());
        assertEquals("Verfeuil - Sorgues", capture.getValue().name());
        assertEquals(time("12:00"), capture.getValue().routeTime());
        verifyNoInteractions(routing);
        verify(transports, never()).create(any(), any(RouteDto.class));
    }

    @Test
    void changingLocationNamesUpdatesTheEmptyTripNameWithoutRecalculatingGps() {
        EmptyTripLink link = reconcile();
        generated(link);
        previous.setDestinationName("Avignon");
        next.setOriginName("Orange");
        subject.reconcile();
        assertEquals("PENDING", link.getStatus());
        subject.generate(link);
        var capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).updateWithoutRouting(eq(100L), capture.capture());
        assertEquals("Avignon - Orange", capture.getValue().name());
        verifyNoInteractions(routing);
    }

    @Test
    void namingChangeDoesNotRetryAnUnchangedExistingFailure() {
        EmptyTripLink link = reconcile();
        assertTrue(link.getInputSignature().contains("name=Liaison à vide"));
        link.setStatus("FAILED");
        link.setAttempts(6);
        link.setLastError("GPS indisponible");
        subject.reconcile();
        assertEquals("FAILED", link.getStatus());
        assertEquals(6, link.getAttempts());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void locationUpdatesRecalculateOnlyTheExistingEmptyServiceWithItsGpsMode() {
        EmptyTripLink link = reconcile();
        Route empty = generated(link);
        empty.setRouteType(GpsModeType.CHEAPEST);
        gps.setType(GpsModeType.CHEAPEST);
        previous.setDestinationLat(46);
        subject.reconcile();
        subject.generate(link);
        verify(routing).calculateRoute(any(), eq(GpsModeType.CHEAPEST));
        verify(transports).update(eq(100L), any(), same(gps));
        assertEquals(1, stored.size());
    }

    @Test
    void segmentRepartitionKeepsTheSameLinkAndDoesNotRecalculateGps() {
        EmptyTripLink link = reconcile();
        generated(link);
        previous.setId(99L);
        subject.reconcile();
        assertEquals(1, stored.size());
        assertEquals(99L, link.getPreviousRouteId());
        subject.generate(link);
        verify(transports).updateWithoutRouting(eq(100L), any());
        verifyNoInteractions(routing);
        verify(transports, never()).delete(anyLong());
    }

    @Test
    void unchangedFailedInputDoesNotResetAttemptsButNewTimingDoes() {
        EmptyTripLink link = reconcile();
        link.setStatus("FAILED"); link.setAttempts(6);
        subject.reconcile();
        assertEquals("FAILED", link.getStatus());
        assertEquals(6, link.getAttempts());
        loading(time("13:00"));
        subject.reconcile();
        assertEquals("PENDING", link.getStatus());
        assertEquals(0, link.getAttempts());
    }

    @Test
    void loadingWindowEndChangesRequeueTheExistingLink() {
        EmptyTripLink link = reconcile();
        link.setStatus("DONE");
        link.setAttempts(1);
        loading(time("12:00"), time("13:00"));

        subject.reconcile();

        assertEquals("PENDING", link.getStatus());
        assertEquals(0, link.getAttempts());
    }

    @Test
    void missingLoadingStartIsReportedWithoutGps() {
        loading(null);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("heure minimale"));
        verifyNoInteractions(routing, transports);
    }

    @Test
    void overnightLoadingWithMissingWindowStillFails() {
        next.setDepartureStart(next.getDepartureStart().plusDays(1));
        next.setArrivalStart(next.getArrivalStart().plusDays(1));
        loading(null);

        EmptyTripLink link = reconcile();
        subject.generate(link);

        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("heure minimale"));
        verify(overnight, never()).plan(any(), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sameDaySegmentDoesNotUseTheOvernightFallback(boolean breaking) {
        when(snapshots.latest("dashdoc")).thenReturn(Map.of("next",
            new SegmentTiming("next", 1, next.getArrivalStart(), RouteTimeMode.ARRIVAL, null, null, null,
                breaking, !breaking)));

        EmptyTripLink link = reconcile();
        subject.generate(link);

        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("heure minimale"));
        verifyNoInteractions(routing, transports);
    }

    @Test
    void businessFailureIsReconsideredOnTheNextReconciliationWithoutRetryingTechnicalFailures() {
        loading(null);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        subject.reconcile();
        assertEquals("PENDING", link.getStatus());
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        link.setLastError("GPS indisponible");
        link.setAttempts(6);
        subject.reconcile();
        assertEquals("FAILED", link.getStatus());
        assertEquals(6, link.getAttempts());
        assertNotNull(link.getWarning());
    }

    @ParameterizedTest
    @ValueSource(strings = {"same-place", "other-driver", "other-tractor", "same-service"})
    void excludesIneligibleConnections(String kind) {
        switch (kind) {
            case "same-place" -> { next.setOriginLat(44); next.setOriginLng(4); }
            case "other-driver" -> next.setDriverId(9L);
            case "other-tractor" -> next.setTractorId(9L);
            case "same-service" -> next.setService(previous.getService());
            default -> throw new AssertionError(kind);
        }
        subject.reconcile();
        assertTrue(stored.isEmpty());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void comparesBusinessDaysInParisRatherThanUtc() {
        previous.setArrivalStart(OffsetDateTime.parse("2026-12-15T23:15:00Z"));
        previous.setDepartureStart(previous.getArrivalStart().minusHours(1));
        next.setDepartureStart(OffsetDateTime.parse("2026-12-16T00:45:00Z"));
        loading(OffsetDateTime.parse("2026-12-16T00:30:00Z"));
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("DONE", link.getStatus());
        var capture = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(capture.capture(), same(gps));
        assertEquals(OffsetDateTime.parse("2026-12-16T00:00:00Z").toInstant(), capture.getValue().routeTime().toInstant());
    }

    @Test
    void aVehicleChangedDuringBackoffDoesNotGenerateAnIneligibleConnection() {
        EmptyTripLink link = reconcile();
        previous.setTractorId(9L);
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void overlappingLoadedTripsDoNotCreateALink() {
        next.setDepartureStart(time("09:59"));

        subject.reconcile();

        assertTrue(stored.isEmpty());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void dashdocOverlapWaitsForUnloadingAndShiftsOnlyTheLaterArrival() {
        overlappingDashdoc();
        loading(null);
        OffsetDateTime firstStart = previous.getDepartureStart();
        OffsetDateTime firstEnd = previous.getArrivalStart();
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertTrue(link.isResolvesOverlap());
        assertEquals("DONE", link.getStatus());
        assertEquals(firstStart, previous.getDepartureStart());
        assertEquals(firstEnd, previous.getArrivalStart());
        assertEquals(time("11:45"), next.getDepartureStart());
        assertEquals(time("14:45"), next.getArrivalStart());
        assertEquals(9900, link.getOverlapShiftSeconds());
        var request = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(request.capture(), same(gps));
        assertEquals(time("10:45"), request.getValue().routeTime());
        assertEquals(0, request.getValue().serviceTiming().loadingDurationMinutes());
        assertNull(link.getWarning());
        var calculation = ArgumentCaptor.forClass(com.optiroute.backend.dto.request.route.RouteRequest.class);
        verify(routing).calculateRoute(calculation.capture(), eq(GpsModeType.FASTEST));
        assertEquals(RouteTimeMode.DEPARTURE, calculation.getValue().getTimeMode());
        assertEquals(time("10:45"), calculation.getValue().getRouteTime());
    }

    @Test
    void overlapCorrectionIsStableAndUpdatesReuseTheExistingEmptyTrip() {
        overlappingDashdoc();
        EmptyTripLink link = reconcile();
        subject.generate(link);
        Route empty = generated(link);
        empty.setDepartureStart(time("10:45")); empty.setArrivalStart(time("11:45"));
        subject.reconcile();
        assertEquals("DONE", link.getStatus());
        assertEquals(time("11:45"), next.getDepartureStart());

        previous.setArrivalStart(time("10:15"));
        subject.reconcile();
        subject.generate(link);

        assertEquals(time("12:00"), next.getDepartureStart());
        assertEquals(100L, link.getGeneratedServiceId());
        verify(transports).updateWithoutRouting(eq(100L), any());
        verify(routing, times(1)).calculateRoute(any(), any());
        subject.reconcile();
        assertEquals("DONE", link.getStatus());
    }

    @Test
    void changingWhichTripArrivesFirstReplacesThePairAndRestoresTheOldShift() {
        overlappingDashdoc();
        EmptyTripLink old = reconcile();
        subject.generate(old);
        previous.setArrivalStart(time("14:00"));
        previous.setOriginLat(41); next.setDestinationLat(40);
        subject.reconcile();
        assertEquals(1, stored.size());
        EmptyTripLink replacement = stored.getFirst();
        assertEquals(next.getId(), replacement.getPreviousRouteId());
        assertEquals(previous.getId(), replacement.getNextRouteId());
        assertEquals(time("09:00"), next.getDepartureStart());
        assertEquals(time("12:00"), next.getArrivalStart());
        subject.generate(replacement);
        assertEquals(time("13:00"), previous.getDepartureStart());
        assertEquals(time("18:00"), previous.getArrivalStart());
    }

    @Test
    void equalArrivalTimesKeepAStableArbitraryPriority() {
        overlappingDashdoc();
        next.setArrivalStart(previous.getArrivalStart());
        EmptyTripLink link = reconcile();
        assertEquals(previous.getId(), link.getPreviousRouteId());
        subject.generate(link);
        assertEquals(time("10:00"), previous.getArrivalStart());
        subject.reconcile();
        assertSame(link, stored.getFirst());
        assertEquals("DONE", link.getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {"manual", "tractor"})
    void otherTripsDoNotReverseThePriorityOfAnEligibleDashdocPair(String other) {
        overlappingDashdoc();
        Route third = loaded(30, 3, "08:30", "09:50");
        third.setTractorId("tractor".equals(other) ? 8L : previous.getTractorId());
        if ("tractor".equals(other)) {
            third.getService().setExternalSource("DASHDOC"); third.setSegmentUid("third");
        }
        all.add(third);
        EmptyTripLink link = reconcile();
        assertEquals(previous.getId(), link.getPreviousRouteId());
        assertEquals(next.getId(), link.getNextRouteId());
        subject.generate(link);
        assertEquals(time("10:00"), previous.getArrivalStart());
        assertEquals(time("11:45"), next.getDepartureStart());
        assertEquals(time("08:30"), third.getDepartureStart());
    }

    @ParameterizedTest
    @ValueSource(strings = {"driver", "tractor"})
    void dashdocOverlapsOutsideTheScopeAreNotShifted(String mismatch) {
        overlappingDashdoc();
        switch (mismatch) {
            case "driver" -> next.setDriverId(8L);
            case "tractor" -> next.setTractorId(8L);
            default -> throw new AssertionError(mismatch);
        }
        subject.reconcile();
        assertTrue(stored.isEmpty());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void createsAndReusesOvernightConnectionAcrossNonConsecutiveDays() {
        next.setDepartureStart(next.getDepartureStart().plusDays(3));
        next.setArrivalStart(next.getArrivalStart().plusDays(3));
        loading(time("12:00").plusDays(3));
        when(overnight.signature(1L)).thenReturn("|driver");
        TransportRequest segmentRequest = mock(TransportRequest.class);
        var segments = List.of(new TransportRouteSegment(segmentRequest, gps, true));
        when(overnight.plan(any(), same(previous), eq(time("10:45")), eq(time("12:00").plusDays(3)),
                eq(time("12:00").plusDays(3)), any())).thenReturn(segments);
        Service generated = new Service(); generated.setId(100L);
        when(transports.create(any(), eq(segments))).thenReturn(generated);

        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("DONE", link.getStatus());
        assertEquals(100L, link.getGeneratedServiceId());
        subject.reconcile();
        assertSame(link, stored.getFirst());
        assertEquals("DONE", link.getStatus());
        verify(transports, times(1)).create(any(), eq(segments));
    }

    @Test
    void doesNotConnectAcrossAnExistingMultiDayLoadedSegment() {
        Route continuation = loaded(3, 11, "08:00", "09:00");
        continuation.setService(previous.getService());
        continuation.setSegmentUid(previous.getSegmentUid());
        continuation.setDepartureStart(continuation.getDepartureStart().plusDays(1));
        continuation.setArrivalStart(continuation.getArrivalStart().plusDays(1));
        next.setDepartureStart(next.getDepartureStart().plusDays(1));
        next.setArrivalStart(next.getArrivalStart().plusDays(1));
        all.add(continuation);
        subject.reconcile();
        assertTrue(stored.stream().noneMatch(link -> link.getPreviousRouteId().equals(previous.getId())));
    }

    @Test
    void connectsDistinctSegmentsOfTheSameDashdocServiceOnDifferentDays() {
        previous.setService(next.getService());
        previous.setSegmentUid("previous");
        next.setDepartureStart(next.getDepartureStart().plusDays(1));
        next.setArrivalStart(next.getArrivalStart().plusDays(1));
        loading(time("12:00").plusDays(1));
        EmptyTripLink link = reconcile();
        assertEquals(previous.getId(), link.getPreviousRouteId());
        assertEquals(next.getId(), link.getNextRouteId());
        assertFalse(link.isResolvesOverlap());
    }

    @Test
    void overnightArrivalMustLeaveTimeForLoadingBeforeTheExistingDeparture() {
        next.setDepartureStart(time("06:00").plusDays(1));
        next.setArrivalStart(time("08:00").plusDays(1));
        next.setLoadingDuration(30);
        loading(time("05:30").plusDays(1), time("06:30").plusDays(1));
        EmptyTripLink link = reconcile();
        subject.generate(link);
        verify(overnight).plan(any(), same(previous), eq(time("10:45")),
            eq(time("05:30").plusDays(1)), eq(time("05:30").plusDays(1)), any());
        verify(transports, never()).shiftDashdocRoutes(anyList(), any());
    }

    @Test
    void dateOnlyLoadingConnectsShortDistanceDriverBeforeTheCalculatedDeparture() {
        previous.setArrivalStart(time("12:00"));
        previous.setUnloadingDuration(30);
        next.setDepartureStart(time("14:48").plusDays(1).plusSeconds(46));
        next.setArrivalStart(time("20:00").plusDays(1));
        next.setLoadingDuration(30);
        Route continuation = loaded(3, next.getService().getId(), "05:00", "08:00");
        continuation.setService(next.getService());
        continuation.setSegmentUid(next.getSegmentUid());
        continuation.setDepartureStart(continuation.getDepartureStart().plusDays(2));
        continuation.setArrivalStart(continuation.getArrivalStart().plusDays(2));
        all.add(continuation);
        loading(null);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());

        var webhookEvents = mock(DashdocWebhookEventRepository.class);
        var webhook = new DashdocWebhookEvent();
        webhook.setPayload("""
            {"data":{"segments":[{"uid":"next",
              "origin":{"category":"loading","slots":[{"start":"2026-12-17T00:00:00+01:00","end":"2026-12-17T23:59:00+01:00"}]},
              "destination":{"slots":[{"start":"2026-12-18T08:00:00+01:00","end":"2026-12-18T08:00:00+01:00"}]}
            }]}}
            """);
        when(webhookEvents.findFirstByTransportUidAndStatusOrderByEventCreatedDescIdDesc("dashdoc", "DONE"))
            .thenReturn(Optional.of(webhook));
        var realSnapshots = new DashdocSnapshotService(webhookEvents, new ObjectMapper(), new DashdocTransportMapper());
        var driver = new Driver();
        driver.setDriverType(DriverType.SHORT_DISTANCE);
        driver.setLocationLabel("Dépôt");
        driver.setLocationLatitude(BigDecimal.valueOf(44.1));
        driver.setLocationLongitude(BigDecimal.valueOf(4.1));
        var drivers = mock(DriverRepository.class);
        when(drivers.findById(1L)).thenReturn(Optional.of(driver));
        var settings = PlanningSettingsTestSupport.defaultSettings();
        var planner = new OvernightEmptyTripPlanner(drivers, settings, new RouteRequestFactory(), routing,
            mock(TransportRoutePlanner.class));
        var realSubject = new EmptyTripService(routes, links, events, realSnapshots, new RouteRequestFactory(),
            routing, transports, planner);
        Service generated = new Service(); generated.setId(100L);
        var saved = new AtomicReference<List<TransportRouteSegment>>();
        when(transports.create(any(), anyList())).thenAnswer(call -> {
            saved.set(call.getArgument(1));
            return generated;
        });

        realSubject.reconcile();
        assertEquals("PENDING", link.getStatus());
        realSubject.generate(link);

        assertEquals("DONE", link.getStatus());
        var legs = saved.get();
        assertNotNull(legs);
        assertEquals(2, legs.size());
        assertEquals(time("12:30"), legs.getFirst().request().routeTime());
        assertEquals("Dépôt", legs.getFirst().request().destinationName());
        assertEquals("Dépôt", legs.getLast().request().originName());
        assertEquals(RouteTimeMode.ARRIVAL, legs.getLast().request().timeMode());
        assertEquals(time("14:18").plusDays(1).plusSeconds(46), legs.getLast().request().routeTime());
        assertEquals(time("14:48").plusDays(1).plusSeconds(46), next.getDepartureStart());
        realSubject.reconcile();
        assertEquals("DONE", link.getStatus());
    }

    @Test
    void regionalDriverConnectsToTheNextDaysBreakingSegmentOfAnotherDriversService() {
        previous.setArrivalStart(time("13:00"));
        previous.setUnloadingDuration(30);
        next.setDepartureStart(time("07:20").plusDays(1).plusSeconds(14));
        next.setArrivalStart(time("08:00").plusDays(1));
        next.setLoadingDuration(0);
        Route firstSegment = loaded(3, next.getService().getId(), "12:30", "14:03");
        firstSegment.setService(next.getService());
        firstSegment.setSegmentUid("first");
        firstSegment.setDriverId(9L);
        firstSegment.setTractorId(8L);
        all.add(firstSegment);
        when(snapshots.latest("dashdoc")).thenReturn(Map.of("next",
            new SegmentTiming("next", 1, next.getArrivalStart(), RouteTimeMode.ARRIVAL, null, null, null, false, false)));

        ServiceRepository services = mock(ServiceRepository.class);
        when(services.save(any())).thenAnswer(call -> {
            Service service = call.getArgument(0); service.setId(100L);
            return service;
        });
        when(routes.save(any())).thenAnswer(call -> {
            Route route = call.getArgument(0);
            if (route.getId() == null) { route.setId((long) all.size() + 1); all.add(route); }
            return route;
        });
        gps.setDistanceMeters(100_000); gps.setPolyline("gps"); gps.setCosts(new RouteCostDetailsDto());
        var driver = new com.optiroute.backend.entity.driver.Driver();
        driver.setDriverType(com.optiroute.backend.type.driver.DriverType.REGIONAL);
        driver.setLocationLabel("Dépôt");
        driver.setLocationLatitude(java.math.BigDecimal.valueOf(44.5));
        driver.setLocationLongitude(java.math.BigDecimal.valueOf(4.5));
        var drivers = mock(com.optiroute.backend.repository.driver.DriverRepository.class);
        when(drivers.findById(1L)).thenReturn(java.util.Optional.of(driver));
        var settings = PlanningSettingsTestSupport.defaultSettings();
        var planner = new OvernightEmptyTripPlanner(drivers, settings, new RouteRequestFactory(), routing,
            mock(TransportRoutePlanner.class));
        var writer = new ServiceRouteService(services, routes, events, mock(TractorRepository.class),
            mock(SemiTrailerRepository.class), settings);
        var realSubject = new EmptyTripService(routes, links, events, snapshots, new RouteRequestFactory(),
            routing, writer, planner);

        realSubject.reconcile();
        EmptyTripLink link = stored.getFirst();
        realSubject.generate(link);
        assertEquals("FAILED", link.getStatus());
        when(snapshots.latest("dashdoc")).thenReturn(Map.of("next",
            new SegmentTiming("next", 1, next.getArrivalStart(), RouteTimeMode.ARRIVAL, null, null, null, true, false)));
        realSubject.reconcile();
        assertEquals("PENDING", link.getStatus());
        realSubject.generate(link);

        assertEquals("DONE", link.getStatus());
        assertEquals(5, all.size());
        Route evening = all.get(3), morning = all.get(4);
        assertEquals(time("13:30"), evening.getDepartureStart());
        assertEquals("Dépôt", evening.getDestinationName());
        assertEquals("Dépôt", morning.getOriginName());
        assertEquals(time("07:20").plusDays(1).plusSeconds(14), morning.getArrivalStart());
        assertEquals(next.getDepartureStart(), morning.getArrivalStart());
        realSubject.reconcile();
        assertEquals("DONE", link.getStatus());
        assertEquals(1, stored.size());
    }

    @Test
    void previousDayLoadingWindowKeepsRegionalReturnAndMovesSecondLegToNextMorning() {
        previous.setArrivalStart(time("13:00"));
        previous.setUnloadingDuration(30);
        next.setDepartureStart(time("06:10").plusDays(1).plusSeconds(42));
        next.setArrivalStart(time("07:00").plusDays(1));
        next.setLoadingDuration(30);
        loading(time("12:00"), time("18:00"));
        gps.setDuration(972);
        var driver = new com.optiroute.backend.entity.driver.Driver();
        driver.setDriverType(com.optiroute.backend.type.driver.DriverType.REGIONAL);
        driver.setLocationLabel("Dépôt");
        driver.setLocationLatitude(java.math.BigDecimal.valueOf(44.5));
        driver.setLocationLongitude(java.math.BigDecimal.valueOf(4.5));
        var drivers = mock(com.optiroute.backend.repository.driver.DriverRepository.class);
        when(drivers.findById(1L)).thenReturn(java.util.Optional.of(driver));
        var realOvernight = new OvernightEmptyTripPlanner(drivers, PlanningSettingsTestSupport.defaultSettings(),
            new RouteRequestFactory(), routing, mock(TransportRoutePlanner.class));
        var realSubject = new EmptyTripService(routes, links, events, snapshots, new RouteRequestFactory(),
            routing, transports, realOvernight);
        Service generated = new Service(); generated.setId(100L);
        var saved = new java.util.concurrent.atomic.AtomicReference<List<TransportRouteSegment>>();
        when(transports.create(any(), anyList())).thenAnswer(call -> {
            saved.set(call.getArgument(1));
            return generated;
        });

        realSubject.reconcile();
        EmptyTripLink link = stored.getFirst();
        link.setInputSignature("ancienne signature");
        link.setStatus("DONE");
        realSubject.reconcile();
        assertEquals("PENDING", link.getStatus());
        realSubject.generate(link);

        var legs = saved.get();
        assertNotNull(legs);
        assertEquals(2, legs.size());
        assertEquals(time("13:30"), legs.getFirst().request().routeTime());
        assertEquals(RouteTimeMode.ARRIVAL, legs.getLast().request().timeMode());
        assertEquals(time("05:40").plusDays(1).plusSeconds(42), legs.getLast().request().routeTime());
        assertEquals("DONE", link.getStatus());
        realSubject.reconcile();
        assertEquals("DONE", link.getStatus());
    }

    @Test
    void previousDayLoadingWindowReportsConflictWhenLoadingMustStartBeforeMidnight() {
        next.setDepartureStart(time("00:15").plusDays(1));
        next.setArrivalStart(time("07:00").plusDays(1));
        next.setLoadingDuration(30);
        loading(time("12:00"), time("18:00"));

        EmptyTripLink link = reconcile();
        subject.generate(link);

        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("minuit"));
        verify(overnight, never()).plan(any(), any(), any(), any(), any(), any());
    }

    @Test
    void loadingWindowAcrossMidnightUsesThePartOnTheNextDepartureDay() {
        next.setDepartureStart(time("06:10").plusDays(1));
        next.setArrivalStart(time("07:00").plusDays(1));
        next.setLoadingDuration(30);
        loading(time("18:00"), time("06:00").plusDays(1));

        EmptyTripLink link = reconcile();
        subject.generate(link);

        verify(overnight).plan(any(), same(previous), eq(time("10:45")),
            eq(time("00:00").plusDays(1)), eq(time("05:40").plusDays(1)), any());
    }

    @Test
    void impossibleLoadingBeforeTheOriginalDepartureIsReported() {
        next.setDepartureStart(time("05:45").plusDays(1));
        next.setArrivalStart(time("08:00").plusDays(1));
        next.setLoadingDuration(30);
        loading(time("05:30").plusDays(1), time("06:30").plusDays(1));
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("chargement"));
        verify(overnight, never()).plan(any(), any(), any(), any(), any(), any());
    }

    @Test
    void earlierArrivalWinsEvenWhenItDepartsLaterAndBelongsToTheSameService() {
        overlappingDashdoc();
        next.setService(previous.getService());
        previous.setDepartureStart(time("08:00")); previous.setArrivalStart(time("12:00"));
        next.setDepartureStart(time("09:00")); next.setArrivalStart(time("10:00"));
        next.setDestinationLat(40); previous.setOriginLat(41);
        next.setUnloadingDuration(30);
        EmptyTripLink link = reconcile();
        assertEquals(next.getId(), link.getPreviousRouteId());
        assertEquals(previous.getId(), link.getNextRouteId());
        subject.generate(link);
        assertEquals(time("09:00"), next.getDepartureStart());
        assertEquals(time("10:00"), next.getArrivalStart());
        assertEquals(time("11:30"), previous.getDepartureStart());
        assertEquals(time("15:30"), previous.getArrivalStart());
    }

    @Test
    void restoringBeforeAnImportOrRemovingAConflictDoesNotAccumulateShifts() {
        overlappingDashdoc();
        EmptyTripLink link = reconcile();
        subject.generate(link);
        subject.restoreBeforeImport(next.getService().getId());
        assertEquals(time("09:00"), next.getDepartureStart());
        assertEquals(time("12:00"), next.getArrivalStart());
        assertEquals(0, link.getOverlapShiftSeconds());
        subject.reconcile();
        subject.generate(link);
        assertEquals(time("11:45"), next.getDepartureStart());

        previous.setDepartureStart(time("08:00")); previous.setArrivalStart(time("08:30"));
        subject.reconcile();
        subject.generate(link);
        assertEquals(4500, link.getOverlapShiftSeconds());
        assertEquals(time("10:15"), next.getDepartureStart());
        assertEquals(1, stored.size());
        assertTrue(link.isResolvesOverlap());
    }

    @Test
    void identicalImportsRequeueRestoredShiftAndReuseTheExistingEmptyTrip() {
        overlappingDashdoc();
        EmptyTripLink link = reconcile();
        subject.generate(link);
        Route empty = generated(link);
        empty.setDepartureStart(time("10:45"));
        empty.setArrivalStart(time("11:45"));
        subject.reconcile();

        for (int i = 0; i < 2; i++) {
            subject.restoreBeforeImport(next.getService().getId());
            assertEquals(time("09:00"), next.getDepartureStart());
            subject.reconcile();
            assertEquals("PENDING", link.getStatus());

            subject.generate(link);
            assertEquals(time("11:45"), next.getDepartureStart());
            assertEquals(time("14:45"), next.getArrivalStart());
            assertEquals(9900, link.getOverlapShiftSeconds());
            assertEquals("DONE", link.getStatus());
            subject.reconcile();
            assertEquals("DONE", link.getStatus());
            assertEquals(1, stored.size());
        }
        verify(routing, times(1)).calculateRoute(any(), any());
        verify(transports, times(2)).updateWithoutRouting(eq(100L), any());
    }

    @Test
    void importingAnotherServiceDoesNotRequeueAnUnchangedShiftedLink() {
        overlappingDashdoc();
        EmptyTripLink link = reconcile();
        subject.generate(link);
        generated(link);
        subject.reconcile();

        subject.restoreBeforeImport(previous.getService().getId());
        subject.reconcile();

        assertEquals("DONE", link.getStatus());
        assertEquals(time("11:45"), next.getDepartureStart());
        assertEquals(9900, link.getOverlapShiftSeconds());
    }

    @Test
    void dashdocTripsWithInsufficientGapWaitForEmptyTripAndLoading() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        previous.setUnloadingDuration(30);
        next.setDepartureStart(time("10:04"));
        next.setArrivalStart(time("11:00"));
        next.setLoadingDuration(30);
        EmptyTripLink link = reconcile();

        subject.generate(link);

        var request = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(request.capture(), same(gps));
        assertEquals(time("10:30"), request.getValue().routeTime());
        assertEquals(time("12:00"), next.getDepartureStart());
        assertEquals(time("12:56"), next.getArrivalStart());
        assertEquals(6960, link.getOverlapShiftSeconds());
        Route empty = generated(link);
        empty.setDepartureStart(time("10:30")); empty.setArrivalStart(time("11:30"));
        subject.reconcile();
        assertEquals("DONE", link.getStatus());
        assertEquals(time("12:00"), next.getDepartureStart());
    }

    @Test
    void dashdocTripsWithEnoughTimeKeepTheirPlannedDeparture() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setLoadingDuration(30);
        loading(null);
        EmptyTripLink link = reconcile();

        subject.generate(link);

        var request = ArgumentCaptor.forClass(TransportRequest.class);
        verify(transports).create(request.capture(), same(gps));
        assertEquals(time("10:45"), request.getValue().routeTime());
        assertEquals(time("12:45"), next.getDepartureStart());
        assertEquals(0, link.getOverlapShiftSeconds());
        assertNull(link.getWarning());
    }

    @Test
    void dashdocSequenceRecalculatesWhenNextLoadingDurationChanges() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setDepartureStart(time("11:30"));
        next.setLoadingDuration(30);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        Route empty = generated(link);
        empty.setDepartureStart(time("10:45")); empty.setArrivalStart(time("11:45"));
        assertEquals(time("12:15"), next.getDepartureStart());

        next.setLoadingDuration(45);
        subject.reconcile();
        subject.generate(link);

        assertEquals(time("12:30"), next.getDepartureStart());
        verify(transports).updateWithoutRouting(eq(100L), any());
        verify(routing, times(1)).calculateRoute(any(), any());
    }

    @Test
    void dashdocSequenceKeepsDepartureAtExactLoadingBoundary() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setDepartureStart(time("12:15"));
        next.setLoadingDuration(30);
        loading(time("11:00"));
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertEquals(time("12:15"), next.getDepartureStart());
        assertEquals(0, link.getOverlapShiftSeconds());
        assertNull(link.getWarning());
    }

    @Test
    void dashdocSequenceAtSameLocationStillWaitsForLoadingAndUnloading() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setDepartureStart(time("10:05"));
        next.setLoadingDuration(30);
        next.setOriginLat(previous.getDestinationLat());
        next.setOriginLng(previous.getDestinationLng());
        EmptyTripLink link = reconcile();

        subject.generate(link);

        assertEquals(time("11:15"), next.getDepartureStart());
        assertNull(link.getGeneratedServiceId());
        subject.reconcile();
        assertEquals("DONE", link.getStatus());
        verifyNoInteractions(routing);
        verify(transports, never()).create(any(TransportRequest.class), any(RouteDto.class));
    }

    @Test
    void initiallySeparateDashdocTripsPropagateDelaysToTheNextService() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setDepartureStart(time("10:04"));
        next.setArrivalStart(time("11:00"));
        next.setLoadingDuration(30);
        next.setUnloadingDuration(15);
        Route third = loaded(4, 14, "11:05", "12:00");
        third.getService().setExternalSource("DASHDOC"); third.setSegmentUid("third");
        third.setLoadingDuration(30);
        third.setOriginLat(46); third.setDestinationLat(47);
        all.add(third);
        subject.reconcile();
        EmptyTripLink first = stored.get(0), second = stored.get(1);

        subject.generate(first);
        subject.generate(second);
        subject.reconcile();
        subject.generate(second);

        assertEquals(time("12:15"), next.getDepartureStart());
        assertEquals(time("14:56"), third.getDepartureStart());
        subject.reconcile();
        assertEquals(2, stored.size());
        assertEquals("DONE", first.getStatus());
        assertEquals("DONE", second.getStatus());
    }

    @Test
    void overlapWithIdenticalLocationsShiftsWithoutCreatingAZeroDistanceTrip() {
        overlappingDashdoc();
        next.setOriginLat(previous.getDestinationLat());
        next.setOriginLng(previous.getDestinationLng());
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals(time("10:45"), next.getDepartureStart());
        assertEquals("DONE", link.getStatus());
        assertNull(link.getGeneratedServiceId());
        subject.reconcile();
        assertEquals("DONE", link.getStatus());
        verifyNoInteractions(routing);
        verify(transports, never()).create(any(TransportRequest.class), any(RouteDto.class));
    }

    @Test
    void overlapRequiringAnotherDayIsReportedWithoutChangingLoadedRoutes() {
        overlappingDashdoc();
        gps.setDuration(16 * 3600);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("plusieurs journées"));
        assertEquals(time("09:00"), next.getDepartureStart());
        verify(transports, never()).shiftDashdocRoutes(anyList(), any());
        verify(transports, never()).create(any(TransportRequest.class), any(RouteDto.class));
    }

    @Test
    void overlapCorrectionPropagatesToFollowingTripsWithoutDuplicateLinks() {
        overlappingDashdoc();
        Route third = loaded(4, 14, "11:00", "13:00");
        third.getService().setExternalSource("DASHDOC"); third.setSegmentUid("third");
        third.setOriginLat(46); third.setDestinationLat(47);
        next.setUnloadingDuration(15);
        all.add(third);
        subject.reconcile();
        assertEquals(2, stored.size());
        EmptyTripLink first = stored.get(0), second = stored.get(1);
        subject.generate(first);
        subject.generate(second);
        assertEquals("PENDING", second.getStatus());
        subject.reconcile();
        subject.generate(second);
        assertEquals(time("16:00"), third.getDepartureStart());
        assertEquals(time("18:00"), third.getArrivalStart());
        assertEquals("DONE", second.getStatus());
        subject.reconcile();
        assertEquals(2, stored.size());
        assertEquals("DONE", first.getStatus());
        assertEquals("DONE", second.getStatus());
    }

    private void overlappingDashdoc() {
        previous.getService().setExternalSource("DASHDOC");
        previous.setSegmentUid("previous");
        next.setDepartureStart(time("09:00"));
        next.setArrivalStart(time("12:00"));
    }

    @Test
    void loadedTripsTouchingAtTheBoundaryRemainEligible() {
        next.setDepartureStart(time("10:00"));

        reconcile();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void overlappingTripsRetireExistingEmptyTripUnlessEnriched(boolean enriched) {
        EmptyTripLink link = reconcile();
        Route empty = generated(link);
        if (enriched) empty.setWaypoints(List.of(new Position(45, 4)));
        next.setDepartureStart(time("09:59"));

        subject.reconcile();

        if (enriched) {
            assertEquals("FAILED", link.getStatus());
            assertTrue(link.getWarning().contains("obsolète"));
            verify(transports, never()).delete(anyLong());
        } else {
            assertTrue(stored.isEmpty());
            verify(transports).delete(100L);
        }
        verifyNoInteractions(routing);
    }

    @Test
    void overlapIntroducedAfterReconciliationPreventsGeneration() {
        EmptyTripLink link = reconcile();
        next.setDepartureStart(time("09:59"));

        subject.generate(link);

        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("chevauchent"));
        verifyNoInteractions(routing, transports);
    }

    @Test
    void equalizedEndpointsRemoveTheNowUnnecessaryAutomaticTrip() {
        EmptyTripLink link = reconcile();
        generated(link);
        next.setOriginLat(previous.getDestinationLat()); next.setOriginLng(previous.getDestinationLng());
        subject.reconcile();
        verify(transports).delete(100L);
        assertTrue(stored.isEmpty());
        verifyNoInteractions(routing);
    }

    @Test
    void doesNotConnectToAnIntermediatePortionOfAMultidaySegment() {
        Route continuation = loaded(3, 12, "15:00", "16:00");
        continuation.setService(next.getService());
        continuation.setSegmentUid("next");
        next.setDepartureStart(next.getDepartureStart().minusDays(1));
        all.add(continuation);
        subject.reconcile();
        assertTrue(stored.isEmpty());
    }

    @Test
    void distinguishesNullAndEmptySegmentIdsWhenIndexingPortions() {
        Route unrelated = loaded(3, previous.getService().getId(), "11:00", "12:00");
        unrelated.setDriverId(9L);
        unrelated.setSegmentUid("");
        all.add(unrelated);

        assertNotNull(reconcile());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void excludesIntermediatePortionsEvenWhenAnotherDriverOwnsTheOtherPortion(boolean previousSegment) {
        Route boundary = previousSegment ? previous : next;
        Route other = loaded(3, boundary.getService().getId(), previousSegment ? "09:30" : "12:00",
            previousSegment ? "09:45" : "12:30");
        other.setDriverId(9L);
        other.setSegmentUid(boundary.getSegmentUid());
        all.add(other);

        subject.reconcile();

        assertTrue(stored.isEmpty());
    }

    @Test
    void equalDepartureTimesDoNotMakeAPortionIntermediate() {
        Route other = loaded(3, next.getService().getId(), "12:45", "14:00");
        other.setDriverId(9L);
        other.setSegmentUid(next.getSegmentUid());
        all.add(other);

        assertNotNull(reconcile());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void detectsEmptyTripsTouchingEitherIntervalBoundary(boolean atNextDeparture) {
        OffsetDateTime boundary = atNextDeparture ? next.getDepartureStart() : previous.getArrivalStart();
        Route manual = loaded(3, 13, "11:00", "12:00");
        manual.setEmptyTrip(true);
        manual.setDepartureStart(boundary);
        manual.setArrivalStart(boundary);
        all.add(manual);
        EmptyTripLink link = reconcile();
        clearInvocations(routes);

        subject.generate(link);

        assertEquals("FAILED", link.getStatus());
        verify(routes).existsConflictingEmptyTrip(false, next.getService().getId(), next.getDriverId(), next.getTractorId(),
            next.getDepartureStart(), previous.getArrivalStart());
        verify(routes, never()).findAll();
    }

    @Test
    void preservesExistingManualEmptyTripsInsteadOfCreatingDuplicates() {
        Route manual = loaded(3, 13, "11:00", "12:00"); manual.setEmptyTrip(true);
        all.add(manual);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("existe déjà"));
        verifyNoInteractions(routing, transports);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deletesObsoleteAutomaticTripsUnlessEnriched(boolean enriched) {
        EmptyTripLink link = reconcile();
        Route empty = generated(link);
        if (enriched) empty.setWaypoints(List.of(new Position(45, 4)));
        next.setTractorId(9L);
        subject.reconcile();
        if (enriched) {
            assertEquals("FAILED", link.getStatus());
            assertEquals(1, stored.size());
            verify(transports, never()).delete(anyLong());
        } else {
            assertTrue(stored.isEmpty());
            verify(transports).delete(100L);
        }
    }

    @Test
    void retainsObsoleteAutomaticTripContainingAnEventAfterSourceDeletion() {
        EmptyTripLink link = reconcile();
        generated(link);
        when(events.existsByRouteIdIn(List.of(3L))).thenReturn(true);
        all.remove(previous);
        subject.reconcile();
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("obsolète"));
        verify(transports, never()).delete(anyLong());
    }

    @Test
    void doesNotRecalculateAnEnrichedTripWhenEndpointsChange() {
        EmptyTripLink link = reconcile();
        generated(link).setWaypoints(List.of(new Position(45, 4)));
        previous.setDestinationLat(46);
        subject.reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        verifyNoInteractions(routing, transports);
    }

    @Test
    void refusesToCreateAnEmptyTripCrossingMidnight() {
        previous.setDepartureStart(time("00:00")); previous.setArrivalStart(time("00:10"));
        next.setDepartureStart(time("00:45"));
        loading(time("00:30"));
        gps.setDuration(86400);
        EmptyTripLink link = reconcile();
        subject.generate(link);
        assertEquals("FAILED", link.getStatus());
        assertTrue(link.getWarning().contains("plusieurs journées"));
        verifyNoInteractions(transports);
    }

    @Test
    void warningsAppearOnlyOnTheGeneratedEmptyTrip() {
        EmptyTripLink link = reconcile();
        Route empty = generated(link);
        link.setWarning("Retard"); link.setLastError("GPS indisponible");
        when(links.findWarnings(anyList(), anyList())).thenReturn(List.of(link));
        var result = subject.warningsFor(all);
        assertFalse(result.containsKey(previous.getId()));
        assertFalse(result.containsKey(next.getId()));
        assertTrue(result.get(empty.getId()).contains("Retard"));
        assertTrue(result.get(empty.getId()).stream().anyMatch(text -> text.contains("GPS indisponible")));
    }

    @Test
    void warningsRemainOnLoadedRoutesWhenNoEmptyTripWasGenerated() {
        EmptyTripLink link = reconcile();
        link.setWarning("Liaison non générée");
        when(links.findWarnings(anyList(), anyList())).thenReturn(List.of(link));

        var result = subject.warningsFor(all);

        assertEquals(List.of("Liaison non générée"), result.get(previous.getId()));
        assertEquals(List.of("Liaison non générée"), result.get(next.getId()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Arrivée à vide après l'heure minimale de chargement : départ décalé après le déchargement précédent.",
        "Arrivée à vide après l'heure limite de chargement : départ décalé après le déchargement précédent.",
        "Départ du trajet suivant décalé après le déchargement, la liaison à vide et le chargement.",
        "Chevauchement corrigé : départ décalé.",
        "Chevauchement non corrigé : le décalage nécessite plusieurs journées.",
        "Chevauchement non corrigé : seuls les trajets Dashdoc sont concernés.",
        "Liaison à vide non générée : les trajets en charge se chevauchent."
    })
    void suppressedPersistedWarningsAreHiddenFromAllRoutes(String warning) {
        EmptyTripLink link = reconcile();
        Route empty = generated(link);
        link.setResolvesOverlap(true);
        link.setWarning(warning);
        when(links.findWarnings(anyList(), anyList())).thenReturn(List.of(link));

        assertTrue(subject.warningsFor(all).isEmpty());
        link.setLastError("GPS indisponible");
        var result = subject.warningsFor(all);
        assertEquals(List.of("Liaison à vide DONE : GPS indisponible"), result.get(empty.getId()));
        assertEquals(List.of("Liaison à vide DONE : GPS indisponible"), result.get(next.getId()));
    }

    @Test
    void adjustedRouteIdsComeFromCompletedShiftedLinks() {
        when(links.findShiftedRouteIds(List.of(previous.getId(), next.getId())))
            .thenReturn(List.of(next.getId()));

        assertEquals(java.util.Set.of(next.getId()), subject.shiftedRouteIds(List.of(previous, next)));
        assertTrue(subject.shiftedRouteIds(List.of()).isEmpty());
    }

    private EmptyTripLink reconcile() {
        subject.reconcile();
        assertEquals(1, stored.size());
        return stored.getFirst();
    }

    private Route generated(EmptyTripLink link) {
        Route empty = loaded(3, 100, "11:00", "12:00");
        empty.setEmptyTrip(true);
        empty.setDurationSeconds(3600L);
        empty.setOriginLat(previous.getDestinationLat()); empty.setOriginLng(previous.getDestinationLng());
        empty.setDestinationLat(next.getOriginLat()); empty.setDestinationLng(next.getOriginLng());
        all.add(empty);
        link.setGeneratedServiceId(100L); link.setStatus("DONE");
        return empty;
    }

    private void loading(OffsetDateTime target) {
        loading(target, null);
    }

    private void loading(OffsetDateTime target, OffsetDateTime end) {
        when(snapshots.latest("dashdoc")).thenReturn(Map.of("next",
            new SegmentTiming("next", 0, time("14:00"), RouteTimeMode.ARRIVAL, target, end, null, false, false)));
    }

    private Route loaded(long id, long serviceId, String start, String end) {
        Service service = new Service(); service.setId(serviceId);
        Route route = new Route(); route.setId(id); route.setService(service);
        route.setDriverId(1L); route.setTractorId(2L);
        route.setDepartureStart(time(start)); route.setArrivalStart(time(end));
        return route;
    }

    private OffsetDateTime time(String time) {
        return OffsetDateTime.parse("2026-12-16T" + time + ":00+01:00");
    }
}
