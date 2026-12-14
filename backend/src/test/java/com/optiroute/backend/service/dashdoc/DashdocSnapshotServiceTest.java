package com.optiroute.backend.service.dashdoc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;

class DashdocSnapshotServiceTest {
    @Test
    void readsOrderAndDeliveryDeadlineFromLastSuccessfulPayloadWithoutAssignmentLookup() {
        var repository = mock(DashdocWebhookEventRepository.class);
        var event = new DashdocWebhookEvent();
        event.setPayload("""
            {"data":{"segments":[
              {"uid":"later","sort_order":1,"scheduled_start_range":{"start":"2026-12-08T10:00:00Z"}},
              {"uid":"first","sort_order":0,"scheduled_end_range":{"start":"2026-12-08T09:00:00Z","end":"2026-12-08T10:00:00Z"}}
            ]}}
            """);
        when(repository.findFirstByTransportUidAndStatusOrderByEventCreatedDescIdDesc("uid", "DONE"))
            .thenReturn(Optional.of(event));
        var snapshots = new DashdocSnapshotService(repository, new ObjectMapper(), new DashdocTransportMapper());

        var result = snapshots.latest("uid");

        assertEquals(0, result.get("first").order());
        assertEquals(1, result.get("later").order());
        assertEquals(OffsetDateTime.parse("2026-12-08T10:00:00Z"), result.get("first").arrivalEnd());
        assertThrows(IllegalStateException.class, () -> snapshots.latest("missing"));
    }
}
