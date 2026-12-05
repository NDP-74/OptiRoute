package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;

class DashdocWebhookQueueControllerTest {
    private final DashdocWebhookQueueState state = new DashdocWebhookQueueState();
    private final DashdocWebhookQueueController controller = new DashdocWebhookQueueController(state);

    @Test
    void queueIsActiveByDefaultAndCanBePausedAndResumed() {
        assertFalse(controller.get().paused());

        assertTrue(controller.update(new DashdocWebhookQueueController.QueueState(true)).paused());
        assertTrue(state.isPaused());

        assertFalse(controller.update(new DashdocWebhookQueueController.QueueState(false)).paused());
        assertFalse(state.isPaused());
    }
}
