package com.optiroute.backend.controller.transport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/dashdoc")
public class DashdocWebhookController {
    private static final Set<String> TYPES = Set.of("transport.assigned", "transport.updated", "transport.deleted");

    private final String authorization;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;

    public DashdocWebhookController(@Value("${dashdoc.webhook.authorization:}") String authorization,
            ObjectMapper objectMapper, JdbcTemplate jdbc) {
        this.authorization = authorization;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> receive(@RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody String body) {
        if (authorization.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Webhook Dashdoc non configuré");
        }
        if (header == null || !MessageDigest.isEqual(authorization.getBytes(StandardCharsets.UTF_8),
                header.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        JsonNode payload;
        try {
            payload = objectMapper.readTree(body);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "JSON invalide", ex);
        }
        if (payload == null || !payload.isObject()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payload invalide");
        }
        String type = payload.path("type").asText();
        if (!TYPES.contains(type)) {
            return ResponseEntity.ok().build();
        }
        JsonNode id = payload.path("webhook_event_pk");
        String uid = payload.path("data").path("uid").asText("").trim();
        OffsetDateTime created;
        try {
            created = OffsetDateTime.parse(payload.path("created").asText());
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date du webhook invalide", ex);
        }
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0 || uid.isEmpty() || uid.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant du webhook ou du transport invalide");
        }
        jdbc.update("""
            insert into dashdoc_webhook_event
                (id, transport_uid, event_created, payload, status, attempts, next_attempt)
            values (?, ?, ?, ?, 'PENDING', 0, current_timestamp)
            on conflict (id) do nothing
            """, id.longValue(), uid, created, body);
        return ResponseEntity.accepted().build();
    }
}
