package com.optiroute.backend.service.dashdoc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.TransportFacadeService;
import com.optiroute.backend.service.transport.EmptyTripProcessor;

class DashdocWebhookProcessorTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final DashdocTransportMapper mapper = mock(DashdocTransportMapper.class);
    private final ServiceRepository services = mock(ServiceRepository.class);
    private final TransportFacadeService facade = mock(TransportFacadeService.class);
    private final EmptyTripProcessor emptyTrips = mock(EmptyTripProcessor.class);
    private final DashdocWebhookQueueState queueState = mock(DashdocWebhookQueueState.class);
    private final DashdocWebhookProcessor processor = new DashdocWebhookProcessor(jdbc, transactions,
        new ObjectMapper(), mapper, mock(DashdocSnapshotService.class), services, mock(DriverRepository.class),
        mock(TractorRepository.class), mock(SemiTrailerRepository.class), facade, queueState, emptyTrips);

    @BeforeEach
    void setUp() {
        doAnswer(invocation -> {
            TransactionCallback<?> action = invocation.getArgument(0);
            return action.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        }).when(transactions).execute(any());
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any())).thenReturn(0);
    }

    @Test
    void updateCreatesAbsentService() throws Exception {
        job("transport.updated");
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of());
        var segment = mock(DashdocTransportMapper.Segment.class);
        when(mapper.mapSegments(any(), anyList(), anyList(), anyList())).thenReturn(List.of(segment));
        processor.processNext();
        verify(facade).synchronizeDashdoc(null, List.of(segment), java.util.Map.of());
        verify(emptyTrips, never()).restoreBeforeImport(any());
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
        verify(jdbc).update(contains("update empty_trip_refresh set requested = true"));
    }

    @Test
    void existingServiceUsesSegmentTrailerDurations() throws Exception {
        job("transport.updated");
        Service service = new Service();
        service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));

        processor.processNext();

        verify(mapper).mapSegments(any(), anyList(), anyList(), anyList());
        var order = inOrder(emptyTrips, facade);
        order.verify(emptyTrips).restoreBeforeImport(7L);
        order.verify(facade).synchronizeDashdoc(eq(service), anyList(), anyMap());
    }

    @Test
    void updateWithAbsentOrUnknownDriverDeletesExistingServiceAndCompletes() throws Exception {
        job("transport.updated");
        Service service = new Service(); service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        when(mapper.hasAbsentOrUnknownDriver(any(), anyList())).thenReturn(true);

        processor.processNext();

        verify(facade).deleteTransport(7L);
        verify(facade, never()).synchronizeDashdoc(any(), anyList(), anyMap());
        verify(mapper, never()).mapSegments(any(), anyList(), anyList(), anyList());
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
        verify(jdbc).update(contains("update empty_trip_refresh set requested = true"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{\"display_name\":\"Conducteur extérieur\"}"})
    void realMapperDeletesWholeServiceWhenAnySegmentHasNoKnownDriver(String trucker) throws Exception {
        job("transport.updated", """
            {"uid":"uid","segments":[
              {"uid":"first","trucker":{"display_name":"Camille Martin"}},
              {"uid":"second","trucker":%s}
            ]}
            """.formatted(trucker));
        Service service = new Service(); service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        Driver driver = new Driver(); driver.setFirstName("Camille"); driver.setLastName("Martin");
        DriverRepository driverRepository = mock(DriverRepository.class);
        when(driverRepository.findAll()).thenReturn(List.of(driver));
        var realMapperProcessor = new DashdocWebhookProcessor(jdbc, transactions, new ObjectMapper(),
            new DashdocTransportMapper(), mock(DashdocSnapshotService.class), services, driverRepository,
            mock(TractorRepository.class), mock(SemiTrailerRepository.class), facade, queueState, emptyTrips);

        realMapperProcessor.processNext();

        verify(facade).deleteTransport(7L);
        verify(facade, never()).synchronizeDashdoc(any(), anyList(), anyMap());
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
    }

    @Test
    void updateWithAbsentOrUnknownDriverAndNoServiceCompletesWithoutCreatingOne() throws Exception {
        job("transport.updated");
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of());
        when(mapper.hasAbsentOrUnknownDriver(any(), anyList())).thenReturn(true);

        processor.processNext();

        verifyNoInteractions(facade);
        verify(jdbc).update(contains("status = 'DONE'"), eq(42L));
        verify(jdbc).update(contains("update empty_trip_refresh set requested = true"));
    }

    @Test
    void failureToDeleteServiceIsRetriedRatherThanMarkedDone() throws Exception {
        job("transport.updated");
        Service service = new Service(); service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        when(mapper.hasAbsentOrUnknownDriver(any(), anyList())).thenReturn(true);
        doThrow(new IllegalStateException("Suppression impossible")).when(facade).deleteTransport(7L);

        processor.processNext();

        verify(jdbc).update(contains("next_attempt = current_timestamp"), eq("Suppression impossible"), eq(42L));
        verify(jdbc, never()).update(contains("status = 'DONE'"), eq(42L));
    }

    @Test
    void absentAssignmentIsIgnoredWithoutUpdatingService() throws Exception {
        job("transport.updated");
        Service service = new Service(); service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        when(mapper.mapSegments(any(), anyList(), anyList(), anyList()))
            .thenThrow(new DashdocTransportMapper.IgnoredException("Affectation absente"));
        processor.processNext();
        verify(jdbc).update(contains("status = 'IGNORED'"), eq("Affectation absente"), eq(42L));
        verifyNoInteractions(facade);
        verify(emptyTrips, never()).restoreBeforeImport(any());
        verify(jdbc, never()).update(contains("update empty_trip_refresh"));
    }

    @Test
    void missingDateFailsImmediatelyAndOtherErrorsAreRetried() throws Exception {
        job("transport.updated");
        when(mapper.mapSegments(any(), anyList(), anyList(), anyList()))
            .thenThrow(new DashdocTransportMapper.MissingDateException("Date absente"))
            .thenThrow(new IllegalStateException("Routage indisponible"));
        processor.processNext();
        processor.processNext();
        verify(jdbc).update(contains("status = 'FAILED'"), eq("Date absente"), eq(42L));
        verify(jdbc).update(contains("next_attempt = current_timestamp"), eq("Routage indisponible"), eq(42L));
    }

    @Test
    void newerIgnoredOrDoneEventPreventsStaleUpdate() throws Exception {
        job("transport.updated");
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any())).thenReturn(1);
        processor.processNext();
        verify(jdbc).queryForObject(contains("status in ('DONE', 'IGNORED')"),
            eq(Integer.class), eq("uid"), any(), eq(42L));
        verify(jdbc).update(contains("status = 'IGNORED'"),
            contains("version plus récente"), eq(42L));
        verifyNoInteractions(mapper, facade);
    }

    @Test
    void deletionRemovesServiceAndIgnoresOlderPendingEvents() throws Exception {
        job("transport.deleted");
        Service service = new Service(); service.setId(7L);
        when(services.findAllByExternalSourceAndExternalId("DASHDOC", "uid")).thenReturn(List.of(service));
        processor.processNext();
        verify(facade).deleteTransport(7L);
        verify(jdbc).update(contains("status = 'IGNORED'"),
            contains("remplacé par un événement plus récent"), eq("uid"), any(), eq(42L));
    }

    @Test
    void pausedQueueDoesNotProcessEvents() {
        when(queueState.isPaused()).thenReturn(true);
        processor.drainQueue();
        verifyNoInteractions(transactions, jdbc);
        verifyNoInteractions(emptyTrips);
    }

    @Test
    void queueResumesOnTheNextPassWithoutRestarting() {
        when(queueState.isPaused()).thenReturn(true, true, false);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
        processor.drainQueue();
        verifyNoInteractions(transactions, jdbc, emptyTrips);
        processor.drainQueue();
        verify(transactions).execute(any());
        verify(emptyTrips).drainQueue();
    }

    @Test
    void pauseStopsBetweenEventsWithoutInterruptingTheCurrentOne() throws Exception {
        job("transport.updated");
        when(queueState.isPaused()).thenReturn(false, true, true);
        processor.drainQueue();
        verify(facade, times(1)).synchronizeDashdoc(any(), anyList(), anyMap());
        verify(jdbc, times(1)).update(contains("status = 'DONE'"), eq(42L));
        verifyNoInteractions(emptyTrips);
    }

    @Test
    void emptyTripsRunAfterTheChargedQueueHasBeenDrained() {
        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
        processor.drainQueue();
        var order = inOrder(transactions, emptyTrips);
        order.verify(transactions).execute(any());
        order.verify(emptyTrips).drainQueue();
    }

    @Test
    void aFullBatchDefersEmptyTripsToPrioritizeRemainingChargedImports() throws Exception {
        job("transport.updated");
        processor.drainQueue();
        verify(facade, times(50)).synchronizeDashdoc(any(), anyList(), anyMap());
        verifyNoInteractions(emptyTrips);
    }

    @SuppressWarnings("unchecked")
    private void job(String type) throws Exception {
        job(type, "{\"uid\":\"uid\"}");
    }

    @SuppressWarnings("unchecked")
    private void job(String type, String data) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(42L);
        when(row.getString("transport_uid")).thenReturn("uid");
        when(row.getObject("event_created", OffsetDateTime.class)).thenReturn(OffsetDateTime.parse("2026-11-20T08:00:00Z"));
        when(row.getString("payload")).thenReturn("{\"type\":\"" + type + "\",\"data\":" + data + "}");
        when(row.getString("event_type")).thenReturn(type);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(invocation ->
            List.of(((RowMapper<?>) invocation.getArgument(1)).mapRow(row, 0)));
    }
}
