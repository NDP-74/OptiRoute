package com.optiroute.backend.service.transport;

import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class EmptyTripProcessor {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final EmptyTripService emptyTrips;
    private final EmptyTripLinkRepository links;
    private final DashdocWebhookQueueState queueState;

    public void restoreBeforeImport(Long serviceId) {
        emptyTrips.restoreBeforeImport(serviceId);
    }

    public void drainQueue() {
        if (queueState.isPaused() || !refresh()) return;
        for (int i = 0; i < 50 && !queueState.isPaused() && processNext(); i++) {
            // Each connection commits independently from charged imports.
        }
    }

    private boolean lock() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock(1347375698, 1)", Boolean.class));
    }

    private boolean refresh() {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> {
                if (!lock()) return false;
                Integer state = jdbc.queryForObject("""
                    select case when not requested then 0 when next_attempt <= current_timestamp then 1 else -1 end
                    from empty_trip_refresh where id = 1 for update
                    """, Integer.class);
                if (state == null) throw new IllegalStateException("État des liaisons à vide absent.");
                if (state != 1) return state == 0;
                emptyTrips.reconcile();
                jdbc.update("update empty_trip_refresh set requested = false, last_error = null where id = 1");
                return true;
            }));
        } catch (RuntimeException ex) {
            log.error("Impossible de réconcilier les liaisons à vide", ex);
            jdbc.update("""
                update empty_trip_refresh set last_error = ?, next_attempt = current_timestamp + interval '5 minutes' where id = 1
                """, message(ex));
            return false;
        }
    }

    boolean processNext() {
        AtomicReference<EmptyTripLink> selected = new AtomicReference<>();
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> {
                if (!lock()) return false;
                if (Boolean.TRUE.equals(jdbc.queryForObject("select requested from empty_trip_refresh where id = 1", Boolean.class))) {
                    return false;
                }
                EmptyTripLink link = links.findFirstByStatusAndNextAttemptLessThanEqualOrderByIdAsc("PENDING", OffsetDateTime.now()).orElse(null);
                if (link == null) return false;
                selected.set(link);
                emptyTrips.generate(link);
                return true;
            }));
        } catch (RuntimeException ex) {
            EmptyTripLink link = selected.get();
            log.error("Échec du calcul d'une liaison à vide {}", link == null ? null : link.getId(), ex);
            if (link == null) return false;
            int attempts = link.getAttempts() + 1;
            jdbc.update("""
                update empty_trip_link set attempts = ?, status = ?,
                    next_attempt = current_timestamp + interval '5 minutes', last_error = ?
                where id = ? and status = 'PENDING' and input_signature = ? and attempts = ?
                """, attempts, attempts >= 6 ? "FAILED" : "PENDING", message(ex), link.getId(),
                link.getInputSignature(), link.getAttempts());
            return true;
        }
    }

    private static String message(RuntimeException ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }
}
