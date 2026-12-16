package com.optiroute.backend.service.dashdoc;

import org.springframework.stereotype.Component;

import com.optiroute.backend.service.transport.PlanningSettingsService;

@Component
public class DashdocWebhookQueueState {
    private final PlanningSettingsService settings;

    public DashdocWebhookQueueState(PlanningSettingsService settings) {
        this.settings = settings;
    }

    public boolean isPaused() {
        return settings.isDashdocWebhookPaused();
    }
}
