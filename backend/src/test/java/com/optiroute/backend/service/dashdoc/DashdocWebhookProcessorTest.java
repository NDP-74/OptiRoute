package com.optiroute.backend.service.dashdoc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.DashdocRecalculationRequiredException;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.ServiceRouteService;
import com.optiroute.backend.service.transport.TransportFacadeService;
import com.optiroute.backend.type.RouteTimeMode;

class DashdocWebhookProcessorTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final DashdocTransportMapper mapper = mock(DashdocTransportMapper.class);
    private final ServiceRepository services = mock(ServiceRepository.class);
    private final RouteRepository routes = mock(RouteRepository.class);
    private final TransportFacadeService facade = mock(TransportFacadeService.class);
    private final ServiceRouteService serviceRoutes = mock(ServiceRouteService.class);
    private final DashdocWebhookProcessor processor = new DashdocWebhookProcessor(jdbc, transactions,
        new ObjectMapper(), mapper, services, routes, mock(DriverRepository.class),
        mock(TractorRepository.class), mock(SemiTrailerRepository.class), facade, serviceRoutes);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        doAnswer(invocation -> {
            TransactionCallback<?> action = invocation.getArgument(0);
            return action.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        }).when(transactions).execute(any());
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any())).thenReturn(0);
    }

    @Test
    void assignedCreatesTransport() throws Exception {
        job("transport.assigned");
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of());
        TransportRequest request = mock(TransportRequest.class);
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45))).thenReturn(request);

        processor.processNext();

        verify(facade).createTransport(request);
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
    }

    @Test
    void updateForUnknownTransportDoesNotCreateIt() throws Exception {
        job("transport.updated");
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of());

        processor.processNext();

        verifyNoInteractions(mapper, facade);
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
    }

    @Test
    void deleteRemovesExistingServicesAndSupersedesEarlierJobs() throws Exception {
        job("transport.deleted");
        Service service = new Service();
        service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));

        processor.processNext();

        verify(facade).deleteTransport(7L);
        verify(jdbc).update(contains("status = 'SUPERSEDED'"), eq("uid"), any(), eq(42L));
    }

    @Test
    void assignmentMappingFailureRemainsPendingForRetry() throws Exception {
        job("transport.assigned");
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of());
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenThrow(new DashdocTransportMappingException("Conducteur introuvable"));

        processor.processNext();

        verify(jdbc).update(contains("attempts = attempts + 1"), eq("Conducteur introuvable"), eq(42L));
        verify(facade, never()).createTransport(any());
    }

    @Test
    void changedTimesReuseExistingRoutes() throws Exception {
        var departure = OffsetDateTime.parse("2026-11-20T08:00:00Z");
        existingTransport(departure, 45.0);
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenReturn(request(departure.plusHours(1), 45.0));

        processor.processNext();

        verify(serviceRoutes).updateDashdocWithoutRouting(eq(7L), any(), eq(true), eq(departure));
        verify(facade, never()).updateTransport(anyLong(), any());
    }

    @Test
    void changedCoordinatesRecalculateRoutes() throws Exception {
        var departure = OffsetDateTime.parse("2026-11-20T08:00:00Z");
        existingTransport(departure, 45.0);
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenReturn(request(departure, 46.0));

        processor.processNext();

        verify(facade).updateTransport(eq(7L), any());
        verifyNoInteractions(serviceRoutes);
    }

    @Test
    void incompatibleTimeShiftRecalculatesRoutes() throws Exception {
        var departure = OffsetDateTime.parse("2026-11-20T08:00:00Z");
        existingTransport(departure, 45.0);
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenReturn(request(departure.plusHours(1), 45.0));
        doThrow(new DashdocRecalculationRequiredException("Dépassement de la coupure"))
            .when(serviceRoutes).updateDashdocWithoutRouting(eq(7L), any(), eq(true), eq(departure));

        processor.processNext();

        verify(facade).updateTransport(eq(7L), any());
    }

    @Test
    void otherPlanningFailuresDoNotTriggerRecalculation() throws Exception {
        var departure = OffsetDateTime.parse("2026-11-20T08:00:00Z");
        existingTransport(departure, 45.0);
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenReturn(request(departure.plusHours(1), 45.0));
        doThrow(new TransportPlanningException("Trajet sans horaires"))
            .when(serviceRoutes).updateDashdocWithoutRouting(eq(7L), any(), eq(true), eq(departure));

        processor.processNext();

        verify(facade, never()).updateTransport(anyLong(), any());
        verify(jdbc).update(contains("attempts = attempts + 1"), eq("Trajet sans horaires"), eq(42L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void removingAnIntermediateSegmentRecalculatesRoutes() throws Exception {
        var departure = OffsetDateTime.parse("2026-11-20T08:00:00Z");
        existingTransport(departure, 45.0);
        job("transport.updated", """
            {"type":"transport.updated","data":{"uid":"uid","segments":[
              {"uid":"first","scheduled_start":"2026-11-20T08:00:00Z"},
              {"uid":"last"}]}}
            """);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any())).thenReturn(List.of("""
            {"data":{"segments":[{"uid":"first","scheduled_start":"2026-11-20T08:00:00Z"},
                                  {"uid":"removed"},{"uid":"last"}]}}
            """));
        when(mapper.mapWebhook(any(), anyList(), anyList(), anyList(), eq(45), eq(45)))
            .thenReturn(request(departure, 45.0));

        processor.processNext();

        verify(facade).updateTransport(eq(7L), any());
    }

    private void existingTransport(OffsetDateTime departure, double originLat) throws Exception {
        job("transport.updated");
        Service service = new Service();
        service.setId(7L);
        service.setDepartureStart(departure);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        Route route = new Route();
        route.setId(9L);
        route.setDepartureStart(departure);
        route.setOriginLat(originLat);
        route.setOriginLng(4.0);
        route.setDestinationLat(48.0);
        route.setDestinationLng(2.0);
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(route));
    }

    private TransportRequest request(OffsetDateTime departure, double originLat) {
        return new TransportRequest("Transport", 1L, 2L, null, null, false, "uid", "DASHDOC",
            departure, RouteTimeMode.DEPARTURE, "Origine", null, originLat, 4.0,
            "Destination", null, 48.0, 2.0, null,
            new ServiceTiming(45, 45, departure, null, null, null), List.of());
    }

    @SuppressWarnings("unchecked")
    private void job(String type) throws Exception {
        job(type, "{\"type\":\"" + type + "\",\"data\":{\"uid\":\"uid\"}}");
    }

    @SuppressWarnings("unchecked")
    private void job(String type, String payload) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(42L);
        when(row.getString("transport_uid")).thenReturn("uid");
        when(row.getObject("event_created", OffsetDateTime.class))
            .thenReturn(OffsetDateTime.parse("2026-11-20T08:00:00Z"));
        when(row.getString("payload")).thenReturn(payload);
        when(row.getString("event_type")).thenReturn(type);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(invocation ->
            List.of(((RowMapper<?>) invocation.getArgument(1)).mapRow(row, 0)));
    }
}
