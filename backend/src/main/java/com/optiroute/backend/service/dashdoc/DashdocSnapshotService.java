package com.optiroute.backend.service.dashdoc;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DashdocSnapshotService {
    private final DashdocWebhookEventRepository events;
    private final ObjectMapper objectMapper;
    private final DashdocTransportMapper mapper;

    public Map<String, DashdocTransportMapper.SegmentTiming> latest(String uid) {
        return events.findFirstByTransportUidAndStatusOrderByEventCreatedDescIdDesc(uid, "DONE")
            .map(event -> read(event.getPayload()))
            .orElseThrow(() -> new IllegalStateException("Dernier webhook Dashdoc synchronisé introuvable pour " + uid));
    }

    private Map<String, DashdocTransportMapper.SegmentTiming> read(String payload) {
        try {
            List<DashdocTransportMapper.SegmentTiming> segments = mapper.snapshotTimings(
                objectMapper.readTree(payload).path("data"));
            return segments.stream().collect(Collectors.toMap(DashdocTransportMapper.SegmentTiming::uid, Function.identity()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Impossible de lire le dernier webhook Dashdoc synchronisé", ex);
        }
    }
}
