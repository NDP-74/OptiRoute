package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;

class EmptyTripProcessorTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final EmptyTripService service = mock(EmptyTripService.class);
    private final EmptyTripLinkRepository links = mock(EmptyTripLinkRepository.class);
    private final DashdocWebhookQueueState queueState = mock(DashdocWebhookQueueState.class);
    private final EmptyTripProcessor subject = new EmptyTripProcessor(jdbc, transactions, service, links,
        queueState);

    @BeforeEach
    void setUp() {
        doAnswer(invocation -> {
            TransactionCallback<?> action = invocation.getArgument(0);
            return action.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        }).when(transactions).execute(any());
        when(jdbc.queryForObject(contains("pg_try_advisory_xact_lock"), eq(Boolean.class))).thenReturn(true);
        when(jdbc.queryForObject(contains("select case"), eq(Integer.class))).thenReturn(0);
    }

    @Test
    void reconcilesBeforeProcessingIndependentlyPersistedPendingConnections() {
        when(jdbc.queryForObject(contains("select case"), eq(Integer.class))).thenReturn(1);
        EmptyTripLink link = job();
        when(links.findFirstByStatusAndNextAttemptLessThanEqualOrderByIdAsc(eq("PENDING"), any()))
            .thenReturn(Optional.of(link), Optional.empty());
        subject.drainQueue();
        var order = inOrder(service);
        order.verify(service).reconcile();
        order.verify(service).generate(link);
        verify(jdbc).update(contains("requested = false"));
    }

    @ParameterizedTest
    @CsvSource({"0,1,PENDING", "4,5,PENDING", "5,6,FAILED"})
    void gpsFailureRetriesSeparatelyUntilTheSixthFailure(int previousAttempts, int expectedAttempts, String status) {
        EmptyTripLink link = job();
        link.setAttempts(previousAttempts);
        when(links.findFirstByStatusAndNextAttemptLessThanEqualOrderByIdAsc(eq("PENDING"), any()))
            .thenReturn(Optional.of(link));
        doThrow(new IllegalStateException("GPS indisponible")).when(service).generate(link);
        assertTrue(subject.processNext());
        verify(jdbc).update(contains("interval '5 minutes'"), eq(expectedAttempts), eq(status),
            eq("GPS indisponible"), eq(7L), eq("input"), eq(previousAttempts));
        verify(service, never()).reconcile();
    }

    @Test
    void failedRefreshKeepsTheRequestForRestartAndDoesNotGenerateStaleConnections() {
        when(jdbc.queryForObject(contains("select case"), eq(Integer.class))).thenReturn(1);
        doThrow(new IllegalStateException("Snapshot invalide")).when(service).reconcile();
        subject.drainQueue();
        verify(jdbc).update(contains("next_attempt = current_timestamp"), eq("Snapshot invalide"));
        verify(jdbc, never()).update(contains("requested = false"));
        verifyNoInteractions(links);
    }

    @Test
    void waitsWhileRefreshIsInBackoffOrAnotherInstanceOwnsTheLock() {
        when(jdbc.queryForObject(contains("select case"), eq(Integer.class))).thenReturn(-1);
        subject.drainQueue();
        when(jdbc.queryForObject(contains("pg_try_advisory_xact_lock"), eq(Boolean.class))).thenReturn(false);
        subject.drainQueue();
        verifyNoInteractions(service, links);
    }

    @Test
    void newerWebhookRequestDefersPendingWorkUntilReconciliation() {
        when(jdbc.queryForObject("select requested from empty_trip_refresh where id = 1", Boolean.class)).thenReturn(true);
        assertFalse(subject.processNext());
        verifyNoInteractions(service, links);
    }

    @Test
    void configuredPauseAlsoPausesEmptyTrips() {
        when(queueState.isPaused()).thenReturn(true);
        subject.drainQueue();
        verifyNoInteractions(jdbc, transactions, service, links);
    }

    private EmptyTripLink job() {
        EmptyTripLink link = new EmptyTripLink(); link.setId(7L); link.setInputSignature("input");
        return link;
    }
}
