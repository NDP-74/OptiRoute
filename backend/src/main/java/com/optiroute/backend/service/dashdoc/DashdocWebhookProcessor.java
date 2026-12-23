package com.optiroute.backend.service.dashdoc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.TransportFacadeService;
import com.optiroute.backend.service.transport.EmptyTripProcessor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class DashdocWebhookProcessor {
    /** Nombre de nouvelles tentatives autorisées après le premier échec ; au-delà, l'événement passe en FAILED. */
    static final int MAX_RETRIES = 5;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;
    private final DashdocTransportMapper mapper;
    private final DashdocSnapshotService snapshots;
    private final ServiceRepository services;
    private final DriverRepository drivers;
    private final TractorRepository tractors;
    private final SemiTrailerRepository trailers;
    private final TransportFacadeService transportFacade;
    private final DashdocWebhookQueueState queueState;
    private final EmptyTripProcessor emptyTrips;

    @Scheduled(fixedDelayString = "${dashdoc.webhook.poll-delay:5000}")
    public void drainQueue() {
        int processed = 0;
        while (processed < 50 && !queueState.isPaused() && processNext()) {
            // Each event commits independently.
            processed++;
        }
        if (processed < 50 && !queueState.isPaused()) emptyTrips.drainQueue();
    }

    boolean processNext() {
        AtomicReference<Long> selected = new AtomicReference<>();
        try {
            Boolean processed = transactions.execute(status -> {
                List<Job> jobs = jdbc.query("""
                    select e.id, e.transport_uid, e.event_created, e.payload, e.payload::jsonb ->> 'type' as event_type
                    from dashdoc_webhook_event e
                    where e.status = 'PENDING' and e.next_attempt <= current_timestamp
                      and pg_try_advisory_xact_lock(1347375698, 1)
                      and (e.payload::jsonb ->> 'type' in ('transport.assigned', 'transport.deleted') or not exists (
                        select 1 from dashdoc_webhook_event earlier
                        where earlier.transport_uid = e.transport_uid and earlier.status = 'PENDING'
                          and (earlier.event_created, earlier.id) < (e.event_created, e.id)
                      ))
                      and pg_try_advisory_xact_lock(hashtextextended(e.transport_uid, 0))
                    order by e.event_created, e.id
                    limit 1 for update skip locked
                    """, (rs, row) -> new Job(rs.getLong("id"), rs.getString("transport_uid"),
                        rs.getObject("event_created", OffsetDateTime.class), rs.getString("payload"),
                        rs.getString("event_type")));
                if (jobs.isEmpty()) {
                    return false;
                }
                Job job = jobs.getFirst();
                selected.set(job.id());
                Integer newer = jdbc.queryForObject("""
                    select count(*) from dashdoc_webhook_event
                    where transport_uid = ? and status in ('DONE', 'IGNORED')
                      and (event_created, id) > (?, ?)
                    """, Integer.class, job.uid(), job.created(), job.id());
                if (newer != null && newer > 0) {
                    jdbc.update("update dashdoc_webhook_event set status = 'IGNORED', last_error = ? where id = ?",
                        "Événement ignoré : une version plus récente a déjà été traitée ou ignorée.", job.id());
                    return true;
                }
                try {
                    process(job);
                    jdbc.update("update dashdoc_webhook_event set status = 'DONE', last_error = null where id = ?", job.id());
                    jdbc.update("""
                        update empty_trip_refresh set requested = true, next_attempt = current_timestamp where id = 1
                        """);
                } catch (DashdocTransportMapper.IgnoredException ex) {
                    jdbc.update("update dashdoc_webhook_event set status = 'IGNORED', last_error = ? where id = ?",
                        ex.getMessage(), job.id());
                }
                if ("transport.deleted".equals(job.type()) || "transport.assigned".equals(job.type())) {
                    jdbc.update("""
                        update dashdoc_webhook_event
                        set status = 'IGNORED', last_error = ? || coalesce(' Dernière erreur : ' || last_error, '')
                        where transport_uid = ? and status = 'PENDING'
                          and (event_created, id) < (?, ?)
                        """, "Événement ignoré : remplacé par un événement plus récent.", job.uid(), job.created(), job.id());
                }
                return true;
            });
            return Boolean.TRUE.equals(processed);
        } catch (RuntimeException ex) {
            Long id = selected.get();
            if (id == null) {
                log.error("Impossible de lire la file des webhooks Dashdoc", ex);
                return false;
            }
            log.error("Échec du traitement du webhook Dashdoc {}", id, ex);
            if (ex instanceof DashdocTransportMapper.MissingDateException || ex instanceof DashdocConflictException) {
                jdbc.update("""
                    update dashdoc_webhook_event set attempts = attempts + 1, status = 'FAILED', last_error = ?
                    where id = ? and status = 'PENDING'
                    """, ex.getMessage(), id);
                return true;
            }
            jdbc.update("""
                update dashdoc_webhook_event
                set attempts = attempts + 1,
                    status = case when attempts + 1 > %d then 'FAILED' else status end,
                    next_attempt = current_timestamp + interval '5 minutes',
                    last_error = ?
                where id = ? and status = 'PENDING'
                """.formatted(MAX_RETRIES), ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(), id);
            return true;
        }
    }

    private void process(Job job) {
        JsonNode payload;
        try {
            payload = objectMapper.readTree(job.payload());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Payload Dashdoc enregistré invalide", ex);
        }
        JsonNode data = payload.path("data");
        String type = payload.path("type").asText();
        List<Service> existing = services.findAllByExternalSourceAndExternalId("DASHDOC", job.uid());
        if ("transport.deleted".equals(type)) {
            existing.forEach(service -> transportFacade.deleteTransport(service.getId()));
            return;
        }
        if (existing.size() > 1) {
            throw new DashdocTransportMappingException("Plusieurs services utilisent le même identifiant Dashdoc");
        }
        Service service = existing.isEmpty() ? null : existing.getFirst();
        var availableDrivers = drivers.findAll();
        if ("transport.updated".equals(type) && mapper.hasAbsentOrUnknownDriver(data, availableDrivers)) {
            if (service != null) transportFacade.deleteTransport(service.getId());
            return;
        }
        var mapped = mapper.mapSegments(data, availableDrivers, tractors.findAll(), trailers.findAll());
        if (service != null) emptyTrips.restoreBeforeImport(service.getId());
        transportFacade.synchronizeDashdoc(service, mapped, service == null ? java.util.Map.of() : snapshots.latest(job.uid()));
    }

    private record Job(long id, String uid, OffsetDateTime created, String payload, String type) {
    }
}
