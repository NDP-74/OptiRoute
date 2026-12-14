package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

class DashdocWebhookControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final DashdocWebhookController controller =
        new DashdocWebhookController("Bearer secret", new ObjectMapper(), jdbc);

    @Test
    void acceptsAndPersistsUpdatedEvent() {
        String body = """
            {"type":"transport.updated","version":"v4","webhook_event_pk":12,
             "created":"2026-11-20T08:00:00Z","data":{"uid":"transport-1"}}
            """;
        assertEquals(HttpStatus.ACCEPTED, controller.receive("Bearer secret", body).getStatusCode());
        verify(jdbc).update(anyString(), anyLong(), anyString(), any(), anyString());
    }

    @Test
    void ignoresOtherEventsWithoutEnqueuing() {
        assertEquals(HttpStatus.OK, controller.receive("Bearer secret", """
            {"type":"transport.done"}
            """).getStatusCode());
        assertEquals(HttpStatus.OK, controller.receive("Bearer secret", """
            {"type":"transport.assigned"}
            """).getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsWrongAuthorizationAndInvalidPayload() {
        assertEquals(HttpStatus.UNAUTHORIZED,
            assertThrows(ResponseStatusException.class, () -> controller.receive("Bearer wrong", "{}")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
            assertThrows(ResponseStatusException.class, () -> controller.receive("Bearer secret", "{")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
            assertThrows(ResponseStatusException.class, () -> controller.receive("Bearer secret", """
                {"type":"transport.updated","created":"2026-11-20T08:00:00Z","data":{"uid":"x"}}
                """)).getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void refusesRequestsWhenNotConfigured() {
        var unconfigured = new DashdocWebhookController("", new ObjectMapper(), jdbc);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
            assertThrows(ResponseStatusException.class, () -> unconfigured.receive("", "{}")).getStatusCode());
        verifyNoInteractions(jdbc);
    }
}
