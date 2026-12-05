package com.optiroute.backend.controller.transport;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;

@RestController
@RequestMapping("/api/dashdoc/webhook-events")
public class DashdocWebhookEventController {
    private static final int PAGE_SIZE = 20;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Europe/Paris");
    private final DashdocWebhookEventRepository events;

    public DashdocWebhookEventController(DashdocWebhookEventRepository events) {
        this.events = events;
    }

    @GetMapping
    public EventPage list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) String transport,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "EVENT_DESC") EventSort sort) {
        if (page < 0 || (from != null && to != null && from.isAfter(to))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paramètres invalides");
        }
        Specification<DashdocWebhookEvent> filters = (root, query, cb) -> cb.conjunction();
        if (transport != null && !transport.isBlank()) {
            String pattern = "%" + transport.trim().toLowerCase().replace("\\", "\\\\")
                .replace("%", "\\%").replace("_", "\\_") + "%";
            filters = filters.and((root, query, cb) -> cb.like(cb.lower(root.get("transportUid")), pattern, '\\'));
        }
        if (status != null && !status.isBlank()) {
            filters = filters.and((root, query, cb) -> cb.equal(root.get("status"), status.trim()));
        }
        if (from != null) {
            OffsetDateTime start = from.atStartOfDay(BUSINESS_ZONE).toOffsetDateTime();
            filters = filters.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("eventCreated"), start));
        }
        if (to != null) {
            OffsetDateTime end = to.plusDays(1).atStartOfDay(BUSINESS_ZONE).toOffsetDateTime();
            filters = filters.and((root, query, cb) -> cb.lessThan(root.get("eventCreated"), end));
        }
        Page<DashdocWebhookEvent> result = events.findAll(filters, PageRequest.of(page, PAGE_SIZE, sort.sort()));
        return new EventPage(result.getContent().stream().map(EventResponse::from).toList(), result.hasNext());
    }

    public enum EventSort {
        EVENT_DESC(Sort.by(Sort.Order.desc("eventCreated"), Sort.Order.desc("id"))),
        EVENT_ASC(Sort.by(Sort.Order.asc("eventCreated"), Sort.Order.asc("id"))),
        TRANSPORT(Sort.by(Sort.Order.asc("transportUid"), Sort.Order.desc("eventCreated"), Sort.Order.desc("id"))),
        STATUS(Sort.by(Sort.Order.asc("status"), Sort.Order.desc("eventCreated"), Sort.Order.desc("id")));

        private final Sort sort;

        EventSort(Sort sort) {
            this.sort = sort;
        }

        Sort sort() {
            return sort;
        }
    }

    public record EventPage(List<EventResponse> events, boolean hasNext) {}

    public record EventResponse(String id, String transportUid, OffsetDateTime eventCreated, String payload,
            String status, int attempts, OffsetDateTime nextAttempt, String lastError) {
        static EventResponse from(DashdocWebhookEvent event) {
            return new EventResponse(event.getId().toString(), event.getTransportUid(), event.getEventCreated(),
                event.getPayload(), event.getStatus(), event.getAttempts(), event.getNextAttempt(), event.getLastError());
        }
    }
}
