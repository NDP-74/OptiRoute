package com.optiroute.backend.controller.transport;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.optiroute.backend.service.dashdoc.DashdocWebhookQueueState;

@RestController
@RequestMapping("/api/dashdoc/webhook-queue")
public class DashdocWebhookQueueController {
    private final DashdocWebhookQueueState state;

    public DashdocWebhookQueueController(DashdocWebhookQueueState state) {
        this.state = state;
    }

    @GetMapping
    public QueueState get() {
        return new QueueState(state.isPaused());
    }

    @PutMapping
    public QueueState update(@RequestBody QueueState request) {
        state.setPaused(request.paused());
        return new QueueState(state.isPaused());
    }

    public record QueueState(boolean paused) {}
}
