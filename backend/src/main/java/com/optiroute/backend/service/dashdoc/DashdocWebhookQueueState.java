package com.optiroute.backend.service.dashdoc;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DashdocWebhookQueueState {
    private final boolean paused;

    public DashdocWebhookQueueState(@Value("${dashdoc.webhook.paused:false}") boolean paused) {
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }
}
