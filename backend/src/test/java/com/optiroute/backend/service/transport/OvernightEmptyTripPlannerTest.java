package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.driver.DriverType;

class OvernightEmptyTripPlannerTest {
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final PlanningSettingsService settings = mock(PlanningSettingsService.class);
    private final RouteOptimizationService routing = mock(RouteOptimizationService.class);
    private final TransportRoutePlanner planner = mock(TransportRoutePlanner.class);
    private final OvernightEmptyTripPlanner subject = new OvernightEmptyTripPlanner(
        drivers, settings, new RouteRequestFactory(), routing, planner);
    private final Driver driver = new Driver();
    private final Route previous = new Route();
    private final OffsetDateTime available = time("2026-12-16T18:00:00+01:00");
    private final TransportRequest base = new TransportRequest("Vide", 1L, 2L, null, null, true,
        null, "MANUAL", available, RouteTimeMode.DEPARTURE, "A", null, 0, 0,
        "B", null, 0, 2, BigDecimal.ZERO, new ServiceTiming(0, 0, null, null, null, null), null);

    @BeforeEach
    void setUp() {
        previous.setDriverId(1L);
        previous.setDestinationLat(0); previous.setDestinationLng(0);
        driver.setLocationLabel("Dépôt");
        driver.setLocationLatitude(BigDecimal.ZERO);
        driver.setLocationLongitude(BigDecimal.valueOf(0.1));
        when(drivers.findById(1L)).thenReturn(Optional.of(driver));
        when(settings.current()).thenReturn(new PlanningSettingsService.PlanningSettingsValues(
            LocalTime.of(5, 0), LocalTime.of(20, 0), 50));
        RouteDto route = new RouteDto(); route.setType(GpsModeType.FASTEST); route.setDuration(3600);
        RoutesResponse response = new RoutesResponse(); response.setRoutes(List.of(route));
        when(routing.calculateRoute(any(), eq(GpsModeType.FASTEST))).thenReturn(response);
        when(planner.planAsLongHaul(any(), any(), any())).thenAnswer(call -> {
            TransportRequest request = call.getArgument(0);
            TransportRequest arrival = new TransportRequest(request.name(), request.driverId(), request.tractorId(),
                request.semiTrailerId(), null, true, null, "MANUAL", request.serviceTiming().arrivalStart(),
                RouteTimeMode.ARRIVAL, request.originName(), request.originAddress(), request.originLat(), request.originLng(),
                request.destinationName(), request.destinationAddress(), request.destinationLat(), request.destinationLng(),
                request.revenue(), request.serviceTiming(), null);
            return List.of(new TransportRouteSegment(arrival, call.getArgument(1), true));
        });
    }

    @Test
    void regionalReturnsAfterUnloadingAndTargetsMinimumLoading() {
        driver.setDriverType(DriverType.REGIONAL);
        var segments = plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00");
        assertEquals(2, segments.size());
        assertEquals(available, segments.getFirst().request().routeTime());
        assertEquals("Dépôt", segments.getFirst().request().destinationName());
        assertEquals(RouteTimeMode.ARRIVAL, segments.getLast().request().timeMode());
        assertEquals(time("2026-12-17T09:00:00+01:00"), segments.getLast().request().routeTime());
    }

    @Test
    void regionalStillReturnsToParkingWhenTheLoadedLocationsAreIdentical() {
        driver.setDriverType(DriverType.REGIONAL);
        TransportRequest samePlace = new TransportRequest(base.name(), base.driverId(), base.tractorId(), null, null,
            true, null, "MANUAL", available, RouteTimeMode.DEPARTURE, "A", null, 0, 0,
            "A", null, 0, 0, BigDecimal.ZERO, base.serviceTiming(), null);
        var segments = subject.plan(samePlace, previous, available, time("2026-12-17T09:00:00+01:00"),
            time("2026-12-17T10:00:00+01:00"), GpsModeType.FASTEST);
        assertEquals(2, segments.size());
        assertEquals("Dépôt", segments.getFirst().request().destinationName());
        assertEquals("Dépôt", segments.getLast().request().originName());
    }

    @Test
    void unloadingMustFinishBeforeTheNextWindowEvenWhenNoTravelIsNeeded() {
        driver.setDriverType(DriverType.LONG_HAUL);
        TransportRequest samePlace = new TransportRequest(base.name(), base.driverId(), base.tractorId(), null, null,
            true, null, "MANUAL", available, RouteTimeMode.DEPARTURE, "A", null, 0, 0,
            "A", null, 0, 0, BigDecimal.ZERO, base.serviceTiming(), null);
        assertThrows(OvernightEmptyTripPlanner.Conflict.class, () -> subject.plan(samePlace, previous,
            time("2026-12-17T11:00:00+01:00"), time("2026-12-17T09:00:00+01:00"),
            time("2026-12-17T10:00:00+01:00"), GpsModeType.FASTEST));
    }

    @Test
    void regionalStartsAtDayStartIfItCanStillReachTheWindow() {
        driver.setDriverType(DriverType.REGIONAL);
        var segments = plan("2026-12-17T05:30:00+01:00", "2026-12-17T06:30:00+01:00");
        assertEquals(RouteTimeMode.DEPARTURE, segments.getLast().request().timeMode());
        assertEquals(time("2026-12-17T05:00:00+01:00"), segments.getLast().request().routeTime());
    }

    @Test
    void regionalStartsBeforeDayStartWhenNecessaryToMeetMaximum() {
        driver.setDriverType(DriverType.REGIONAL);
        var segments = plan("2026-12-17T05:15:00+01:00", "2026-12-17T05:45:00+01:00");
        assertEquals(RouteTimeMode.ARRIVAL, segments.getLast().request().timeMode());
        assertEquals(time("2026-12-17T04:45:00+01:00"),
            segments.getLast().request().routeTime().minusSeconds(segments.getLast().route().getDuration()));
    }

    @Test
    void shortDistanceUsesParkingOnlyWithinConfiguredDistance() {
        driver.setDriverType(DriverType.SHORT_DISTANCE);
        assertEquals(2, plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00").size());
        driver.setLocationLongitude(BigDecimal.ONE);
        plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00");
        verify(planner).planAsLongHaul(any(), any(), any());
    }

    @Test
    void longHaulUsesTheSharedMultiDayPlannerWithAvailabilityAndWindow() {
        driver.setDriverType(DriverType.LONG_HAUL);
        plan("2026-12-18T09:00:00+01:00", "2026-12-18T10:00:00+01:00");
        var request = org.mockito.ArgumentCaptor.forClass(TransportRequest.class);
        verify(planner).planAsLongHaul(request.capture(), any(), any());
        assertEquals(available, request.getValue().serviceTiming().departureStart());
        assertEquals(time("2026-12-18T09:00:00+01:00"), request.getValue().serviceTiming().arrivalStart());
        assertEquals(time("2026-12-18T10:00:00+01:00"), request.getValue().serviceTiming().arrivalEnd());
    }

    @Test
    void regionalWithoutParkingIsAReportedConflict() {
        driver.setDriverType(DriverType.REGIONAL);
        driver.setLocationLatitude(null);
        assertThrows(OvernightEmptyTripPlanner.Conflict.class,
            () -> plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00"));
    }

    @Test
    void planningConflictsAreDistinctFromRoutingFailures() {
        driver.setDriverType(DriverType.LONG_HAUL);
        doThrow(new TransportRoutePlanner.PlanningConflict("Planning impossible"))
            .when(planner).planAsLongHaul(any(), any(), any());
        assertThrows(OvernightEmptyTripPlanner.Conflict.class,
            () -> plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00"));
        when(routing.calculateRoute(any(), eq(GpsModeType.FASTEST)))
            .thenThrow(new IllegalStateException("GPS indisponible"));
        assertThrows(IllegalStateException.class,
            () -> plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00"));
    }

    @Test
    void regionalCannotDepartBeforeReturningToParking() {
        driver.setDriverType(DriverType.REGIONAL);
        RouteDto route = new RouteDto(); route.setType(GpsModeType.FASTEST); route.setDuration(12 * 3600);
        RoutesResponse response = new RoutesResponse(); response.setRoutes(List.of(route));
        when(routing.calculateRoute(any(), eq(GpsModeType.FASTEST))).thenReturn(response);
        assertThrows(OvernightEmptyTripPlanner.Conflict.class,
            () -> plan("2026-12-17T09:00:00+01:00", "2026-12-17T10:00:00+01:00"));
    }

    @Test
    void regionalMayDepartAfterReturningWhenTheLoadingWindowAllowsIt() {
        driver.setDriverType(DriverType.REGIONAL);
        when(routing.calculateRoute(any(), eq(GpsModeType.FASTEST))).thenAnswer(call -> {
            com.optiroute.backend.dto.request.route.RouteRequest request = call.getArgument(0);
            RouteDto route = new RouteDto(); route.setType(GpsModeType.FASTEST);
            route.setDuration(request.getDestination().getLng() == 0.1 ? 15 * 3600 : 3600);
            RoutesResponse response = new RoutesResponse(); response.setRoutes(List.of(route));
            return response;
        });
        var segments = plan("2026-12-17T09:00:00+01:00", "2026-12-17T11:00:00+01:00");
        assertEquals(RouteTimeMode.DEPARTURE, segments.getLast().request().timeMode());
        assertEquals(time("2026-12-17T09:00:00+01:00"), segments.getLast().request().routeTime());
    }

    private List<TransportRouteSegment> plan(String minimum, String maximum) {
        return subject.plan(base, previous, available, time(minimum), time(maximum), GpsModeType.FASTEST);
    }

    private static OffsetDateTime time(String value) {
        return OffsetDateTime.parse(value);
    }
}
