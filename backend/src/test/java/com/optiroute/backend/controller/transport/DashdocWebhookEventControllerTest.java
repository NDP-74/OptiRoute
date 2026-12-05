package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.controller.transport.DashdocWebhookEventController.EventSort;
import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;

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
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(1, 20), 41));

        var result = controller.list(1, null, null, null, null, EventSort.EVENT_DESC);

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
    }

    @Test
    void appliesRequestedSortAndPage() {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        controller.list(2, "abc", "DONE", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"),
            EventSort.TRANSPORT);

        var captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(Specification.class), captor.capture());
        assertEquals(2, captor.getValue().getPageNumber());
        assertEquals(Sort.Direction.ASC, captor.getValue().getSort().getOrderFor("transportUid").getDirection());
    }

    @Test
    void returnsEmptyLastPage() {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        var result = controller.list(0, null, null, null, null, EventSort.EVENT_DESC);

        assertTrue(result.events().isEmpty());
        assertFalse(result.hasNext());
    }

    @Test
    void rejectsInvalidParameters() {
        var negativePage = assertThrows(ResponseStatusException.class,
            () -> controller.list(-1, null, null, null, null, EventSort.EVENT_DESC));
        assertEquals(HttpStatus.BAD_REQUEST, negativePage.getStatusCode());
        var range = assertThrows(ResponseStatusException.class, () -> controller.list(0, null, null,
            LocalDate.parse("2026-02-02"), LocalDate.parse("2026-02-01"), EventSort.EVENT_DESC));
        assertEquals(HttpStatus.BAD_REQUEST, range.getStatusCode());
        verifyNoInteractions(repository);
    }
}
