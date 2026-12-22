package com.optiroute.backend.service.dashdoc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.controller.transport.DashdocWebhookController;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.TransportFacadeService;

@EnabledIfEnvironmentVariable(named = "DASHDOC_WEBHOOK_TEST_URL",
    matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/dashdoc_webhook_test")
class DashdocWebhookPostgresTest {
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
