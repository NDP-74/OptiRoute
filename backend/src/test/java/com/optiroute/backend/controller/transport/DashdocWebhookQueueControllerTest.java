package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;
import com.optiroute.backend.service.transport.PlanningSettingsService;

class DashdocWebhookQueueControllerTest {
    @Test
    void queueReflectsSavedSettingsWithoutRestarting() {
        var settings = mock(PlanningSettingsService.class);
        when(settings.isDashdocWebhookPaused()).thenReturn(false, true, false);
        var controller = new DashdocWebhookQueueController(new DashdocWebhookQueueState(settings));

        assertFalse(controller.get().paused());
        assertTrue(controller.get().paused());
        assertFalse(controller.get().paused());
    }
}
