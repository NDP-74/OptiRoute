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

    private TransportRouteSegment segment(List<Position> waypoints) {
        return new TransportRouteSegment(new TransportRequest("Mission", 1L, 20L, null, null, false,
            null, null, null, null, "Départ", null, 48, 2, "Arrivée", null, 46, 4,
            null, null, waypoints), new RouteDto(), true);
    }
}
