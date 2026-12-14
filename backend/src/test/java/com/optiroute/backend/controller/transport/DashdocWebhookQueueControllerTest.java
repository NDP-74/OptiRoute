package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;

class DashdocWebhookQueueControllerTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(DashdocWebhookQueueState.class, DashdocWebhookQueueController.class);

    @Test
    void queueUsesConfiguredEnvironmentValueAfterStartup() {
        contextRunner.withPropertyValues("DASHDOC_WEBHOOK_PAUSED=true")
            .run(context -> assertTrue(context.getBean(DashdocWebhookQueueController.class).get().paused()));

        contextRunner.withPropertyValues("DASHDOC_WEBHOOK_PAUSED=false")
            .run(context -> assertFalse(context.getBean(DashdocWebhookQueueController.class).get().paused()));
    }
}
