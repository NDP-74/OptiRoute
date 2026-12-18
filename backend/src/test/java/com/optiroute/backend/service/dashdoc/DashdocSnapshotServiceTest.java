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
    void readsPreviouslyAcceptedDateOnlySnapshotWithoutUsingActualTimes() {
        var repository = mock(DashdocWebhookEventRepository.class);
        var event = new DashdocWebhookEvent();
        event.setPayload("""
            {"data":{"segments":[{
              "uid":"segment","sort_order":0,
              "origin":{"category":"loading","real_start":"2026-12-18T07:30:44Z",
                "slots":[{"start":"2026-12-17T23:00:00Z","end":"2026-12-18T22:59:00Z"}]},
              "destination":{"slots":[{"start":"2026-12-20T23:00:00Z","end":"2026-12-21T22:59:00Z"}]},
              "scheduled_end_range":{"start":"2026-12-21T06:00:00Z","end":"2026-12-21T06:00:00Z"}
            }]}}
            """);
        when(repository.findFirstByTransportUidAndStatusOrderByEventCreatedDescIdDesc("uid", "DONE"))
            .thenReturn(Optional.of(event));
        var snapshots = new DashdocSnapshotService(repository, new ObjectMapper(), new DashdocTransportMapper());

        var timing = snapshots.latest("uid").get("segment");

        assertNull(timing.reference());
        assertNull(timing.mode());
        assertNull(timing.loadingStart());
        assertNull(timing.arrivalEnd());
    }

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
