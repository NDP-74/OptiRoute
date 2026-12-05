package com.optiroute.backend.service.dashdoc;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Component;

/** État de pause de la file des webhooks Dashdoc, volontairement non persisté (actif au démarrage). */
@Component
public class DashdocWebhookQueueState {
    private final AtomicBoolean paused = new AtomicBoolean(false);

    public boolean isPaused() {
        return paused.get();
    }

    public void setPaused(boolean value) {
        paused.set(value);
    }
}
