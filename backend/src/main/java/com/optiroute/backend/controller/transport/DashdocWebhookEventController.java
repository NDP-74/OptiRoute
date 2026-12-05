package com.optiroute.backend.controller.transport;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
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
    private final DashdocWebhookEventRepository events;

    public DashdocWebhookEventController(DashdocWebhookEventRepository events) {
        this.events = events;
    }

    @GetMapping
    public EventPage list(@RequestParam(defaultValue = "0") int page) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page invalide");
        }
        Slice<DashdocWebhookEvent> result =
            events.findAllByOrderByEventCreatedDescIdDesc(PageRequest.of(page, PAGE_SIZE));
        return new EventPage(result.getContent().stream().map(EventResponse::from).toList(), result.hasNext());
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
