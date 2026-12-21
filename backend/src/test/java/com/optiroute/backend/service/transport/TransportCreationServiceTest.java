package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.optiroute.backend.dto.request.EventRequest;
import com.optiroute.backend.dto.request.transport.PendingEventRequest;
import com.optiroute.backend.dto.request.transport.RouteSegmentRequest;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.entity.event.PointOfInterest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.PointOfInterestRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.service.EventService;
import com.optiroute.backend.type.RouteTimeMode;

class TransportCreationServiceTest {
    private final ServiceRouteService serviceRoutes = mock(ServiceRouteService.class);
    private final RouteRepository routes = mock(RouteRepository.class);
    private final PointOfInterestRepository points = mock(PointOfInterestRepository.class);
    private final EventService events = mock(EventService.class);
    private final TransportCreationService subject = new TransportCreationService(serviceRoutes, routes, points, events);

    @Test
    void attachesLocatedEventsToTheirSegmentAndUnlocatedEventsToFirst() {
        Position waypoint = new Position(47, 3);
        waypoint.setEventId(-1L);
        var first = segment(List.of());
        var second = segment(List.of(waypoint));
        var segments = List.of(first, second);
        TransportRequest request = first.request();
        Service service = new Service();
        service.setId(7L);
        Route firstRoute = new Route();
        firstRoute.setId(10L);
        Route secondRoute = new Route();
        secondRoute.setId(11L);
        PointOfInterest point = new PointOfInterest();
        point.setLatitude(BigDecimal.valueOf(47));
        point.setLongitude(BigDecimal.valueOf(3));
        when(points.findById(5L)).thenReturn(Optional.of(point));
        when(serviceRoutes.create(request, segments)).thenReturn(service);
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(firstRoute, secondRoute));

        subject.create(request, segments, List.of(
            new PendingEventRequest(-1L, 3L, 5L, 20L, null, 15),
            new PendingEventRequest(-2L, 4L, null, 20L, null, 0)));

        verify(events).createForPlannedRoute(new EventRequest(7L, 11L, 3L, 5L, 20L, null, 15));
        verify(events).createForPlannedRoute(new EventRequest(7L, 10L, 4L, null, 20L, null, 0));
        verifyNoMoreInteractions(events);
    }

    @Test
    void rejectsMovedOrMissingEventLocationsBeforeSaving() {
        Position waypoint = new Position(47, 3);
        waypoint.setEventId(-1L);
        var segment = segment(List.of(waypoint));
        PointOfInterest point = new PointOfInterest();
        point.setLatitude(BigDecimal.valueOf(48));
        point.setLongitude(BigDecimal.valueOf(3));
        when(points.findById(5L)).thenReturn(Optional.of(point));
        var event = new PendingEventRequest(-1L, 3L, 5L, 20L, null, 0);

        assertThrows(TransportPlanningException.class, () -> subject.create(segment.request(), List.of(segment), List.of(event)));
        assertThrows(TransportPlanningException.class, () -> subject.create(segment.request(), List.of(segment(List.of())), List.of(event)));
        verifyNoInteractions(serviceRoutes, events);
    }

    @Test
    void rejectsDuplicateDraftIdentifiers() {
        var segment = segment(List.of());
        var event = new PendingEventRequest(-1L, 3L, null, 20L, null, 0);
        assertThrows(TransportPlanningException.class,
            () -> subject.create(segment.request(), List.of(segment), List.of(event, event)));
        verifyNoInteractions(serviceRoutes, events);
    }

    @Test
    void rollsBackCreationWhenEventPersistenceFails() {
        var segment = segment(List.of());
        var event = new PendingEventRequest(-1L, 3L, null, 20L, null, 0);
        var service = new Service();
        service.setId(7L);
        var route = new Route();
        route.setId(10L);
        when(serviceRoutes.create(segment.request(), List.of(segment))).thenReturn(service);
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(route));
        doThrow(new IllegalArgumentException("Invalid event"))
            .when(events).createForPlannedRoute(new EventRequest(7L, 10L, 3L, null, 20L, null, 0));
        var manager = mock(PlatformTransactionManager.class);
        var status = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(status);
        var factory = new ProxyFactory(subject);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        var proxy = (TransportCreationService) factory.getProxy();

        assertThrows(IllegalArgumentException.class, () -> proxy.create(segment.request(), List.of(segment), List.of(event)));

        verify(manager).rollback(status);
        verify(manager, never()).commit(status);
    }

    @Test
    void updateReplansAndAttachesDraftsAlongsideExistingEvents() {
        Position existing = new Position(48, 2);
        existing.setEventId(101L);
        Position waypoint = new Position(47, 3);
        waypoint.setEventId(-1L);
        var first = segment(List.of(existing));
        var second = segment(List.of(waypoint));
        var segments = List.of(first, second);
        var draft = new PendingEventRequest(-1L, 3L, 5L, 20L, null, 15);
        var unlocated = new PendingEventRequest(-2L, 4L, null, 20L, null, 0);
        var point = new PointOfInterest();
        point.setLatitude(BigDecimal.valueOf(47));
        point.setLongitude(BigDecimal.valueOf(3));
        var service = new Service();
        service.setId(7L);
        var firstRoute = new Route();
        firstRoute.setId(10L);
        var secondRoute = new Route();
        secondRoute.setId(11L);
        when(points.findById(5L)).thenReturn(Optional.of(point));
        when(serviceRoutes.updateWithEventDeletions(7L, first.request(), segments, List.of(102L))).thenReturn(service);
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(firstRoute, secondRoute));

        subject.update(7L, first.request(), segments, List.of(draft, unlocated), List.of(102L));

        verify(events).createForPlannedRoute(new EventRequest(7L, 11L, 3L, 5L, 20L, null, 15));
        verify(events).createForPlannedRoute(new EventRequest(7L, 10L, 4L, null, 20L, null, 0));
    }

    @Test
    void segmentUpdatePersistsDraftsAfterTheRouteAndAllowsPointsWithoutCoordinates() {
        var draft = new PendingEventRequest(-1L, 3L, 5L, 20L, null, 15);
        var point = new PointOfInterest();
        var route = new Route();
        route.setId(10L);
        var request = new RouteSegmentRequest(1L, 20L, null, false,
            java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00"), RouteTimeMode.DEPARTURE,
            "A", null, 48, 2, "B", null, 46, 4, List.of(), new RouteDto(), false, List.of(101L), List.of(draft), null, null);
        when(points.findById(5L)).thenReturn(Optional.of(point));
        when(serviceRoutes.updateRoute(7L, 10L, request)).thenReturn(route);

        subject.updateRoute(7L, 10L, request);

        var order = inOrder(serviceRoutes, events);
        order.verify(serviceRoutes).updateRoute(7L, 10L, request);
        order.verify(events).createForPlannedRoute(new EventRequest(7L, 10L, 3L, 5L, 20L, null, 15));
    }

    @Test
    void segmentUpdatePersistsLocatedDraftOnlyWithMatchingRecalculatedWaypoint() {
        var draft = new PendingEventRequest(-1L, 3L, 5L, 20L, null, 15);
        var point = new PointOfInterest();
        point.setLatitude(BigDecimal.valueOf(47));
        point.setLongitude(BigDecimal.valueOf(3));
        var waypoint = new Position(47, 3);
        waypoint.setEventId(-1L);
        var route = new Route();
        route.setId(10L);
        var time = java.time.OffsetDateTime.parse("2026-10-30T10:00:00+01:00");
        var request = new RouteSegmentRequest(1L, 20L, null, false, time, RouteTimeMode.DEPARTURE,
            "A", null, 48, 2, "B", null, 46, 4, List.of(waypoint), new RouteDto(), true, List.of(101L), List.of(draft), null, null);
        var stale = new RouteSegmentRequest(1L, 20L, null, false, time, RouteTimeMode.DEPARTURE,
            "A", null, 48, 2, "B", null, 46, 4, List.of(waypoint), new RouteDto(), false, List.of(101L), List.of(draft), null, null);
        when(points.findById(5L)).thenReturn(Optional.of(point));
        when(serviceRoutes.updateRoute(7L, 10L, request)).thenReturn(route);

        assertThrows(TransportPlanningException.class, () -> subject.updateRoute(7L, 10L, stale));
        subject.updateRoute(7L, 10L, request);

        verify(events).createForPlannedRoute(new EventRequest(7L, 10L, 3L, 5L, 20L, null, 15));
        verify(serviceRoutes, never()).updateRoute(7L, 10L, stale);
    }

    @Test
    void updateRejectsLocatedDraftWithoutRecalculationAndRollsBackOnEventFailure() {
        var draft = new PendingEventRequest(-1L, 3L, 5L, 20L, null, 15);
        var point = new PointOfInterest();
        point.setLatitude(BigDecimal.valueOf(47));
        point.setLongitude(BigDecimal.valueOf(3));
        var waypoint = new Position(47, 3);
        waypoint.setEventId(-1L);
        var segment = segment(List.of(waypoint));
        when(points.findById(5L)).thenReturn(Optional.of(point));

        assertThrows(TransportPlanningException.class,
            () -> subject.update(7L, segment.request(), null, List.of(draft), List.of()));
        verifyNoInteractions(serviceRoutes, events);

        var service = new Service();
        service.setId(7L);
        var route = new Route();
        route.setId(10L);
        when(serviceRoutes.updateWithEventDeletions(7L, segment.request(), List.of(segment), List.of())).thenReturn(service);
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(route));
        doThrow(new IllegalArgumentException("Invalid event"))
            .when(events).createForPlannedRoute(new EventRequest(7L, 10L, 3L, 5L, 20L, null, 15));
        var manager = mock(PlatformTransactionManager.class);
        var status = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(status);
        var factory = new ProxyFactory(subject);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        var proxy = (TransportCreationService) factory.getProxy();

        assertThrows(IllegalArgumentException.class,
            () -> proxy.update(7L, segment.request(), List.of(segment), List.of(draft), List.of()));
        verify(manager).rollback(status);
        verify(manager, never()).commit(status);
    }

    private TransportRouteSegment segment(List<Position> waypoints) {
        return new TransportRouteSegment(new TransportRequest("Mission", 1L, 20L, null, null, false,
            null, null, null, null, "Départ", null, 48, 2, "Arrivée", null, 46, 4,
            null, null, waypoints), new RouteDto(), true);
    }
}
