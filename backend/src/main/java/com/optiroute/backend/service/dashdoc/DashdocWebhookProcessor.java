package com.optiroute.backend.service.dashdoc;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.exception.DashdocRecalculationRequiredException;
import com.optiroute.backend.model.Position;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.transport.ServiceRouteService;
import com.optiroute.backend.service.transport.TransportFacadeService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class DashdocWebhookProcessor {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;
    private final DashdocTransportMapper mapper;
    private final ServiceRepository services;
    private final RouteRepository routes;
    private final DriverRepository drivers;
    private final TractorRepository tractors;
    private final SemiTrailerRepository trailers;
    private final TransportFacadeService transportFacade;
    private final ServiceRouteService serviceRoutes;

    @Scheduled(fixedDelayString = "${dashdoc.webhook.poll-delay:5000}")
    public void drainQueue() {
        for (int i = 0; i < 50 && processNext(); i++) {
            // Each event commits independently.
        }
    }

    boolean processNext() {
        AtomicReference<Long> selected = new AtomicReference<>();
        try {
            Boolean processed = transactions.execute(status -> {
                List<Job> jobs = jdbc.query("""
                    select e.id, e.transport_uid, e.event_created, e.payload, e.payload::jsonb ->> 'type' as event_type
                    from dashdoc_webhook_event e
                    where e.status = 'PENDING' and e.next_attempt <= current_timestamp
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
                    where transport_uid = ? and status = 'DONE'
                      and (event_created, id) > (?, ?)
                    """, Integer.class, job.uid(), job.created(), job.id());
                if (newer == null || newer == 0) {
                    process(job);
                }
                jdbc.update("update dashdoc_webhook_event set status = 'DONE', last_error = null where id = ?", job.id());
                if ("transport.deleted".equals(job.type()) || "transport.assigned".equals(job.type())) {
                    jdbc.update("""
                        update dashdoc_webhook_event set status = 'SUPERSEDED'
                        where transport_uid = ? and status = 'PENDING'
                          and (event_created, id) < (?, ?)
                        """, job.uid(), job.created(), job.id());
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
            log.error("Échec du traitement du webhook Dashdoc {} ; nouvelle tentative programmée", id, ex);
            jdbc.update("""
                update dashdoc_webhook_event
                set attempts = attempts + 1,
                    next_attempt = current_timestamp + interval '5 minutes',
                    last_error = ?
                where id = ? and status = 'PENDING'
                """, ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(), id);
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
        if ("transport.updated".equals(type) && existing.isEmpty()) {
            log.info("Mise à jour Dashdoc ignorée : transport {} absent", job.uid());
            return;
        }
        Service service = existing.isEmpty() ? null : existing.getFirst();
        int loading = service == null || service.getLoadingDurationMinutes() == null ? 45 : service.getLoadingDurationMinutes();
        int unloading = service == null || service.getUnloadingDurationMinutes() == null ? 45 : service.getUnloadingDurationMinutes();
        TransportRequest mapped = mapper.mapWebhook(data, drivers.findAll(), tractors.findAll(), trailers.findAll(), loading, unloading);
        if (service == null) {
            transportFacade.createTransport(mapped);
            return;
        }
        List<Route> current = routes.findByServiceIdOrderByIdAsc(service.getId());
        if (current.isEmpty()) {
            throw new IllegalStateException("Service Dashdoc sans trajet");
        }
        Route first = current.getFirst();
        Route last = current.getLast();
        JsonNode previous = previousPayload(job);
        boolean locationChanged = Double.compare(first.getOriginLat(), mapped.originLat()) != 0
            || Double.compare(first.getOriginLng(), mapped.originLng()) != 0
            || Double.compare(last.getDestinationLat(), mapped.destinationLat()) != 0
            || Double.compare(last.getDestinationLng(), mapped.destinationLng()) != 0
            || segmentsChanged(previous == null ? null : previous.path("data").path("segments"), data.path("segments"));
        OffsetDateTime previousDeparture = previousScheduledDeparture(previous, first.getDepartureStart());
        boolean timesChanged = !Objects.equals(service.getDepartureStart(), mapped.serviceTiming().departureStart())
            || !Objects.equals(service.getDepartureEnd(), mapped.serviceTiming().departureEnd())
            || !Objects.equals(service.getArrivalStart(), mapped.serviceTiming().arrivalStart())
            || !Objects.equals(service.getArrivalEnd(), mapped.serviceTiming().arrivalEnd())
            || previousDeparture == null || !previousDeparture.isEqual(mapped.routeTime());
        List<Position> waypoints = new ArrayList<>();
        current.forEach(route -> {
            if (route.getWaypoints() != null) {
                waypoints.addAll(route.getWaypoints());
            }
        });
        TransportRequest request = new TransportRequest(mapped.name(), mapped.driverId(), mapped.tractorId(),
            mapped.semiTrailerId(), service.getCustomerId(), mapped.emptyTrip(), mapped.externalId(), mapped.externalSource(),
            mapped.routeTime(), mapped.timeMode(), mapped.originName(), mapped.originAddress(), mapped.originLat(),
            mapped.originLng(), mapped.destinationName(), mapped.destinationAddress(), mapped.destinationLat(),
            mapped.destinationLng(), mapped.revenue(), mapped.serviceTiming(), waypoints);
        if (locationChanged) {
            transportFacade.updateTransport(service.getId(), request);
        } else {
            try {
                serviceRoutes.updateDashdocWithoutRouting(service.getId(), request, timesChanged, previousDeparture);
            } catch (DashdocRecalculationRequiredException ex) {
                log.info("Recalcul routier du transport Dashdoc {} : {}", job.uid(), ex.getMessage());
                transportFacade.updateTransport(service.getId(), request);
            }
        }
    }

    private JsonNode previousPayload(Job job) {
        List<String> previous = jdbc.query("""
            select payload from dashdoc_webhook_event
            where transport_uid = ? and status = 'DONE'
              and (event_created, id) < (?, ?)
            order by event_created desc, id desc limit 1
            """, (rs, row) -> rs.getString(1), job.uid(), job.created(), job.id());
        if (previous.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readTree(previous.getFirst());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Impossible de lire le précédent webhook Dashdoc", ex);
        }
    }

    private OffsetDateTime previousScheduledDeparture(JsonNode previous, OffsetDateTime existing) {
        if (previous == null) {
            return existing;
        }
        try {
            JsonNode segments = previous.path("data").path("segments");
            List<JsonNode> sorted = new ArrayList<>();
            segments.forEach(sorted::add);
            sorted.sort(Comparator.comparingInt(segment -> segment.path("sort_order").asInt(Integer.MAX_VALUE)));
            if (sorted.isEmpty()) {
                return existing;
            }
            JsonNode first = sorted.getFirst();
            String start = first.path("scheduled_start").asText("");
            if (start.isBlank()) {
                start = first.path("scheduled_start_range").path("start").asText();
            }
            return OffsetDateTime.parse(start);
        } catch (java.time.format.DateTimeParseException ex) {
            throw new IllegalStateException("Impossible de lire le départ du précédent webhook Dashdoc", ex);
        }
    }

    private boolean segmentsChanged(JsonNode previous, JsonNode current) {
        if (previous == null || !previous.isArray() || !current.isArray()) {
            return false;
        }
        if (previous.size() != current.size()) {
            return true;
        }
        for (int i = 0; i < previous.size(); i++) {
            JsonNode oldSegment = previous.get(i);
            JsonNode newSegment = current.get(i);
            if (!oldSegment.path("uid").equals(newSegment.path("uid"))
                    || !oldSegment.path("sort_order").equals(newSegment.path("sort_order"))) {
                return true;
            }
            for (String endpoint : List.of("origin", "destination")) {
                JsonNode oldAddress = oldSegment.path(endpoint).path("address");
                JsonNode newAddress = newSegment.path(endpoint).path("address");
                if (!oldAddress.path("latitude").equals(newAddress.path("latitude"))
                        || !oldAddress.path("longitude").equals(newAddress.path("longitude"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private record Job(long id, String uid, OffsetDateTime created, String payload, String type) {
    }
}
