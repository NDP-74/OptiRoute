package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;

import static org.mockito.Mockito.mock;

class DashdocWebhookEventControllerTest {
    private final DashdocWebhookEventRepository repository = mock(DashdocWebhookEventRepository.class);
    private final DashdocWebhookEventController controller = new DashdocWebhookEventController(repository);

    @Test
    void returnsEventFieldsAndPagination() {
        var event = new DashdocWebhookEvent();
        event.setId(9007199254740993L);
        event.setTransportUid("transport-1");
        event.setEventCreated(OffsetDateTime.parse("2026-11-20T08:00:00Z"));
        event.setPayload("{\"type\":\"transport.updated\"}");
        event.setStatus("PENDING");
        event.setAttempts(2);
        event.setNextAttempt(OffsetDateTime.parse("2026-11-20T08:05:00Z"));
        event.setLastError("Erreur");
        var pageable = PageRequest.of(1, 20);
        when(repository.findAllByOrderByEventCreatedDescIdDesc(pageable))
            .thenReturn(new SliceImpl<>(List.of(event), pageable, true));

        var result = controller.list(1);

        assertTrue(result.hasNext());
        var response = result.events().getFirst();
        assertEquals("9007199254740993", response.id());
        assertEquals(event.getTransportUid(), response.transportUid());
        assertEquals(event.getEventCreated(), response.eventCreated());
        assertEquals(event.getPayload(), response.payload());
        assertEquals(event.getStatus(), response.status());
        assertEquals(event.getAttempts(), response.attempts());
        assertEquals(event.getNextAttempt(), response.nextAttempt());
        assertEquals(event.getLastError(), response.lastError());
        verify(repository).findAllByOrderByEventCreatedDescIdDesc(pageable);
    }

    @Test
    void returnsEmptyLastPage() {
        var pageable = PageRequest.of(0, 20);
        when(repository.findAllByOrderByEventCreatedDescIdDesc(pageable))
            .thenReturn(new SliceImpl<>(List.of(), pageable, false));

        var result = controller.list(0);

        assertTrue(result.events().isEmpty());
        assertFalse(result.hasNext());
    }

    @Test
    void rejectsNegativePage() {
        var error = assertThrows(ResponseStatusException.class, () -> controller.list(-1));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(repository);
    }
}
