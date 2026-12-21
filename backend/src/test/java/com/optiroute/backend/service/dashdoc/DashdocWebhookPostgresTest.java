package com.optiroute.backend.service.dashdoc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.controller.transport.DashdocWebhookController;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.ServiceRouteService;
import com.optiroute.backend.service.transport.TransportFacadeService;
import com.optiroute.backend.type.RouteTimeMode;

@EnabledIfEnvironmentVariable(named = "DASHDOC_WEBHOOK_TEST_URL",
    matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/dashdoc_webhook_test")
class DashdocWebhookPostgresTest {
    @Test
    void timeShiftCanCommitInTheWebhookTransaction() {
        var dataSource = new DriverManagerDataSource(System.getenv("DASHDOC_WEBHOOK_TEST_URL"),
            System.getenv("DASHDOC_WEBHOOK_TEST_USER"), System.getenv("DASHDOC_WEBHOOK_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var manager = new DataSourceTransactionManager(dataSource);
        var services = mock(ServiceRepository.class);
        var routes = mock(RouteRepository.class);
        var planningSettings = mock(com.optiroute.backend.service.transport.PlanningSettingsService.class);
        when(planningSettings.current()).thenReturn(new com.optiroute.backend.service.transport.PlanningSettingsService.PlanningSettingsValues(
            java.time.LocalTime.of(5, 0), java.time.LocalTime.of(20, 0), 50));
        var target = new ServiceRouteService(services, routes, mock(EventRepository.class),
            mock(TractorRepository.class), mock(SemiTrailerRepository.class), planningSettings);
        var proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        var proxy = (ServiceRouteService) proxyFactory.getProxy();
        var departure = OffsetDateTime.parse("2026-11-20T17:00:00+01:00");
        var service = new Service();
        var route = new Route();
        route.setService(service);
        route.setDepartureStart(departure);
        route.setArrivalStart(departure.plusHours(2));
        when(services.findById(7L)).thenReturn(Optional.of(service));
        when(routes.findByServiceIdOrderByIdAsc(7L)).thenReturn(List.of(route));
        when(routes.requestEmptyTripRefresh()).thenReturn(1);
        var request = new TransportRequest("Transport", 1L, 2L, null, null, false, "uid", "DASHDOC",
            departure.plusHours(2), RouteTimeMode.DEPARTURE, "Origine", null, 45, 4,
            "Destination", null, 48, 2, null,
            new ServiceTiming(45, 45, departure.plusHours(2), null, null, departure.plusHours(6)), List.of());
        long id = Math.abs(UUID.randomUUID().getMostSignificantBits() / 2);
        try {
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                proxy.updateDashdocWithoutRouting(7L, request, true, departure);
                jdbc.update("""
                    insert into dashdoc_webhook_event
                      (id, transport_uid, event_created, payload, status, attempts, next_attempt)
                    values (?, 'fallback-test', current_timestamp, '{}', 'DONE', 0, current_timestamp)
                    """, id);
            });
            assertEquals(1, jdbc.queryForObject("select count(*) from dashdoc_webhook_event where id = ?",
                Integer.class, id));
        } finally {
            jdbc.update("delete from dashdoc_webhook_event where id = ?", id);
        }
    }

    @Test
    void retriesFailuresAndProcessesDeletionBeforeAnUnresolvedAssignment() {
        var dataSource = new DriverManagerDataSource(System.getenv("DASHDOC_WEBHOOK_TEST_URL"),
            System.getenv("DASHDOC_WEBHOOK_TEST_USER"), System.getenv("DASHDOC_WEBHOOK_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var objectMapper = new ObjectMapper();
        var mapper = mock(DashdocTransportMapper.class);
        var services = mock(ServiceRepository.class);
        var facade = mock(TransportFacadeService.class);
        var processor = new DashdocWebhookProcessor(jdbc, new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
            objectMapper, mapper, mock(DashdocSnapshotService.class), services, mock(DriverRepository.class),
            mock(TractorRepository.class), mock(SemiTrailerRepository.class), facade, mock(DashdocWebhookQueueState.class),
            mock(com.optiroute.backend.service.transport.EmptyTripProcessor.class));
        var controller = new DashdocWebhookController("test", objectMapper, jdbc);
        String uid = UUID.randomUUID().toString();
        long first = Math.abs(UUID.randomUUID().getMostSignificantBits() / 2);
        long second = first + 1;
        long stale = first + 2;
        try {
            when(services.findAllByExternalSourceAndExternalId("DASHDOC", uid)).thenReturn(List.of());
            when(mapper.mapSegments(any(), anyList(), anyList(), anyList()))
                .thenThrow(new DashdocTransportMappingException("Conducteur introuvable"));
            String assigned = """
                {"type":"transport.updated","webhook_event_pk":%d,
                 "created":"2026-11-20T08:00:00Z","data":{"uid":"%s"}}
                """.formatted(first, uid);
            controller.receive("test", assigned);
            controller.receive("test", assigned);
            assertEquals(1, jdbc.queryForObject("select count(*) from dashdoc_webhook_event where id = ?",
                Integer.class, first));

            processor.processNext();
            assertEquals("PENDING", jdbc.queryForObject("select status from dashdoc_webhook_event where id = ?",
                String.class, first));
            assertEquals(1, jdbc.queryForObject("select attempts from dashdoc_webhook_event where id = ?",
                Integer.class, first));

            controller.receive("test", """
                {"type":"transport.deleted","webhook_event_pk":%d,
                 "created":"2026-11-20T09:00:00Z","data":{"uid":"%s"}}
                """.formatted(second, uid));
            processor.processNext();
            assertEquals("IGNORED", jdbc.queryForObject("select status from dashdoc_webhook_event where id = ?",
                String.class, first));
            assertEquals("Événement ignoré : remplacé par un événement plus récent. Dernière erreur : Conducteur introuvable",
                jdbc.queryForObject("select last_error from dashdoc_webhook_event where id = ?", String.class, first));
            assertEquals("DONE", jdbc.queryForObject("select status from dashdoc_webhook_event where id = ?",
                String.class, second));
            controller.receive("test", """
                {"type":"transport.updated","webhook_event_pk":%d,
                 "created":"2026-11-20T07:00:00Z","data":{"uid":"%s"}}
                """.formatted(stale, uid));
            processor.processNext();
            assertEquals("IGNORED", jdbc.queryForObject("select status from dashdoc_webhook_event where id = ?",
                String.class, stale));
            verify(facade, never()).createTransport(any());
        } finally {
            jdbc.update("delete from dashdoc_webhook_event where id in (?, ?, ?)", first, second, stale);
        }
    }
}
